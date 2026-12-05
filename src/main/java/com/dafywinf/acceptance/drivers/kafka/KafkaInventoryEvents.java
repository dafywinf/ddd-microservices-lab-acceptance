package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@link InventoryEvents} from one consumer on {@code inventory.v1} for the whole run.
 * <p>
 * The consumer has no group: it {@code assign}s itself every partition of the topic, so there's no rebalance to wait
 * for, and it's done once, in the constructor, before any spec publishes. It starts at the end of each partition as
 * it stands then (resolved eagerly, so "the end" can't drift later) and keeps every event published after that. In a
 * fresh component environment the end is offset 0, so nothing is skipped; in SIT, earlier runs' events are skipped
 * on purpose, and aliasing means no spec could be waiting for them.
 * <p>
 * A background thread polls and appends to an in-memory list that {@link #forOrder} filters. If the thread dies,
 * {@link #forOrder} throws with the cause rather than reporting silence.
 */
public final class KafkaInventoryEvents implements InventoryEvents, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(KafkaInventoryEvents.class);
    private static final Duration ASSIGNMENT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration POLL = Duration.ofMillis(100);

    private final String topic;
    private final KafkaConsumer<String, String> consumer;
    private final List<Event> events = new CopyOnWriteArrayList<>();
    private final Thread poller;
    private volatile boolean running = true;
    private volatile Throwable failure;

    public KafkaInventoryEvents(String bootstrapServers, String topic) {
        this.topic = topic;
        this.consumer = new KafkaConsumer<>(
                Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false),
                new StringDeserializer(), new StringDeserializer());
        try {
            var partitions = consumer.partitionsFor(topic, ASSIGNMENT_TIMEOUT).stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition()))
                    .toList();
            if (partitions.isEmpty()) {
                throw new IllegalStateException("Topic " + topic + " has no partitions");
            }
            consumer.assign(partitions);
            consumer.seekToEnd(partitions);
            partitions.forEach(p -> log.info("Observing {} from offset {}", p, consumer.position(p, ASSIGNMENT_TIMEOUT)));
        } catch (RuntimeException e) {
            consumer.close();
            throw new IllegalStateException("Could not start observing " + topic, e);
        }
        this.poller = Thread.ofPlatform().daemon().name(topic + "-observer").unstarted(this::poll);
        poller.start();
    }

    @Override
    public List<Event> forOrder(String orderId) {
        if (failure != null) {
            throw new IllegalStateException("The " + topic + " observer has stopped", failure);
        }
        return events.stream().filter(e -> Objects.equals(orderId, e.orderId())).toList();
    }

    private void poll() {
        try {
            while (running) {
                for (var record : consumer.poll(POLL)) {
                    events.add(Wire.inventoryEvent(record.key(), type(record), record.value()));
                }
            }
        } catch (WakeupException e) {
            if (running) {
                failure = e;
            }
        } catch (RuntimeException | Error e) {
            log.error("The {} observer stopped", topic, e);
            failure = e;
        } finally {
            consumer.close();
        }
    }

    private static String type(ConsumerRecord<String, String> record) {
        var header = record.headers().lastHeader(Wire.TYPE_HEADER);
        return header == null ? null : new String(header.value(), StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        running = false;
        consumer.wakeup();
        try {
            poller.join(Duration.ofSeconds(10));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
