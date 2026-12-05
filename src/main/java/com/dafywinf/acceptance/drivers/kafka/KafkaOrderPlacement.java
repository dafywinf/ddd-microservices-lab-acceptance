package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.OrderPlacement;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link OrderPlacement} by publishing {@code OrderPlaced} to {@code orders.v1}, as order-service's outbox does: for
 * inventory-service's component tier, where order-service isn't running. {@link #place} returns once the broker has
 * acknowledged the record ({@code acks=all}); a send that fails or takes over 10 s throws.
 * <p>
 * One producer for the run, owned and closed by the environment.
 */
public final class KafkaOrderPlacement implements OrderPlacement, AutoCloseable {

    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final String topic;
    private final KafkaProducer<String, String> producer;

    public KafkaOrderPlacement(String bootstrapServers, String topic) {
        this.topic = topic;
        this.producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ProducerConfig.ACKS_CONFIG, "all"),
                new StringSerializer(), new StringSerializer());
    }

    @Override
    public void place(String orderId, List<Line> lines) {
        var record = new ProducerRecord<>(topic, orderId, Wire.orderPlaced(orderId, lines));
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
