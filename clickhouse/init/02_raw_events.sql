

USE vast_poc;

-- ================= ad-request-events =================

CREATE TABLE IF NOT EXISTS ad_request_events
(
    event_time         DateTime64(3) DEFAULT now64(3),
    request_id          String,
    pod_max_duration     Int32,
    pod_ad_slots          Int32,
    request_timestamp_ms   Int64,

    content_id              String,
    content_title             String,
    content_genre               LowCardinality(String),
    rating                       LowCardinality(String),
    language                      LowCardinality(String),
    channel_name                   String,
    network_name                    String,

    app_name                        String,
    app_bundle                      String,
    publisher_id                    LowCardinality(String),

    device_make                     LowCardinality(String),
    device_model                    LowCardinality(String),
    ifa_type                         LowCardinality(String),

    gdpr                             LowCardinality(String),
    us_privacy                        LowCardinality(String),
    coppa                              LowCardinality(String),
    lmt                                 LowCardinality(String),
    dnt                                  LowCardinality(String),

    client_w                             UInt16,
    client_h                              UInt16,

    iris_id                                String
)
ENGINE = MergeTree
PARTITION BY toYYYYMMDD(event_time)
ORDER BY (request_id, event_time)
TTL toDate(event_time) + INTERVAL 90 DAY;

CREATE TABLE IF NOT EXISTS ad_request_events_queue (raw String)
ENGINE = Kafka
SETTINGS
    kafka_broker_list = 'kafka:29092',
    kafka_topic_list = 'ad-request-events',
    kafka_group_name = 'clickhouse-sink-ad-request',
    kafka_format = 'JSONAsString',
    kafka_num_consumers = 1,
    kafka_skip_broken_messages = 5;

CREATE MATERIALIZED VIEW IF NOT EXISTS mv_ad_request_events
TO ad_request_events
AS SELECT
    now64(3)                                              AS event_time,
    JSONExtractString(raw, 'requestId')                    AS request_id,
    JSONExtractInt(raw, 'podMaxDuration')                    AS pod_max_duration,
    JSONExtractInt(raw, 'podAdSlots')                          AS pod_ad_slots,
    JSONExtractInt(raw, 'timestamp')                            AS request_timestamp_ms,

    JSONExtractString(raw, 'content', 'contentId')               AS content_id,
    JSONExtractString(raw, 'content', 'contentTitle')             AS content_title,
    JSONExtractString(raw, 'content', 'contentGenre')               AS content_genre,
    JSONExtractString(raw, 'content', 'rating')                      AS rating,
    JSONExtractString(raw, 'content', 'language')                     AS language,
    JSONExtractString(raw, 'content', 'channelName')                   AS channel_name,
    JSONExtractString(raw, 'content', 'networkName')                    AS network_name,

    JSONExtractString(raw, 'app', 'appName')                             AS app_name,
    JSONExtractString(raw, 'app', 'appBundle')                            AS app_bundle,
    JSONExtractString(raw, 'app', 'publisherId')                          AS publisher_id,

    JSONExtractString(raw, 'device', 'deviceMake')                         AS device_make,
    JSONExtractString(raw, 'device', 'deviceModel')                         AS device_model,
    JSONExtractString(raw, 'device', 'ifaType')                              AS ifa_type,

    JSONExtractString(raw, 'privacy', 'gdpr')                                 AS gdpr,
    JSONExtractString(raw, 'privacy', 'usPrivacy')                             AS us_privacy,
    JSONExtractString(raw, 'privacy', 'coppa')                                  AS coppa,
    JSONExtractString(raw, 'privacy', 'lmt')                                     AS lmt,
    JSONExtractString(raw, 'privacy', 'dnt')                                      AS dnt,

    JSONExtractInt(raw, 'client', 'w')                                            AS client_w,
    JSONExtractInt(raw, 'client', 'h')                                             AS client_h,

    JSONExtractString(raw, 'contextual', 'irisId')                                  AS iris_id
FROM ad_request_events_queue;

-- ================= bid-events =================


CREATE TABLE IF NOT EXISTS bid_events
(
    event_time      DateTime64(3) DEFAULT now64(3),
    request_id       String,
    publisher_id      LowCardinality(String),
    dsp_name           LowCardinality(String),
    imp_id               String,
    price                  Decimal64(4),
    won                     UInt8,
    latency_ms               UInt32,
    bid_timestamp_ms          Int64,
    win_notified               UInt8
)
ENGINE = MergeTree
PARTITION BY toYYYYMMDD(event_time)
ORDER BY (dsp_name, event_time)
TTL toDate(event_time) + INTERVAL 90 DAY;

CREATE TABLE IF NOT EXISTS bid_events_queue (raw String)
ENGINE = Kafka
SETTINGS
    kafka_broker_list = 'kafka:29092',
    kafka_topic_list = 'bid-events',
    kafka_group_name = 'clickhouse-sink-bid',
    kafka_format = 'JSONAsString',
    kafka_num_consumers = 1,
    kafka_skip_broken_messages = 5;

CREATE MATERIALIZED VIEW IF NOT EXISTS mv_bid_events
TO bid_events
AS SELECT
    now64(3)                                     AS event_time,
    JSONExtractString(raw, 'requestId')            AS request_id,
    JSONExtractString(raw, 'publisherId')           AS publisher_id,
    JSONExtractString(raw, 'dspName')                AS dsp_name,
    JSONExtractString(raw, 'impId')                    AS imp_id,
    JSONExtractFloat(raw, 'price')                       AS price,
    JSONExtractBool(raw, 'won')                            AS won,
    JSONExtractUInt(raw, 'latencyMs')                        AS latency_ms,
    JSONExtractInt(raw, 'timestamp')                           AS bid_timestamp_ms,
    JSONExtractBool(raw, 'winNotified')                          AS win_notified
FROM bid_events_queue;

-- ================= tracking-events =================


CREATE TABLE IF NOT EXISTS tracking_events
(
    event_time            DateTime64(3) DEFAULT now64(3),
    request_id              String,
    publisher_id             LowCardinality(String),
    ad_id                     String,
    event_type                 LowCardinality(String),  -- impression|start|firstQuartile|midpoint|thirdQuartile|complete|error
    tracking_timestamp_ms       Int64
)
ENGINE = MergeTree
PARTITION BY toYYYYMMDD(event_time)
ORDER BY (event_type, event_time)
TTL toDate(event_time) + INTERVAL 90 DAY;

CREATE TABLE IF NOT EXISTS tracking_events_queue (raw String)
ENGINE = Kafka
SETTINGS
    kafka_broker_list = 'kafka:29092',
    kafka_topic_list = 'tracking-events',
    kafka_group_name = 'clickhouse-sink-tracking',
    kafka_format = 'JSONAsString',
    kafka_num_consumers = 1,
    kafka_skip_broken_messages = 5;

CREATE MATERIALIZED VIEW IF NOT EXISTS mv_tracking_events
TO tracking_events
AS SELECT
    now64(3)                                AS event_time,
    JSONExtractString(raw, 'requestId')       AS request_id,
    JSONExtractString(raw, 'publisherId')      AS publisher_id,
    JSONExtractString(raw, 'adId')              AS ad_id,
    JSONExtractString(raw, 'eventType')           AS event_type,
    JSONExtractInt(raw, 'timestamp')                AS tracking_timestamp_ms
FROM tracking_events_queue;
