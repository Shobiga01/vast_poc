
CREATE DATABASE IF NOT EXISTS vast_poc;
USE vast_poc;

CREATE TABLE IF NOT EXISTS reconciled_events
(
    event_time             DateTime64(3) DEFAULT now64(3),
    request_id              String,
    requested_slots         Int32,
    filled_slots             Int32,
    dsps_used                 Array(String),
    impressions_confirmed     Int64,
    status                     LowCardinality(String),   -- no_fill | partial_fill | full_fill
    request_timestamp_ms      Int64,

    content_id                 String,
    content_title               String,
    content_genre                LowCardinality(String),
    rating                        LowCardinality(String),
    language                      LowCardinality(String),

    app_name                      String,
    app_bundle                    String,
    publisher_id                  LowCardinality(String),

    device_make                   LowCardinality(String),
    device_model                  LowCardinality(String),
    ifa_type                       LowCardinality(String),

    gdpr                           LowCardinality(String),
    us_privacy                     LowCardinality(String),
    coppa                          LowCardinality(String),

    client_w                       UInt16,
    client_h                       UInt16,

    iris_id                        String
)
ENGINE = ReplacingMergeTree(request_timestamp_ms)
PARTITION BY toYYYYMMDD(event_time)
ORDER BY (request_id)   
TTL toDate(event_time) + INTERVAL 90 DAY;

-- Convenience view: always resolves to the latest snapshot per request.
-- Use this in queries/dashboards instead of the raw table.
CREATE VIEW IF NOT EXISTS reconciled_events_latest AS
SELECT * FROM reconciled_events FINAL;

-- ---------------------------------------------------------------
-- 2. Queue table - reads raw messages straight off the SAME Kafka
--    topic es-consumer was reading. 
-- ---------------------------------------------------------------
CREATE TABLE IF NOT EXISTS reconciled_events_queue
(
    raw String
)
ENGINE = Kafka
SETTINGS
    kafka_broker_list = 'kafka:29092',
    kafka_topic_list = 'reconciled-events',
    kafka_group_name = 'clickhouse-sink',
    kafka_format = 'JSONAsString',
    kafka_num_consumers = 1,
    kafka_skip_broken_messages = 5;

-- ---------------------------------------------------------------
-- 3. Materialized View - fires on every batch the Kafka engine
--    reads, parses the JSON, inserts flattened rows into
--    reconciled_events. This is the actual "sink" - it runs
--    continuously in the background the moment ClickHouse starts.
-- ---------------------------------------------------------------
CREATE MATERIALIZED VIEW IF NOT EXISTS mv_reconciled_events
TO reconciled_events
AS
SELECT
    now64(3)                                            AS event_time,
    JSONExtractString(raw, 'requestId')                 AS request_id,
    JSONExtractInt(raw, 'requestedSlots')                AS requested_slots,
    JSONExtractInt(raw, 'filledSlots')                    AS filled_slots,
    JSONExtract(raw, 'dspsUsed', 'Array(String)')          AS dsps_used,
    JSONExtractInt(raw, 'impressionsConfirmed')             AS impressions_confirmed,
    JSONExtractString(raw, 'status')                         AS status,
    JSONExtractInt(raw, 'timestamp')                          AS request_timestamp_ms,

    JSONExtractString(raw, 'content', 'contentId')             AS content_id,
    JSONExtractString(raw, 'content', 'contentTitle')           AS content_title,
    JSONExtractString(raw, 'content', 'contentGenre')             AS content_genre,
    JSONExtractString(raw, 'content', 'rating')                     AS rating,
    JSONExtractString(raw, 'content', 'language')                    AS language,

    JSONExtractString(raw, 'app', 'appName')                          AS app_name,
    JSONExtractString(raw, 'app', 'appBundle')                         AS app_bundle,
    JSONExtractString(raw, 'app', 'publisherId')                       AS publisher_id,

    JSONExtractString(raw, 'device', 'deviceMake')                      AS device_make,
    JSONExtractString(raw, 'device', 'deviceModel')                      AS device_model,
    JSONExtractString(raw, 'device', 'ifaType')                           AS ifa_type,

    JSONExtractString(raw, 'privacy', 'gdpr')                              AS gdpr,
    JSONExtractString(raw, 'privacy', 'usPrivacy')                          AS us_privacy,
    JSONExtractString(raw, 'privacy', 'coppa')                               AS coppa,

    JSONExtractInt(raw, 'client', 'w')                                       AS client_w,
    JSONExtractInt(raw, 'client', 'h')                                        AS client_h,

    JSONExtractString(raw, 'contextual', 'irisId')                            AS iris_id
FROM reconciled_events_queue;
