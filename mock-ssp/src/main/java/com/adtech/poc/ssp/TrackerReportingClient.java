package com.adtech.poc.ssp;

import com.adtech.poc.common.model.events.AdRequestEvent;
import com.adtech.poc.common.model.events.BidEvent;
import com.adtech.poc.common.nettyclient.NettyHttpClient;
import com.adtech.poc.common.util.JsonUtil;


public final class TrackerReportingClient {

    private final NettyHttpClient httpClient;
    private final String trackerBaseUrl;
    private final long timeoutMs;

    public TrackerReportingClient(NettyHttpClient httpClient, String trackerBaseUrl, long timeoutMs) {
        this.httpClient = httpClient;
        this.trackerBaseUrl = trackerBaseUrl;
        this.timeoutMs = timeoutMs;
    }

    public void logAdRequest(AdRequestEvent event) {
        post("/log/request", JsonUtil.toJson(event));
    }

    public void logBidEvent(BidEvent event) {
        post("/log/bid", JsonUtil.toJson(event));
    }

    private void post(String path, String body) {
        httpClient.post(trackerBaseUrl + path, body, timeoutMs)
                .exceptionally(ex -> null); 
}
