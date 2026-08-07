package com.adtech.poc.ssp;

import com.adtech.poc.common.model.openrtb.BidRequest;
import com.adtech.poc.common.model.openrtb.BidResponse;
import com.adtech.poc.common.nettyclient.NettyHttpClient;
import com.adtech.poc.common.util.JsonUtil;

import java.util.List;
import java.util.concurrent.CompletableFuture;


public final class DspClient {

    private final NettyHttpClient httpClient;
    private final List<String> dspEndpoints;
    private final long timeoutMs;

    public DspClient(NettyHttpClient httpClient, List<String> dspEndpoints, long timeoutMs) {
        this.httpClient = httpClient;
        this.dspEndpoints = dspEndpoints;
        this.timeoutMs = timeoutMs;
    }

    public List<CompletableFuture<DspResult>> fanOut(BidRequest bidRequest) {
        String body = JsonUtil.toJson(bidRequest);
        return dspEndpoints.stream()
                .map(endpoint -> call(endpoint, body))
                .toList();
    }

    private CompletableFuture<DspResult> call(String endpoint, String body) {
        long start = System.currentTimeMillis();
        return httpClient.post(endpoint + "/bid", body, timeoutMs)
                .thenApply(resp -> {
                    long latency = System.currentTimeMillis() - start;
                    BidResponse br = resp.statusCode() == 200
                            ? JsonUtil.fromJson(resp.body(), BidResponse.class)
                            : null;
                    return new DspResult(endpoint, br, latency);
                })
//                .exceptionally(ex -> new DspResult(endpoint, null, System.currentTimeMillis() - start));
                .exceptionally(ex -> {
                    ex.printStackTrace();

                    System.out.println("DSP call failed: " + endpoint);

                    return new DspResult(endpoint, null, System.currentTimeMillis() - start);
                });
    }

    public record DspResult(String dspEndpoint, BidResponse response, long latencyMs) {}
}
