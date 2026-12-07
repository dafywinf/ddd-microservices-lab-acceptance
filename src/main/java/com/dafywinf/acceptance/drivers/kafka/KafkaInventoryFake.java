package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.common.errors.WakeupException;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;

/**
 * The fake inventory for order-service's component tier: reads {@code OrderPlaced} from {@code orders.v1} and replies
 * on {@code inventory.v1} as the spec scripted it (see {@link InventoryScript}), in inventory-service's wire format.
 * <p>
 * One consumer and one producer for the run, started before any spec places an order. Like the inventory observer,
 * the consumer assigns itself every partition (no group, no rebalance) from the end as it stands at start-up. Scripts
 * are keyed by aliased SKU, so specs sharing the run can't affect each other. If the polling thread dies,
 * {@link #problems} throws with the cause.
 */
public final class KafkaInventoryFake implements InventoryScript, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(KafkaInventoryFake.class);
    private static final Duration ASSIGNMENT_TIMEOUT = Duration.ofSeconds(30);
    private static final Duration POLL = Duration.ofMillis(100);
    private static final String INSUFFICIENT_STOCK = "INSUFFICIENT_STOCK";

    private enum Outcome { RESERVE, REJECT }

    private final String inventoryTopic;
    private final KafkaConsumer<String, String> consumer;
    private final KafkaProducer<String, String> producer;
    private final Map<String, Outcome> script = new ConcurrentHashMap<>();
    private final Map<String, List<String>> problems = new ConcurrentHashMap<>();
    private final Map<String, List<OrderPlacement.Line>> received = new ConcurrentHashMap<>();
    private final Thread poller;
    private volatile boolean running = true;
    private volatile Throwable failure;

    public KafkaInventoryFake(String bootstrapServers, String ordersTopic, String inventoryTopic) {
        this.inventoryTopic = inventoryTopic;
        this.producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers, ProducerConfig.ACKS_CONFIG, "all"),
                new StringSerializer(), new StringSerializer());
        this.consumer = new KafkaConsumer<>(
                Map.of(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrapServers,
                        ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false),
                new StringDeserializer(), new StringDeserializer());
        try {
            var partitions = consumer.partitionsFor(ordersTopic, ASSIGNMENT_TIMEOUT).stream()
                    .map(p -> new TopicPartition(p.topic(), p.partition()))
                    .toList();
            if (partitions.isEmpty()) {
                throw new IllegalStateException("Topic " + ordersTopic + " has no partitions");
            }
            consumer.assign(partitions);
            consumer.seekToEnd(partitions);
            partitions.forEach(p -> log.info("Fake inventory reading {} from offset {}", p, consumer.position(p, ASSIGNMENT_TIMEOUT)));
        } catch (RuntimeException e) {
            consumer.close();
            producer.close();
            throw new IllegalStateException("Could not start the fake inventory on " + ordersTopic, e);
        }
        this.poller = Thread.ofPlatform().daemon().name("fake-inventory").unstarted(this::poll);
        poller.start();
    }

    @Override
    public void willReserve(String sku) {
        script.put(sku, Outcome.RESERVE);
    }

    @Override
    public void willReject(String sku) {
        script.put(sku, Outcome.REJECT);
    }

    @Override
    public Optional<List<OrderPlacement.Line>> received(String orderId) {
        return Optional.ofNullable(received.get(orderId));
    }

    @Override
    public List<String> problems(String orderId) {
        if (failure != null) {
            throw new IllegalStateException("The fake inventory has stopped", failure);
        }
        return List.copyOf(problems.getOrDefault(orderId, List.of()));
    }

    private void poll() {
        try {
            while (running) {
                for (var record : consumer.poll(POLL)) {
                    answer(record);
                }
            }
        } catch (WakeupException e) {
            if (running) {
                failure = e;
            }
        } catch (RuntimeException | Error e) {
            log.error("The fake inventory stopped", e);
            failure = e;
        } finally {
            consumer.close();
        }
    }

    private void answer(ConsumerRecord<String, String> record) {
        Wire.OrderPlaced event;
        try {
            event = Wire.readOrderPlaced(record.value());
        } catch (JacksonException e) {
            problem(record.key(), "unreadable OrderPlaced: " + record.value());
            return;
        }
        var orderId = event.orderId();
        if (orderId == null || orderId.isBlank()) {
            problem(record.key(), "OrderPlaced without an orderId: " + record.value());
            return;
        }
        var items = event.items();
        if (items == null || items.isEmpty()) {
            // order-service never places an empty order; lines that went missing on the way mustn't be confirmed
            problem(orderId, "OrderPlaced has no lines: " + record.value());
            return;
        }
        received.put(orderId, items.stream().map(i -> new OrderPlacement.Line(i.sku(), i.quantity())).toList());
        var bad = items.stream().filter(i -> i.sku() == null || i.quantity() < 1).toList();
        if (!bad.isEmpty()) {
            problem(orderId, "OrderPlaced has lines without a SKU or with a quantity under 1: " + bad);
            return;
        }
        var unscripted = items.stream().map(Wire.OrderPlaced.LineItem::sku).filter(s -> !script.containsKey(s)).toList();
        if (!unscripted.isEmpty()) {
            problem(orderId, "OrderPlaced has SKUs nobody scripted: " + unscripted
                    + "; script them with stock.willReserve or stock.willReject");
            return;
        }
        var rejected = items.stream().filter(i -> script.get(i.sku()) == Outcome.REJECT).findFirst();
        if (rejected.isPresent()) {
            reply(orderId, Wire.STOCK_RESERVATION_FAILED,
                    Wire.stockReservationFailed(orderId, INSUFFICIENT_STOCK, rejected.get().sku(), event.eventId()));
            return;
        }
        reply(orderId, Wire.STOCK_RESERVED, Wire.stockReserved(orderId, event.eventId()));
    }

    private void reply(String orderId, String type, String payload) {
        var record = new ProducerRecord<>(inventoryTopic, orderId, payload);
        record.headers().add(Wire.TYPE_HEADER, type.getBytes(StandardCharsets.UTF_8));
        try {
            producer.send(record).get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            problem(orderId, "could not publish " + type + ": " + e);
        }
    }

    private void problem(String orderId, String problem) {
        log.warn("Fake inventory, order {}: {}", orderId, problem);
        problems.computeIfAbsent(String.valueOf(orderId), k -> new CopyOnWriteArrayList<>()).add(problem);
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
        producer.close();
    }
}
