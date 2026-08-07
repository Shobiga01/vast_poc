-- ============================================================
-- DASHBOARD-READY ANALYTICAL QUERIES
-- ============================================================

USE vast_poc;

-- ------------------------------------------------------------
-- TIME-SERIES (line chart) - X = time bucket, Y = metric
-- ------------------------------------------------------------

-- Requests per minute, last hour - "is it alive" panel, short auto-refresh
SELECT
    toStartOfMinute(event_time) AS minute,
    count()                       AS requests
FROM ad_request_events
WHERE event_time >= now() - INTERVAL 1 HOUR
GROUP BY minute
ORDER BY minute;

-- Win rate by DSP over time - one line per dsp_name
SELECT
    toStartOfHour(event_time)                        AS hour,
    dsp_name,
    round(countIf(won = 1) * 100.0 / count(), 2)        AS win_rate_pct
FROM bid_events
GROUP BY hour, dsp_name
ORDER BY hour;

-- p95 latency trend - shows degradation over time, not just an average
SELECT
    toStartOfHour(event_time)      AS hour,
    quantile(0.95)(latency_ms)        AS p95_latency_ms
FROM bid_events
GROUP BY hour
ORDER BY hour;

-- ------------------------------------------------------------
-- RANKED COMPARISON (bar chart) - X = category, Y = metric
-- ------------------------------------------------------------

-- Top publishers by bid volume and win rate - the core yield report
SELECT
    publisher_id,
    count()                                       AS bids,
    countIf(won = 1)                                AS wins,
    round(countIf(won = 1) * 100.0 / count(), 2)      AS win_rate_pct,
    round(avg(price), 2)                                AS avg_price
FROM bid_events
GROUP BY publisher_id
ORDER BY bids DESC
LIMIT 20;

-- DSP leaderboard
SELECT
    dsp_name,
    count()                                       AS bids,
    round(countIf(won = 1) * 100.0 / count(), 2)    AS win_rate_pct,
    round(avg(price), 2)                              AS avg_price
FROM bid_events
GROUP BY dsp_name
ORDER BY bids DESC;

-- Fill rate by publisher x content genre (two-dimensional comparison)
SELECT
    publisher_id,
    content_genre,
    count()                AS requests,
    round(sum(filled_slots) * 100.0 / sum(requested_slots), 1) AS fill_rate_pct
FROM reconciled_events_latest
GROUP BY publisher_id, content_genre
ORDER BY requests DESC
LIMIT 50;

-- ------------------------------------------------------------
-- DISTRIBUTION (bar chart, binned) - value buckets, not raw values
-- ------------------------------------------------------------

SELECT
    multiIf(latency_ms < 50, '0-50ms', latency_ms < 150, '50-150ms',
             latency_ms < 300, '150-300ms', '300ms+')  AS latency_bucket,
    count()                                              AS bids
FROM bid_events
GROUP BY latency_bucket
ORDER BY latency_bucket;

-- ------------------------------------------------------------
-- PERCENTILE / SLA (bar or line) - percentiles as first-class data
-- ------------------------------------------------------------

SELECT
    dsp_name,
    quantile(0.50)(latency_ms) AS p50_latency_ms,
    quantile(0.95)(latency_ms) AS p95_latency_ms,
    quantile(0.99)(latency_ms) AS p99_latency_ms
FROM bid_events
GROUP BY dsp_name
ORDER BY dsp_name;

-- ------------------------------------------------------------
-- CARDINALITY / DIVERSITY (bar chart) - uniqCombined = approximate
-- distinct count, O(1) memory, cheap even at a billion rows
-- ------------------------------------------------------------

SELECT
    publisher_id,
    uniqCombined(dsp_name) AS distinct_dsps_bidding,
    count()                  AS total_bids
FROM bid_events
GROUP BY publisher_id
ORDER BY total_bids DESC
LIMIT 20;

-- ------------------------------------------------------------
-- TREND-DELTA / ANOMALY (bar or line, window functions)
-- ------------------------------------------------------------

-- Hour-over-hour fill-rate delta by publisher - surfaces publishers
-- whose performance just dropped, computed entirely in SQL
WITH hourly AS (
    SELECT
        publisher_id,
        toStartOfHour(event_time) AS hour,
        countIf(won = 1) * 100.0 / count() AS win_rate_pct
    FROM bid_events
    GROUP BY publisher_id, hour
)
SELECT
    publisher_id,
    hour,
    win_rate_pct,
    round(win_rate_pct - lagInFrame(win_rate_pct) OVER (PARTITION BY publisher_id ORDER BY hour), 2) AS delta_pct
FROM hourly
ORDER BY delta_pct ASC
LIMIT 20;

-- ------------------------------------------------------------
-- FUNNEL (bar chart, ordered stages) - VAST playback lifecycle
-- ------------------------------------------------------------

SELECT
    event_type,
    count() AS events
FROM tracking_events
GROUP BY event_type
ORDER BY
    -- explicit stage order, not alphabetical/count order
    indexOf(['impression','start','firstQuartile','midpoint','thirdQuartile','complete','error'], event_type);

-- ------------------------------------------------------------
-- SCATTER - price vs. latency, outlier-spotting
-- ------------------------------------------------------------

SELECT
    latency_ms,
    price,
    dsp_name
FROM bid_events
LIMIT 5000;

-- ------------------------------------------------------------
-- STORAGE / COMPRESSION (bar chart, system.parts) - the "full power"
-- proof point once bulk_scale_demo.sql has been run at 1B rows
-- ------------------------------------------------------------

SELECT
    table,
    formatReadableQuantity(sum(rows))               AS row_count,
    formatReadableSize(sum(data_compressed_bytes))   AS compressed,
    formatReadableSize(sum(data_uncompressed_bytes)) AS uncompressed,
    round(sum(data_uncompressed_bytes) / greatest(sum(data_compressed_bytes), 1), 1) AS compression_ratio
FROM system.parts
WHERE database = 'vast_poc' AND active
  AND table IN ('bid_events', 'bid_events_scale_demo', 'reconciled_events', 'tracking_events')
GROUP BY table
ORDER BY table;

-- The "wow" query - full aggregation across up to 1B rows, 2 GROUP BY
-- keys. Watch the "Elapsed" line in clickhouse-client output.
SELECT
    publisher_id,
    dsp_name,
    count()                     AS bids,
    round(avg(price), 2)          AS avg_price,
    quantile(0.95)(latency_ms)      AS p95_latency_ms
FROM bid_events_scale_demo
GROUP BY publisher_id, dsp_name
ORDER BY bids DESC
LIMIT 20;
