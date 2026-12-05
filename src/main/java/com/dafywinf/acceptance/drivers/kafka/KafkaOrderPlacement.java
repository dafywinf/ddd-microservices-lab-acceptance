package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.OrderRedelivery;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link OrderPlacement} by publishing {@code OrderPlaced} to {@code orders.v1}, as order-service's outbox does: for
 * inventory-service's component tier, where order-service isn't running. {@link #place} returns once the broker has
 * acknowledged the record ({@code acks=all}); a send that fails or takes over 10 s throws.
 * <p>
 * Also {@link OrderRedelivery}: it remembers each order's latest {@code OrderPlaced} so it can send it again.
 * <p>
 * One producer for the run, owned and closed by the environment.
 */
public final class KafkaOrderPlacement implements OrderPlacement, OrderRedelivery, AutoCloseable {

    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final String topic;
    private final KafkaProducer<String, String> producer;
    private final Map<String, String> latestPayload = new ConcurrentHashMap<>();

    public KafkaOrderPlacement(String bootstrapServers, String topic) {
        this.topic = topic;
        this.producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ProducerConfig.ACKS_CONFIG, "all"),
                new StringSerializer(), new StringSerializer());
    }

    @Override
    public void place(String orderId, List<Line> lines) {
        var payload = Wire.orderPlaced(orderId, lines);
        send(orderId, payload);
        latestPayload.put(orderId, payload);
    }

    @Override
    public void redeliver(String orderId) {
        var payload = latestPayload.get(orderId);
        if (payload == null) {
            throw new IllegalStateException("Can't redeliver " + orderId + ": this run never placed it");
        }
        send(orderId, payload);
        send(orderId, Wire.orderPlaced(orderId, List.of()));
    }

    private void send(String orderId, String payload) {
        var record = new ProducerRecord<>(topic, orderId, payload);
        record.headers().add(Wire.TYPE_HEADER, Wire.ORDER_PLACED.getBytes(StandardCharsets.UTF_8));
        try {
            producer.send(record).get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (ExecutionException | TimeoutException e) {
            throw new IllegalStateException("Could not publish OrderPlaced for " + orderId + " to " + topic, e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Interrupted publishing OrderPlaced for " + orderId, e);
        }
    }

    @Override
    public void close() {
        producer.close();
    }
}
