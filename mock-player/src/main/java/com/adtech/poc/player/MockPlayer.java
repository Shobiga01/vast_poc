package com.adtech.poc.player;

import com.adtech.poc.common.nettyclient.NettyHttpClient;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Automates step 5 of the top-level README ("simulate the player firing
 * tracking pixels"): fetches VAST from mock-ssp, then plays the returned
 * pod like a real player would -- firing Impression immediately per slot,
 * then start/firstQuartile/midpoint/thirdQuartile/complete at times
 * proportional to that slot's declared Duration -- instead of pulling
 * adId/dsp out of the response by hand and curling tracker-service one
 * event at a time.
 *
 * Doesn't touch any other module's logic; it's a client, same as curl was.
 *
 * Usage (see README for the full flag list):
 *   mvn -pl mock-player exec:java -Dexec.args="--param w=1920 --param h=1080 --param pod_ad_slots=3 --param content_genre=Sports"
 *   mvn -pl mock-player exec:java -Dexec.args="--url 'http://localhost:8080/vast?...'"
 */
public class MockPlayer {

    private static final List<String> QUARTILE_EVENTS =
            List.of("start", "firstQuartile", "midpoint", "thirdQuartile", "complete");
    private static final List<Double> QUARTILE_FRACTIONS =
            List.of(0.0, 0.25, 0.5, 0.75, 0.999);

    private static final long HTTP_TIMEOUT_MS = 5000;

    public static void main(String[] args) throws Exception {
        Map<String, String> flags = parseFlags(args);
        String sspBase = flags.getOrDefault("ssp",
                System.getenv().getOrDefault("SSP_BASE_URL", "http://localhost:8080"));
        double speed = Double.parseDouble(flags.getOrDefault("speed",
                System.getenv().getOrDefault("PLAYBACK_SPEED", "20")));
        String vastUrl = flags.containsKey("url") ? flags.get("url") : buildVastUrl(sspBase, flags);

        System.out.println("Requesting VAST:  " + vastUrl);
        System.out.println("Playback speed:   " + speed + "x" + (speed == 1.0 ? " (realtime)" : ""));

        NettyHttpClient httpClient = new NettyHttpClient();
        AtomicInteger firedCount = new AtomicInteger();
        AtomicInteger okCount = new AtomicInteger();

        try {
            NettyHttpClient.HttpResult vastResult =
                    httpClient.get(vastUrl, HTTP_TIMEOUT_MS).get(HTTP_TIMEOUT_MS + 2000, TimeUnit.MILLISECONDS);

            if (vastResult.statusCode() != 200) {
                System.err.println("VAST request failed: HTTP " + vastResult.statusCode());
                return;
            }

            List<PodAd> ads = VastParser.parse(vastResult.body());
            if (ads.isEmpty()) {
                System.out.println("\nNo <Ad> elements in the VAST response (no-fill) -- nothing to play.");
                return;
            }

            List<Integer> sequences = ads.stream().map(PodAd::sequence).toList();
            System.out.println("\nPod resolved: " + ads.size() + " ad(s), sequence " + sequences);

            for (PodAd ad : ads) {
                playAd(httpClient, ad, speed, firedCount, okCount);
            }
        } finally {
            httpClient.close();
        }

        int failed = firedCount.get() - okCount.get();
        System.out.println("\nSummary");
        System.out.println("-------");
        System.out.println("Pixels fired: " + firedCount.get() + "  |  succeeded: " + okCount.get()
                + "  |  failed: " + failed);
        if (failed > 0) {
            System.out.println(
                    "Failures against *.mock-adserver.local are expected -- those are the DSP's\n" +
                    "own fake ad-server URLs baked into its creative and don't resolve to anything\n" +
                    "real in this POC. Anything failing against localhost:8090/track is worth\n" +
                    "investigating (that's the real tracker-service).");
        }
    }

    private static void playAd(NettyHttpClient httpClient, PodAd ad, double speed,
                                AtomicInteger firedCount, AtomicInteger okCount) throws InterruptedException {
        System.out.println("\n\u25B6 Playing " + ad.id() + " (sequence " + ad.sequence()
                + ", " + ad.durationSeconds() + "s declared duration)");
        System.out.println("-".repeat(60));

        fireAndLog(httpClient, "impression", ad.impressionUrls(), firedCount, okCount);

        long simDurationMs = (long) ((ad.durationSeconds() * 1000L) / speed);
        long lastOffsetMs = 0;

        for (int i = 0; i < QUARTILE_EVENTS.size(); i++) {
            long targetOffsetMs = ad.durationSeconds() == 0 ? 0 : (long) (QUARTILE_FRACTIONS.get(i) * simDurationMs);
            long waitMs = Math.max(0, targetOffsetMs - lastOffsetMs);
            if (waitMs > 0) Thread.sleep(waitMs);
            lastOffsetMs = targetOffsetMs;

            String event = QUARTILE_EVENTS.get(i);
            List<String> urls = ad.trackingUrlsByEvent().getOrDefault(event, List.of());
            fireAndLog(httpClient, event, urls, firedCount, okCount);
        }

        System.out.println("\u25A0 Finished " + ad.id());
    }

    /** Fires every URL for an event concurrently and blocks until all have responded (or failed). */
    private static void fireAndLog(NettyHttpClient httpClient, String event, List<String> urls,
                                    AtomicInteger firedCount, AtomicInteger okCount) {
        List<CompletableFuture<Void>> futures = new ArrayList<>();
        for (String url : urls) {
            long startedAt = System.currentTimeMillis();
            firedCount.incrementAndGet();
            CompletableFuture<Void> future = httpClient.get(url, HTTP_TIMEOUT_MS)
                    .handle((result, ex) -> {
                        long elapsedMs = System.currentTimeMillis() - startedAt;
                        if (ex != null) {
                            System.out.printf("  [%-13s] FAILED (%-20s) %5dms  %s%n",
                                    event, rootMessage(ex), elapsedMs, url);
                        } else {
                            boolean ok = result.statusCode() >= 200 && result.statusCode() < 300;
                            if (ok) okCount.incrementAndGet();
                            System.out.printf("  [%-13s] %-7s %-3d %11s%5dms  %s%n",
                                    event, ok ? "OK" : "NON-2xx", result.statusCode(), "", elapsedMs, url);
                        }
                        return null;
                    });
            futures.add(future);
        }
        CompletableFuture.allOf(futures.toArray(new CompletableFuture[0])).join();
    }

    private static String rootMessage(Throwable t) {
        Throwable cause = t;
        while (cause.getCause() != null) cause = cause.getCause();
        String msg = cause.getMessage();
        return msg == null ? cause.getClass().getSimpleName() : msg;
    }

    private static Map<String, String> parseFlags(String[] args) {
        Map<String, String> flags = new LinkedHashMap<>();
        List<String> paramPairs = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            String arg = args[i];
            switch (arg) {
                case "--ssp" -> flags.put("ssp", args[++i]);
                case "--url" -> flags.put("url", args[++i]);
                case "--speed" -> flags.put("speed", args[++i]);
                case "--realtime" -> flags.put("speed", "1");
                case "--param" -> paramPairs.add(args[++i]);
                default -> throw new IllegalArgumentException("Unrecognized argument: " + arg);
            }
        }
        if (!paramPairs.isEmpty()) flags.put("__params__", String.join("\u0001", paramPairs));
        return flags;
    }

    private static String buildVastUrl(String sspBase, Map<String, String> flags) {
        String rawParams = flags.get("__params__");
        if (rawParams == null || rawParams.isEmpty()) return sspBase + "/vast";

        StringBuilder query = new StringBuilder();
        for (String pair : rawParams.split("\u0001")) {
            int eq = pair.indexOf('=');
            String key = eq >= 0 ? pair.substring(0, eq) : pair;
            String value = eq >= 0 ? pair.substring(eq + 1) : "";
            if (query.length() > 0) query.append('&');
            query.append(urlEncode(key)).append('=').append(urlEncode(value));
        }
        return sspBase + "/vast?" + query;
    }

    private static String urlEncode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }
}
