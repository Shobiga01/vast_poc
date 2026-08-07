package com.adtech.poc.tracker;

import com.adtech.poc.common.nettyserver.NettyServerRunner;
import com.adtech.poc.common.util.KafkaProducerFactory;
import org.apache.kafka.clients.producer.KafkaProducer;

public class TrackerServer {
    public static void main(String[] args) throws InterruptedException {
        int port = Integer.parseInt(System.getenv().getOrDefault("TRACKER_PORT", "8090"));
        String bootstrapServers = System.getenv().getOrDefault("KAFKA_BOOTSTRAP", "localhost:9092");

        KafkaProducer<String, String> producer = KafkaProducerFactory.create(bootstrapServers);
        try {
            NettyServerRunner.run("Tracker service (Kafka: " + bootstrapServers + ")", port,
                    () -> new TrackerHandler(producer));
        } finally {
            producer.close();
        }
    }
}
