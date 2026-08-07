package com.adtech.poc.ssp;

import com.adtech.poc.common.model.openrtb.BidRequest;
import com.adtech.poc.common.model.openrtb.Imp;
import com.adtech.poc.common.model.openrtb.Video;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;


public final class OpenRtbBuilder {


    private static final List<String> PASSTHROUGH_PARAMS = List.of(
            "w", "h", "cb", "ip", "ua",
            "app_name", "app_bundle", "app_store_url", "publisher_id",
            "did", "ifa_type", "device_make", "device_model",
            "gdpr", "gdpr_consent", "us_privacy", "coppa", "lmt", "dnt",
            "content_id", "content_title", "content_series", "content_season", "content_episode",
            "content_genre", "rating", "language", "channel_name", "network_name",
            "content_livestream", "content_producer_name",
            "iris_id", "iris_context");

    public static BidRequest build(String requestId, Map<String, List<String>> params) {
        int podMaxDur = intParam(params, "pod_max_dur", 30);
        int podAdSlots = intParam(params, "pod_ad_slots", 1);
        int w = intParam(params, "w", 1920);
        int h = intParam(params, "h", 1080);
        int perSlotBudget = Math.max(podMaxDur / Math.max(podAdSlots, 1), 5);

        List<Imp> imps = new ArrayList<>();
        for (int i = 1; i <= podAdSlots; i++) {
            Video video = new Video(List.of("video/mp4"), w, h, perSlotBudget, 5, List.of(2, 3));
            imps.add(new Imp("slot-" + i, video, 0.0));
        }

        Map<String, Object> ext = new LinkedHashMap<>();
        ext.put("pod_max_dur", podMaxDur);
        ext.put("pod_ad_slots", podAdSlots);
        for (String key : PASSTHROUGH_PARAMS) {
            List<String> v = params.get(key);
            if (v != null && !v.isEmpty() && !v.get(0).isEmpty()) {
                ext.put(key, v.get(0));
            }
        }

        return new BidRequest(requestId, imps, ext);
    }

    private static int intParam(Map<String, List<String>> params, String key, int def) {
        List<String> v = params.get(key);
        if (v == null || v.isEmpty()) return def;
        try {
            return Integer.parseInt(v.get(0));
        } catch (NumberFormatException e) {
            return def;
        }
    }

    private OpenRtbBuilder() {}
}
