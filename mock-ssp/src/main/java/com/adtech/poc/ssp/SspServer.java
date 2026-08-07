package com.adtech.poc.ssp;

import com.adtech.poc.common.nettyclient.NettyHttpClient;
import com.adtech.poc.common.nettyserver.NettyServerRunner;

import java.util.Arrays;
import java.util.List;

public class SspServer {
    public static void main(String[] args) throws InterruptedException {
        int port = Integer.parseInt(System.getenv().getOrDefault("SSP_PORT", "8080"));
        String trackerBaseUrl = System.getenv().getOrDefault("TRACKER_BASE_URL", "http://localhost:8090");
        List<String> dspEndpoints = Arrays.asList(
                System.getenv().getOrDefault("DSP_ENDPOINTS",
                        "http://localhost:8081,http://localhost:8082,http://localhost:8083").split(","));
        long timeoutMs = Long.parseLong(System.getenv().getOrDefault("DSP_TIMEOUT_MS", "300"));

        NettyHttpClient httpClient = new NettyHttpClient();
        try {
            DspClient dspClient = new DspClient(httpClient, dspEndpoints, timeoutMs);
            TrackerReportingClient trackerReportingClient = new TrackerReportingClient(httpClient, trackerBaseUrl, timeoutMs);
            WinNotifier winNotifier = new WinNotifier(httpClient, timeoutMs);
            SspRequestOrchestrator orchestrator = new SspRequestOrchestrator(
                    dspClient, trackerReportingClient, winNotifier, trackerBaseUrl, timeoutMs);

            NettyServerRunner.run("Mock SSP (DSPs: " + dspEndpoints + ", tracker: " + trackerBaseUrl + ")",
                    port, () -> new SspHandler(orchestrator));
        } finally {
            httpClient.close();
        }
    }
}
