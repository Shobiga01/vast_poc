-- ============================================================
-- Run these live, one at a time, via:
--   docker exec -it vast-poc-clickhouse clickhouse-client
-- ============================================================

USE vast_poc;

-- Q0: Prove it's live - row count climbing in real time.
-- Run this once before load_test.sh and once after.
SELECT count() FROM reconciled_events_latest;

-- Q0.5 (good talking point): raw messages received vs. unique requests.
-- These will DIFFER - reconciled-events is a KTable changelog, so a
-- request can emit several snapshots as bids/tracking land. This proves
-- you're deliberately deduping to the latest state, not just counting rows.
SELECT
    (SELECT count() FROM reconciled_events)        AS raw_messages_received,
    (SELECT count() FROM reconciled_events_latest) AS unique_requests_deduped;

-- Q1: Confirm the Kafka consumer is actually attached and healthy.
SELECT database, table, is_currently_used
FROM system.kafka_consumers
WHERE table = 'reconciled_events_queue';

-- Q2: Fill rate by status - the core reconciliation metric,
-- straight off real streams-reconciler output.
SELECT
    status,
    count() AS requests,
    round(count() * 100.0 / (SELECT count() FROM reconciled_events_latest), 2) AS pct
FROM reconciled_events_latest
GROUP BY status
ORDER BY requests DESC;

-- Q3: Fill rate by genre x device - the kind of slice-and-dice
-- Kibana was doing, now sub-second on ClickHouse.
SELECT
    content_genre,
    device_make,
    count() AS requests,
    sum(filled_slots) AS total_filled,
    sum(requested_slots) AS total_requested,
    round(sum(filled_slots) * 100.0 / sum(requested_slots), 1) AS fill_rate_pct
FROM reconciled_events_latest
GROUP BY content_genre, device_make
ORDER BY requests DESC;

-- Q4: Which DSPs are winning the most slots (dsps_used is Array(String),
-- ARRAY JOIN unnests it - one row per DSP per request).
SELECT
    dsp,
    count() AS wins
FROM reconciled_events_latest
ARRAY JOIN dsps_used AS dsp
GROUP BY dsp
ORDER BY wins DESC;

-- Q4.5: Publisher-level fill rate - the supply-side business cut unlocked
-- by wiring publisher_id end-to-end.
SELECT
    publisher_id,
    count() AS requests,
    sum(filled_slots) AS total_filled,
    sum(requested_slots) AS total_requested,
    round(sum(filled_slots) * 100.0 / sum(requested_slots), 1) AS fill_rate_pct
FROM reconciled_events_latest
GROUP BY publisher_id
ORDER BY requests DESC;

-- Q5: Compression story - the direct ES-replacement cost argument.
SELECT
    table,
    formatReadableQuantity(sum(rows))               AS row_count,
    formatReadableSize(sum(data_compressed_bytes))   AS compressed_size,
    formatReadableSize(sum(data_uncompressed_bytes)) AS uncompressed_size,
    round(sum(data_uncompressed_bytes) / greatest(sum(data_compressed_bytes), 1), 1) AS compression_ratio
FROM system.parts
WHERE database = 'vast_poc' AND table = 'reconciled_events' AND active
GROUP BY table;

-- ============================================================
-- Raw-topic queries (Phase 2 path - run after clickhouse/init/02_raw_events.sql
-- and either load_test.sh (ad-request/bid volume) or
-- load_test_full.sh (full lifecycle, needed for tracking-events)
-- ============================================================

-- Q6: Tracking event breakdown - THIS is what proves Section 8's full
-- "Impression, start, quartiles, complete, and error" row. reconciled_events
-- only ever had impression + complete; this has all of them.
-- Requires load_test_full.sh, not load_test.sh.
SELECT
    event_type,
    count() AS events
FROM tracking_events
GROUP BY event_type
ORDER BY events DESC;

-- Q7: Bid-level detail the reconciler drops - per-DSP price and latency,
-- not just "won or not". This is the granularity argument.
SELECT
    publisher_id,
    dsp_name,
    count()                          AS bids,
    countIf(won = 1)                  AS wins,
    round(countIf(won = 1) * 100.0 / count(), 2) AS win_rate_pct,
    round(avg(price), 2)               AS avg_price,
    quantile(0.95)(latency_ms)          AS p95_latency_ms
FROM bid_events
GROUP BY publisher_id, dsp_name
ORDER BY bids DESC;

-- Q8: Full-funnel view joining all three raw topics at query time -
-- exactly the kind of join ClickHouse does that streams-reconciler
-- used to do in Kafka Streams. Proves the "let ClickHouse do the join"
-- alternative is real, not just theoretical.
SELECT
    r.request_id,
    r.publisher_id,
    r.content_genre,
    count(DISTINCT b.dsp_name)         AS dsps_bid,
    countIf(b.won = 1)                  AS slots_won,
    countIf(t.event_type = 'impression')  AS impressions,
    countIf(t.event_type = 'complete')     AS completes
FROM ad_request_events r
LEFT JOIN bid_events b ON r.request_id = b.request_id
LEFT JOIN tracking_events t ON r.request_id = t.request_id
GROUP BY r.request_id, r.publisher_id, r.content_genre
ORDER BY r.request_id
LIMIT 20;

-- ============================================================
-- Scale proof (run clickhouse/bulk_scale_demo.sql first)
-- Clearly separate table (bid_events_scale_demo) - synthetic,
-- never mixed into the real bid_events count above.
-- ============================================================

-- Q9: Row count + compression at real scale.
SELECT
    formatReadableQuantity(count())                                        AS rows,
    formatReadableSize(sum(data_compressed_bytes))                          AS compressed,
    round(sum(data_uncompressed_bytes) / greatest(sum(data_compressed_bytes), 1), 1) AS compression_ratio
FROM bid_events_scale_demo
JOIN system.parts ON system.parts.table = 'bid_events_scale_demo' AND system.parts.active
GROUP BY 1;

-- Q10: The "wow" query - aggregate across tens of millions of rows,
-- same shape as Q7 above, watch the elapsed time in the client output.
SELECT
    dsp_name,
    count()                          AS bids,
    countIf(won = 1)                  AS wins,
    round(avg(price), 2)               AS avg_price,
    quantile(0.95)(latency_ms)          AS p95_latency_ms
FROM bid_events_scale_demo
GROUP BY dsp_name
ORDER BY bids DESC;
