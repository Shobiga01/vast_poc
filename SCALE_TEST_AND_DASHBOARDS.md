# Is the publisher_id flow correct? + how to test at scale + dashboards

## 1. Flow check: yes, correctly wired - with one gap, now fixed

Traced it end-to-end through the code:

`publisher_id` query param → `SspRequestOrchestrator.buildAppContext()` →
`AppContext.publisherId` → `AdRequestEvent`/`ReconciledEvent` (JSON, nested
under `app.publisherId`) and `BidEvent` (JSON, top-level `publisherId`) →
Kafka (`ad-request-events`, `bid-events`, `reconciled-events` topics) →
ClickHouse materialized views (`mv_ad_request_events`, `mv_bid_events`,
`mv_reconciled_events`) → `publisher_id LowCardinality(String)` columns on
`ad_request_events`, `bid_events`, `reconciled_events`. Also flows into
VAST tracking URLs via `VastComposer` → `TrackerHandler` →
`TrackingEvent.publisherId` → `tracking_events`. Every hop is consistent -
JSON key names line up with what each materialized view extracts.

**The one real gap**: `scripts/load_test.sh` and `load_test_full.sh` never
sent `publisher_id` (or `app_bundle`) as a query param, so every real
request through the pipeline would carry `publisher_id = null` →
empty string in ClickHouse. The wiring was correct; there was nothing to
wire it *from*. Fixed in this delivery - both scripts (and their `.ps1`
equivalents) now randomly assign one of 10 publishers
(`pub-001`...`pub-010`, each with a matching `app_bundle`) per request.
Same 10 publishers are used in the updated `bulk_scale_demo.sql`, so
queries written against synthetic data work unmodified against real data.

**Files changed**: `scripts/load_test.sh`, `scripts/load_test.ps1`,
`scripts/load_test_full.sh`, `scripts/load_test_full.ps1`,
`clickhouse/bulk_scale_demo.sql` (added `publisher_id` column - it had
drifted out of sync with `bid_events`'s real schema, which already had it).

**New file**: `clickhouse/analytics_dashboards.sql` - dashboard-ready
queries, described below.

## 2. Testing at 50M / billion scale

Two different things are being tested here - don't conflate them:

- **Real pipeline volume** (`load_test.sh`): proves the actual Java
  services (mock-ssp, mock-dsp, streams-reconciler, ClickHouse Kafka
  ingestion) hold up under load. Realistic ceiling is thousands-to-low-
  millions of requests in a demo session, limited by single-node Kafka/
  ClickHouse and the JVM services, not by ClickHouse's storage engine.
- **Storage/query engine scale** (`bulk_scale_demo.sql`): proves
  ClickHouse itself - the thing you're actually evaluating - handles
  50M/1B rows fine. Generated server-side, no network/Kafka/JVM in the
  loop, so it isolates "can ClickHouse do this" from "can this POC's
  demo services do this."

### Step-by-step

```bash
# 1. Bring the stack up
docker compose up -d

# 2. Real-pipeline traffic - now with publisher_id
./scripts/load_test.sh 2000 20        # ad-request/bid volume, fast
./scripts/load_test_full.sh 30 4 50   # full lifecycle incl. tracking-events, slower

# 3. Verify real data has publisher_id populated (should NOT be empty)
docker exec -it vast-poc-clickhouse clickhouse-client --query \
  "SELECT publisher_id, count() FROM bid_events GROUP BY publisher_id ORDER BY count() DESC"

# 4. Scale test - rehearse at 50M first (default in the file)
docker exec -it vast-poc-clickhouse clickhouse-client --multiquery < clickhouse/bulk_scale_demo.sql

# 5. For the real "billions" moment: edit clickhouse/bulk_scale_demo.sql,
#    change `FROM numbers(50000000)` to `FROM numbers(1000000000)`, rerun step 4.
#    Watch `docker stats vast-poc-clickhouse` once to see memory/CPU during
#    generation - comfortably within a few GB for this row width, but
#    worth seeing before doing it live.

# 6. Run the dashboard-ready query pack
docker exec -it vast-poc-clickhouse clickhouse-client --multiquery < clickhouse/analytics_dashboards.sql
```

Timing to expect (rough, single-node, modest hardware): 50M rows generates
in well under a minute; 1B rows in low single-digit minutes. The aggregation
queries at the bottom of `analytics_dashboards.sql` (grouped by
`publisher_id, dsp_name` over `bid_events_scale_demo`) should complete in
low single-digit seconds even at 1B rows - that gap between "billion rows"
and "seconds to query" is the actual demo.

## 3. Turning this into dashboards

Both ch-ui (`http://localhost:3488`) and Grafana (`http://localhost:3000`)
are already in `docker-compose.yml`, pointed at this ClickHouse instance.

**ch-ui** supports line, bar, scatter, and area charts in its drag-and-drop
panel builder (no pie/gauge/geomap) - every query in
`clickhouse/analytics_dashboards.sql` is labeled with which chart type it's
meant for:

| Panel type | Chart | Example query in the file |
|---|---|---|
| Live traffic | Line | Requests per minute |
| Win rate trend | Line, multi-series | Win rate by DSP over time |
| SLA trend | Line | p95 latency by hour |
| Yield leaderboard | Bar | Top publishers by bid volume |
| DSP leaderboard | Bar | DSP win rate |
| Latency distribution | Bar (binned) | Latency bucket counts |
| SLA percentiles | Bar | p50/p95/p99 by DSP |
| Publisher diversity | Bar | Distinct DSPs per publisher (`uniqCombined`) |
| Anomaly watch | Bar | Hour-over-hour win-rate delta (`lagInFrame`) |
| Playback funnel | Bar, ordered | Tracking event stage counts |
| Outlier spotting | Scatter | Price vs. latency |
| Compression proof | Bar | `system.parts` by table |

For Grafana, build the pie/gauge/geomap panels ch-ui can't do (device-type
share as a donut, a single-value SLA gauge, revenue-by-country as an actual
map) against the same tables - both tools query the same ClickHouse
instance, so there's no data-layer work either way, just panel config.

Suggested first dashboard to build live: **Publisher Yield** - top
publishers by bid volume (bar), win rate by publisher over time (line),
and distinct DSPs per publisher (bar) - three panels, all newly possible
because `publisher_id` now actually has values in it.
