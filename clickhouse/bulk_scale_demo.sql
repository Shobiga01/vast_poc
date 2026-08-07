

USE vast_poc;

CREATE TABLE IF NOT EXISTS bid_events_scale_demo
(
    event_time      DateTime64(3),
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
ORDER BY (publisher_id, dsp_name, event_time);


INSERT INTO bid_events_scale_demo
SELECT
    now() - toIntervalSecond(rand() % 604800)                        AS event_time,
    concat('req-', toString(rand()))                                  AS request_id,
    concat('pub-', leftPad(toString(1 + rand() % 10), 3, '0'))          AS publisher_id,
    ['dv360-mock','amazon-mock','beeswax-mock'][1 + rand() % 3]           AS dsp_name,
    concat('imp-', toString(1 + rand() % 5))                              AS imp_id,
    round(rand(1) % 2000 / 100, 2)                                         AS price,
    if(rand() % 100 < 55, 1, 0)                                             AS won,
    (10 + rand() % 490)                                                      AS latency_ms,
    toUnixTimestamp64Milli(now64(3)) - (rand() % 604800000)                   AS bid_timestamp_ms,
    if(rand() % 100 < 90, 1, 0)                                                 AS win_notified
FROM numbers(50000000);   -- 50M to start - bump to 1000000000 (1B) for the full moment

SELECT
    formatReadableQuantity(count())                                        AS synthetic_rows,
    formatReadableSize(sum(bytes_on_disk))                                  AS disk_size
FROM system.parts
WHERE database = 'vast_poc' AND table = 'bid_events_scale_demo' AND active;
