package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * {@link OrderPlacement} by publishing {@code OrderPlaced} to {@code orders.v1}, as order-service's outbox does: for
 * inventory-service's component tier, where order-service isn't running. {@link #place} returns once the broker has
 * acknowledged the record ({@code acks=all}); a send that fails or takes over 10 s throws.
 * <p>
 * Also {@link OrderPlacedEvents}: it remembers each order's latest {@code OrderPlaced} so it can send it again.
 * <p>
 * One producer for the run, owned and closed by the environment.
 */
public final class KafkaOrderPlacement implements OrderPlacement, OrderPlacedEvents, AutoCloseable {

    private static final long SEND_TIMEOUT_SECONDS = 10;

    private final String topic;
    private final KafkaProducer<String, String> producer;
    private final Map<String, Wire.OrderPlaced> latest = new ConcurrentHashMap<>();

    public KafkaOrderPlacement(String bootstrapServers, String topic) {
        this.topic = topic;
        this.producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ProducerConfig.ACKS_CONFIG, "all"),
                new StringSerializer(), new StringSerializer());
    }

    @Override
    public String place(String suggestedId, List<Line> lines) {
        var event = Wire.newOrderPlaced(suggestedId, lines);
        send(suggestedId, Wire.json(event));
        latest.put(suggestedId, event);
        return suggestedId;
    }

    @Override
    public String redeliver(String orderId) {
        send(orderId, Wire.json(latestOf(orderId)));
        var marker = Wire.newOrderPlaced(orderId, List.of());
        send(orderId, Wire.json(marker));
        return marker.eventId();
    }

    @Override
    public Optional<String> latestEventId(String orderId) {
        return Optional.ofNullable(latest.get(orderId)).map(Wire.OrderPlaced::eventId);
    }

    private Wire.OrderPlaced latestOf(String orderId) {
        var event = latest.get(orderId);
        if (event == null) {
            throw new IllegalStateException("This run never placed " + orderId);
        }
        return event;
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
