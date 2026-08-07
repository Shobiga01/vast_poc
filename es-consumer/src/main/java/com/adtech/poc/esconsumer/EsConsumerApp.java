package com.adtech.poc.esconsumer;

import com.adtech.poc.common.util.Topics;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Properties;

/**
 * Deliberately dumb: no Kafka Connect, no ES client library. Just a plain
 * consumer that PUTs each reconciled-events record straight into Elasticsearch
 * via its REST API, keyed by requestId so re-processing upserts rather than
 * duplicating. Good enough for a POC; swap for the official ES sink connector
 * later if this needs to scale.
 */
public class EsConsumerApp {
    public static void main(String[] args) {
        String bootstrapServers = System.getenv().getOrDefault("KAFKA_BOOTSTRAP", "localhost:9092");
        String esBaseUrl = System.getenv().getOrDefault("ES_BASE_URL", "http://localhost:9200");
        String indexName = System.getenv().getOrDefault("ES_INDEX", "reconciled_events");

        Properties props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers);
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "es-sink-consumer");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class.getName());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");

        KafkaConsumer<String, String> consumer = new KafkaConsumer<>(props);
        consumer.subscribe(List.of(Topics.RECONCILED_EVENTS));

        HttpClient httpClient = HttpClient.newHttpClient();

        System.out.println("ES sink consumer started -> " + esBaseUrl + "/" + indexName);

        Runtime.getRuntime().addShutdownHook(new Thread(consumer::wakeup));

        try {
            while (true) {
                ConsumerRecords<String, String> records = consumer.poll(Duration.ofMillis(500));
                for (ConsumerRecord<String, String> record : records) {
                    indexToEs(httpClient, esBaseUrl, indexName, record);
                }
            }
        } catch (org.apache.kafka.common.errors.WakeupException ignored) {
            // shutting down
        } finally {
            consumer.close();
        }
    }

    private static void indexToEs(HttpClient httpClient, String esBaseUrl, String indexName, ConsumerRecord<String, String> record) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(esBaseUrl + "/" + indexName + "/_doc/" + record.key()))
                    .header("Content-Type", "application/json")
                    .PUT(HttpRequest.BodyPublishers.ofString(record.value()))
                    .build();
            HttpResponse<Void> resp = httpClient.send(req, HttpResponse.BodyHandlers.discarding());
            if (resp.statusCode() >= 300) {
                System.err.println("ES index failed [" + resp.statusCode() + "] for " + record.key());
            }
        } catch (Exception e) {
            System.err.println("Failed to index " + record.key() + " to ES: " + e.getMessage());
        }
    }
}
