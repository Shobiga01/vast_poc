package com.adtech.poc.ssp;

import com.adtech.poc.common.nettyclient.NettyHttpClient;

import java.util.List;
import java.util.concurrent.CompletableFuture;


public final class WinNotifier {

    private final NettyHttpClient httpClient;
    private final long timeoutMs;

    public WinNotifier(NettyHttpClient httpClient, long timeoutMs) {
        this.httpClient = httpClient;
        this.timeoutMs = timeoutMs;
    }

  
    public CompletableFuture<Boolean> notifyWin(PodAllocator.CandidateBid winner) {
        String nurl = winner.bid().nurl();
        if (nurl == null || nurl.isBlank()) {
            return CompletableFuture.completedFuture(false);
        }
        return httpClient.get(nurl, timeoutMs)
                .thenApply(resp -> resp.statusCode() / 100 == 2)
                .exceptionally(ex -> false);
    }

    public List<CompletableFuture<Boolean>> notifyWinners(List<PodAllocator.CandidateBid> winners) {
        return winners.stream().map(this::notifyWin).toList();
    }
}
