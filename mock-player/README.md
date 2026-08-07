# mock-player

Automates step 5 of the top-level README ("simulate the player firing
tracking pixels"). Instead of pulling `adId`/`dsp` out of the VAST response
by hand and curling `tracker-service` one event at a time, this fetches
`/vast` from `mock-ssp` and fires every tracking pixel in the returned pod
automatically, the way a real media player would as it plays.

Plain Java, no Spring, built on the same `NettyHttpClient` (`common`
module) every other module already uses for outbound calls -- it's just
another client, same as `curl` was. **No logic in any other module was
changed** to add this; it's purely additive (one new module directory, one
line in the parent `pom.xml`'s `<modules>`).

## What it does

1. `GET`s `/vast` from `mock-ssp` (or a full VAST URL you already have).
2. Parses the XML into an ordered list of pod slots (`VastParser`), each
   with its `Impression` URL(s), `Duration`, and every `Tracking` URL
   grouped by event name.
3. Plays the pod in `sequence` order: fires `impression` immediately per
   slot, then `start` / `firstQuartile` / `midpoint` / `thirdQuartile` /
   `complete` at times proportional to that slot's declared `Duration`
   (compressed by `--speed`, default 20x, so you're not waiting around).
4. Fires **every** URL registered for an event, not just one -- your
   `VastComposer` deliberately lets the DSP's own tracking and the SSP's
   injected tracking share an event name (two `start` nodes, say), and a
   real player fires both.
5. Logs each pixel with status/latency, then a summary.

## Run

With the rest of the stack up per the top-level README:

```bash
mvn -pl mock-player exec:java -Dexec.args="--param w=1920 --param h=1080 --param pod_max_dur=60 --param pod_ad_slots=3 --param content_id=orlrd-greenway-ford-dcjr --param content_genre=Sports --param 'content_title=Local News at 5'"
```

Or with a full VAST URL directly (e.g. copied from the top-level README's
own curl example):

```bash
mvn -pl mock-player exec:java -Dexec.args="--url 'http://localhost:8080/vast?w=1920&h=1080&pod_max_dur=60&pod_ad_slots=3&content_id=orlrd-greenway-ford-dcjr&content_genre=Sports&content_title=Local%20News%20at%205'"
```

Flags (all passed via `-Dexec.args="..."`):

| Flag | Default | Meaning |
|---|---|---|
| `--ssp <url>` | `http://localhost:8080` | Base URL of `mock-ssp` (used with `--param`) |
| `--param key=value` | — | Repeatable; forwarded as query params on `/vast` |
| `--url <url>` | — | Use a full VAST URL directly instead of `--ssp`/`--param` |
| `--speed <n>` | `20` | Compress each ad's declared duration by `n`x |
| `--realtime` | — | Shortcut for `--speed 1`, waits real ad durations |

`SSP_BASE_URL` and `PLAYBACK_SPEED` env vars work as fallbacks for `--ssp`
and `--speed`, matching how the other modules (`TRACKER_BASE_URL`,
`DSP_PORT`, etc.) take config.

## Expected output

```
▶ Playing pod-slot-1 (sequence 1, 15s declared duration)
------------------------------------------------------------
  [impression   ] OK      204              4ms  http://localhost:8090/track?event=impression&requestId=...
  [impression   ] FAILED (UnknownHostException) 6ms  http://dv360-mock.mock-adserver.local/track/impression?imp=...
  [start        ] OK      204              3ms  http://localhost:8090/track?event=start&requestId=...
  ...
```

`FAILED` lines against `*.mock-adserver.local` are expected and harmless --
that's the DSP's *own* tracking baked into its mock creative
(`DspHandler.buildVast`), pointing at a fake ad-server domain that was
never meant to resolve to anything real in this POC. Everything hitting
`localhost:8090/track` is the one to watch -- that's what flows into
Kafka → the streams reconciler → Elasticsearch.

## Files

- `MockPlayer.java` — CLI entrypoint: arg parsing, playback timing, firing
  pixels via `NettyHttpClient`, logging
- `VastParser.java` — DOM-based VAST parser (mirrors `VastComposer`'s own
  DOM approach, just reading instead of building), tolerant of CDATA vs.
  plain text and single vs. multiple `Impression`/`Tracking` nodes per event
- `PodAd.java` — plain record holding one parsed pod slot's tracking data
