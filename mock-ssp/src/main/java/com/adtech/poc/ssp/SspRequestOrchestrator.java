package com.adtech.poc.ssp;

import com.adtech.poc.common.model.context.AppContext;
import com.adtech.poc.common.model.context.ClientContext;
import com.adtech.poc.common.model.context.ContentContext;
import com.adtech.poc.common.model.context.ContextualSignals;
import com.adtech.poc.common.model.context.DeviceContext;
import com.adtech.poc.common.model.context.PrivacyContext;
import com.adtech.poc.common.model.events.AdRequestEvent;
import com.adtech.poc.common.model.events.BidEvent;
import com.adtech.poc.common.model.openrtb.BidRequest;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;


public final class SspRequestOrchestrator {

    private final DspClient dspClient;
    private final TrackerReportingClient trackerReportingClient;
    private final WinNotifier winNotifier;
    private final String trackerBaseUrl;
    private final long fanOutTimeoutMs;

    public SspRequestOrchestrator(DspClient dspClient, TrackerReportingClient trackerReportingClient,
                                   WinNotifier winNotifier, String trackerBaseUrl, long fanOutTimeoutMs) {
        this.dspClient = dspClient;
        this.trackerReportingClient = trackerReportingClient;
        this.winNotifier = winNotifier;
        this.trackerBaseUrl = trackerBaseUrl;
        this.fanOutTimeoutMs = fanOutTimeoutMs;
    }

   
    public CompletableFuture<String> handle(Map<String, List<String>> params) {
        String requestId = UUID.randomUUID().toString();
        String publisherId = param(params, "publisher_id");


        int podMaxDur = intParam(params, "pod_max_dur", 30);
        int podAdSlots = intParam(params, "pod_ad_slots", 1);

        trackerReportingClient.logAdRequest(new AdRequestEvent(requestId, podMaxDur, podAdSlots,
                System.currentTimeMillis(), buildContentContext(params), buildAppContext(params),
                buildDeviceContext(params), buildPrivacyContext(params), buildClientContext(params),
                buildContextualSignals(params)));

        BidRequest bidRequest = OpenRtbBuilder.build(requestId, params);
        List<CompletableFuture<DspClient.DspResult>> futures = dspClient.fanOut(bidRequest);
        System.out.println("Received VAST request");
        System.out.println("Sending to " + futures.size() + " DSPs");
        CompletableFuture<String> result = new CompletableFuture<>();
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0]))
                .completeOnTimeout(null, fanOutTimeoutMs + 200, TimeUnit.MILLISECONDS)
                .whenComplete((v, ex) -> {
                    String vastXml = allocateAndCompose(futures, requestId, publisherId, podMaxDur, podAdSlots);
                    result.complete(vastXml);
                });

        System.out.println("All DSP requests completed");
        return result;
    }

    private String allocateAndCompose(List<CompletableFuture<DspClient.DspResult>> futures,
                                       String requestId, String publisherId, int podMaxDur, int podAdSlots) {
        List<PodAllocator.CandidateBid> candidates = new ArrayList<>();
        for (CompletableFuture<DspClient.DspResult> f : futures) {
            DspClient.DspResult result = f.getNow(null);
            if (result == null || result.response() == null) continue;
            for (var seatBid : result.response().seatbid()) {
                for (var bid : seatBid.bid()) {
                    int duration = bid.dur() > 0 ? bid.dur() : 15;
                    candidates.add(new PodAllocator.CandidateBid(result.dspEndpoint(), bid, duration));
                }
            }
        }
        for (CompletableFuture<DspClient.DspResult> f : futures) {
            DspClient.DspResult r = f.getNow(null);

            System.out.println("DSP Result = " + r);
        }
        PodAllocator.Allocation allocation = PodAllocator.allocate(candidates, podMaxDur, podAdSlots);

        reportAllocation(allocation, requestId, publisherId);

        try {
            return allocation.winners().isEmpty()
                    ? "<VAST version=\"3.0\"/>"
                    : VastComposer.compose(allocation.winners(), requestId, publisherId, trackerBaseUrl);
        } catch (Exception e) {
            return "<VAST version=\"3.0\"/>";
        }
    }

   
    private void reportAllocation(PodAllocator.Allocation allocation, String requestId, String publisherId) {
        for (PodAllocator.CandidateBid c : allocation.allBids()) {
            boolean won = allocation.winners().contains(c);
            if (won) {
                winNotifier.notifyWin(c).whenComplete((notified, ex) ->
                        trackerReportingClient.logBidEvent(new BidEvent(requestId, publisherId, c.dspEndpoint(), c.bid().impid(),
                                c.bid().price(), true, 0, System.currentTimeMillis(), Boolean.TRUE.equals(notified))));
            } else {
                trackerReportingClient.logBidEvent(new BidEvent(requestId, publisherId, c.dspEndpoint(), c.bid().impid(),
                        c.bid().price(), false, 0, System.currentTimeMillis(), false));
            }
        }
    }

    private static ContentContext buildContentContext(Map<String, List<String>> params) {
        return new ContentContext(
                param(params, "content_id"), param(params, "content_title"), param(params, "content_series"),
                param(params, "content_season"), param(params, "content_episode"), param(params, "content_genre"),
                param(params, "rating"), param(params, "language"), param(params, "channel_name"),
                param(params, "network_name"), param(params, "content_livestream"),
                param(params, "content_producer_name"));
    }

    private static AppContext buildAppContext(Map<String, List<String>> params) {
        return new AppContext(param(params, "app_name"), param(params, "app_bundle"), param(params, "app_store_url"),
                param(params, "publisher_id"));
    }

    private static DeviceContext buildDeviceContext(Map<String, List<String>> params) {
        return new DeviceContext(param(params, "did"), param(params, "ifa_type"), param(params, "device_make"),
                param(params, "device_model"));
    }

    private static PrivacyContext buildPrivacyContext(Map<String, List<String>> params) {
        return new PrivacyContext(param(params, "gdpr"), param(params, "gdpr_consent"), param(params, "us_privacy"),
                param(params, "coppa"), param(params, "lmt"), param(params, "dnt"));
    }

    private static ClientContext buildClientContext(Map<String, List<String>> params) {
        return new ClientContext(intParam(params, "w", 1920), intParam(params, "h", 1080),
                param(params, "cb"), param(params, "ip"), param(params, "ua"));
    }

    private static ContextualSignals buildContextualSignals(Map<String, List<String>> params) {
        return new ContextualSignals(param(params, "iris_id"), param(params, "iris_context"));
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


    private static String param(Map<String, List<String>> params, String key) {
        List<String> v = params.get(key);
        return (v == null || v.isEmpty() || v.get(0).isEmpty()) ? null : v.get(0);
    }
}
