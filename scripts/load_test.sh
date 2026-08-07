#!/usr/bin/env bash
# Fires real VAST requests at the mock SSP (simulating Amagi) so the real
# ad-request -> bid -> reconciled-events pipeline produces real data for
# ClickHouse to consume. Nothing here is synthetic - every row that lands
# in ClickHouse went through mock-ssp's actual pod allocation and
# streams-reconciler's actual join logic.
#
# Usage: ./load_test.sh [count] [concurrency]
set -eu

SSP_URL=${SSP_URL:-http://localhost:8080/vast}
N=${1:-500}
CONCURRENCY=${2:-20}

GENRES=(Sports News Comedy Drama Kids)
DEVICES=(Roku Samsung Apple Amazon)
# 10 publishers, each with one owned app bundle - lets publisher-level
# dashboards (fill rate, revenue, DSP mix by publisher_id) actually have
# something to group by instead of an empty string.
PUBLISHERS=(pub-001 pub-002 pub-003 pub-004 pub-005 pub-006 pub-007 pub-008 pub-009 pub-010)
APP_BUNDLES=(com.streamflix.app com.sportshub.ctv com.newsnow.app com.kidszone.app com.musicwave.app com.livegametv.app com.homecooktv.app com.travelreel.app com.fitstream.app com.docuverse.app)

fire_one() {
    genre=${GENRES[$((RANDOM % ${#GENRES[@]}))]}
    device=${DEVICES[$((RANDOM % ${#DEVICES[@]}))]}
    idx=$((RANDOM % ${#PUBLISHERS[@]}))
    publisher=${PUBLISHERS[$idx]}
    bundle=${APP_BUNDLES[$idx]}
    slots=$(( (RANDOM % 3) + 1 ))
    curl -s -o /dev/null -w "" \
        "${SSP_URL}?w=1920&h=1080&pod_max_dur=60&pod_ad_slots=${slots}&content_id=req-${RANDOM}-${RANDOM}&content_genre=${genre}&device_make=${device}&publisher_id=${publisher}&app_bundle=${bundle}"
}
export -f fire_one
export SSP_URL

# GENRES/DEVICES/PUBLISHERS are bash arrays - re-declare inside the exported
# function's shell via a small wrapper instead of trying to export arrays directly.
run() {
    for i in $(seq 1 "$N"); do
        echo "$i"
    done | xargs -P "$CONCURRENCY" -I{} bash -c '
        GENRES=(Sports News Comedy Drama Kids)
        DEVICES=(Roku Samsung Apple Amazon)
        PUBLISHERS=(pub-001 pub-002 pub-003 pub-004 pub-005 pub-006 pub-007 pub-008 pub-009 pub-010)
        APP_BUNDLES=(com.streamflix.app com.sportshub.ctv com.newsnow.app com.kidszone.app com.musicwave.app com.livegametv.app com.homecooktv.app com.travelreel.app com.fitstream.app com.docuverse.app)
        genre=${GENRES[$((RANDOM % 5))]}
        device=${DEVICES[$((RANDOM % 4))]}
        idx=$((RANDOM % 10))
        publisher=${PUBLISHERS[$idx]}
        bundle=${APP_BUNDLES[$idx]}
        slots=$(( (RANDOM % 3) + 1 ))
        curl -s -o /dev/null "'"${SSP_URL}"'?w=1920&h=1080&pod_max_dur=60&pod_ad_slots=${slots}&content_id=req-${RANDOM}-${RANDOM}&content_genre=${genre}&device_make=${device}&publisher_id=${publisher}&app_bundle=${bundle}"
    '
}

echo "Firing ${N} requests at ${SSP_URL} (concurrency ${CONCURRENCY})..."
run
echo "Done. Give streams-reconciler a couple seconds to catch up, then query ClickHouse."
