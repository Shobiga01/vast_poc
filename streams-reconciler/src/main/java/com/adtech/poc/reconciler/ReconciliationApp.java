package com.adtech.poc.reconciler;

import com.adtech.poc.common.model.events.AdRequestEvent;
import com.adtech.poc.common.model.events.BidEvent;
import com.adtech.poc.common.model.events.ReconciledEvent;
import com.adtech.poc.common.model.events.TrackingEvent;
import com.adtech.poc.common.util.Topics;
import org.apache.kafka.common.serialization.Serdes;
import org.apache.kafka.streams.KafkaStreams;
import org.apache.kafka.streams.StreamsBuilder;
import org.apache.kafka.streams.StreamsConfig;
import org.apache.kafka.streams.kstream.Consumed;
import org.apache.kafka.streams.kstream.Grouped;
import org.apache.kafka.streams.kstream.KTable;
import org.apache.kafka.streams.kstream.Materialized;
import org.apache.kafka.streams.kstream.Produced;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Properties;
import java.util.Set;


public class ReconciliationApp {

    public record BidSummary(int bidsReceived, int bidsWon, Set<String> dspsUsed) {
        static BidSummary empty() {
            return new BidSummary(0, 0, new HashSet<>());
        }
    }

    public record TrackingSummary(long impressions, long completes, Set<String> adIdsSeen) {
        static TrackingSummary empty() {
            return new TrackingSummary(0, 0, new HashSet<>());
        }
    }

    public record ReqAndBids(AdRequestEvent request, BidSummary bids) {}

    public static void main(String[] args) {
        String bootstrapServers = System.getenv().getOrDefault("KAFKA_BOOTSTRAP", "localhost:9092");

        Properties props = new Properties();
        props.put(StreamsConfig.APPLICATION_ID_CONFIG, "vast-poc-reconciler");
        props.put(StreamsConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(StreamsConfig.DEFAULT_KEY_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);
        props.put(StreamsConfig.DEFAULT_VALUE_SERDE_CLASS_CONFIG, Serdes.StringSerde.class);

        StreamsBuilder builder = new StreamsBuilder();

        JsonSerde<AdRequestEvent> adRequestSerde = new JsonSerde<>(AdRequestEvent.class);
        JsonSerde<BidEvent> bidEventSerde = new JsonSerde<>(BidEvent.class);
        JsonSerde<TrackingEvent> trackingEventSerde = new JsonSerde<>(TrackingEvent.class);
        JsonSerde<BidSummary> bidSummarySerde = new JsonSerde<>(BidSummary.class);
        JsonSerde<TrackingSummary> trackingSummarySerde = new JsonSerde<>(TrackingSummary.class);
        JsonSerde<ReqAndBids> reqAndBidsSerde = new JsonSerde<>(ReqAndBids.class);
        JsonSerde<ReconciledEvent> reconciledSerde = new JsonSerde<>(ReconciledEvent.class);

        KTable<String, AdRequestEvent> adRequests = builder
                .stream(Topics.AD_REQUEST_EVENTS, Consumed.with(Serdes.String(), adRequestSerde))
                .toTable(Materialized.with(Serdes.String(), adRequestSerde));

        KTable<String, BidSummary> bidSummaries = builder
                .stream(Topics.BID_EVENTS, Consumed.with(Serdes.String(), bidEventSerde))
                .groupByKey(Grouped.with(Serdes.String(), bidEventSerde))
                .aggregate(
                        BidSummary::empty,
                        (key, event, agg) -> {
                            Set<String> dsps = new HashSet<>(agg.dspsUsed());
                            if (event.won()) dsps.add(event.dspName());
                            return new BidSummary(agg.bidsReceived() + 1, agg.bidsWon() + (event.won() ? 1 : 0), dsps);
                        },
                        Materialized.with(Serdes.String(), bidSummarySerde));

        KTable<String, TrackingSummary> trackingSummaries = builder
                .stream(Topics.TRACKING_EVENTS, Consumed.with(Serdes.String(), trackingEventSerde))
                .groupByKey(Grouped.with(Serdes.String(), trackingEventSerde))
                .aggregate(
                        TrackingSummary::empty,
                        (key, event, agg) -> {
                            Set<String> ads = new HashSet<>(agg.adIdsSeen());
                            ads.add(event.adId());
                            long impressions = agg.impressions() + ("impression".equals(event.eventType()) ? 1 : 0);
                            long completes = agg.completes() + ("complete".equals(event.eventType()) ? 1 : 0);
                            return new TrackingSummary(impressions, completes, ads);
                        },
                        Materialized.with(Serdes.String(), trackingSummarySerde));

        KTable<String, ReqAndBids> reqAndBids = adRequests.leftJoin(
                bidSummaries,
                (req, bids) -> new ReqAndBids(req, bids == null ? BidSummary.empty() : bids),
                Materialized.with(Serdes.String(), reqAndBidsSerde));

        KTable<String, ReconciledEvent> reconciled = reqAndBids.leftJoin(
                trackingSummaries,
                (pair, tracking) -> {
                    AdRequestEvent req = pair.request();
                    BidSummary bids = pair.bids();
                    TrackingSummary track = tracking == null ? TrackingSummary.empty() : tracking;

                    int filledSlots = bids.bidsWon();
                    String status = filledSlots == 0 ? "no_fill"
                            : filledSlots < req.podAdSlots() ? "partial_fill"
                            : "full_fill";

                    return new ReconciledEvent(
                            req.requestId(),
                            req.podAdSlots(),
                            filledSlots,
                            new ArrayList<>(bids.dspsUsed()),
                            track.impressions(),
                            status,
                            System.currentTimeMillis(),
                            req.content(),
                            req.app(),
                            req.device(),
                            req.privacy(),
                            req.client(),
                            req.contextual());
                },
                Materialized.with(Serdes.String(), reconciledSerde));

        reconciled.toStream().to(Topics.RECONCILED_EVENTS, Produced.with(Serdes.String(), reconciledSerde));

        KafkaStreams streams = new KafkaStreams(builder.build(), props);
        java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);

        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            streams.close();
            latch.countDown();
            System.out.println("Reconciliation Streams app stopped.");
        }));

        try {
            streams.start();
            System.out.println("Reconciliation Streams app started against " + bootstrapServers);
            latch.await();
        } catch (Throwable e) {
            System.err.println("Error running Streams app: " + e.getMessage());
            System.exit(1);
        }
    }
}
