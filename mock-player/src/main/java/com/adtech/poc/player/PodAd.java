package com.adtech.poc.player;

import java.util.List;
import java.util.Map;

/**
 * One pod slot pulled out of a VAST response -- the inverse of what
 * {@code VastComposer} in mock-ssp builds. Both the DSP's own tracking and
 * the SSP's injected tracking land in the same {@code trackingUrlsByEvent}
 * lists when they share an event name (e.g. two "start" Tracking nodes),
 * because a real player fires every URL registered for an event, not just
 * one of them.
 */
public record PodAd(
        String id,
        int sequence,
        int durationSeconds,
        List<String> impressionUrls,
        Map<String, List<String>> trackingUrlsByEvent
) {
}
