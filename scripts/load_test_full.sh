#!/usr/bin/env bash
# Unlike load_test.sh (plain curl), this uses mock-player, which actually
# parses the VAST response and fires impression/start/quartile/complete
# pixels - the only thing that populates tracking-events. Needed to
# demonstrate Section 8's full "Tracking" validation row.
#
# Slower than load_test.sh: each call is a fresh `mvn exec:java` (JVM +
# Maven startup cost), and playback itself takes wall-clock time (scaled
# down via --speed). Expect tens of requests/minute, not hundreds/second -
# that's fine, this generator's job is lifecycle completeness, not volume.
# load_test.sh is still what you'd use for raw ad-request/bid volume.
#
# Usage: ./load_test_full.sh [count] [concurrency] [speed]
set -eu

SSP_URL=${SSP_URL:-http://localhost:8080}
N=${1:-30}
CONCURRENCY=${2:-4}
SPEED=${3:-50}   # playback speed multiplier - higher = faster fake-play

cd "$(dirname "$0")/.."

GENRES=(Sports News Comedy Drama Kids)
PUBLISHERS=(pub-001 pub-002 pub-003 pub-004 pub-005 pub-006 pub-007 pub-008 pub-009 pub-010)
APP_BUNDLES=(com.streamflix.app com.sportshub.ctv com.newsnow.app com.kidszone.app com.musicwave.app com.livegametv.app com.homecooktv.app com.travelreel.app com.fitstream.app com.docuverse.app)

echo "Firing ${N} full-lifecycle requests via mock-player (concurrency ${CONCURRENCY}, speed ${SPEED}x)..."

seq 1 "$N" | xargs -P "$CONCURRENCY" -I{} bash -c '
    GENRES=(Sports News Comedy Drama Kids)
    PUBLISHERS=(pub-001 pub-002 pub-003 pub-004 pub-005 pub-006 pub-007 pub-008 pub-009 pub-010)
    APP_BUNDLES=(com.streamflix.app com.sportshub.ctv com.newsnow.app com.kidszone.app com.musicwave.app com.livegametv.app com.homecooktv.app com.travelreel.app com.fitstream.app com.docuverse.app)
    genre=${GENRES[$((RANDOM % 5))]}
    idx=$((RANDOM % 10))
    publisher=${PUBLISHERS[$idx]}
    bundle=${APP_BUNDLES[$idx]}
    slots=$(( (RANDOM % 3) + 1 ))
    mvn -q -pl mock-player exec:java -Dexec.args="--ssp '"${SSP_URL}"' --speed '"${SPEED}"' --param pod_max_dur=60 --param pod_ad_slots=${slots} --param content_genre=${genre} --param content_id=req-${RANDOM}-${RANDOM} --param publisher_id=${publisher} --param app_bundle=${bundle}"
'

echo "Done. tracking-events should now have impression/start/quartile/complete rows, not just ad-request/bid."
