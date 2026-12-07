package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import tools.jackson.core.JacksonException;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@link OrderPlacedEvents} where order-service publishes: the subsystem tier. Observes {@code orders.v1} for the
 * whole run (see {@link TopicObserver}) and keeps each order's latest {@code OrderPlaced}, so a {@code stock.confirm…}
 * can match inventory-service's reply to it by {@code causationId}, and {@code orders.confirmStatus} can check the
 * lines order-service published.
 * <p>
 * {@link #redeliver} throws: the harness can't make order-service publish an event again.
 */
public final class KafkaOrderPlacedEvents implements OrderPlacedEvents, AutoCloseable {

    private static final Logger log = LoggerFactory.getLogger(KafkaOrderPlacedEvents.class);

    private final Map<String, Wire.OrderPlaced> latest = new ConcurrentHashMap<>();
    private final TopicObserver observer;

    public KafkaOrderPlacedEvents(String bootstrapServers, String topic) {
        this.observer = new TopicObserver(bootstrapServers, topic, record -> {
            if (!Wire.ORDER_PLACED.equals(TopicObserver.type(record))) {
                return;
            }
            try {
                var event = Wire.readOrderPlaced(record.value());
                if (event.orderId() != null) {
                    latest.put(event.orderId(), event);
                }
            } catch (JacksonException e) {
                // A spec waiting on this order times out showing no OrderPlaced; the log says why
                log.warn("Unreadable OrderPlaced on {}: {}", topic, record.value());
            }
        });
    }

    @Override
    public Optional<String> latestEventId(String orderId) {
        return latestOf(orderId).map(Wire.OrderPlaced::eventId);
    }

    /** The lines of the order's latest {@code OrderPlaced}; empty until one is seen. */
    public Optional<List<OrderPlacement.Line>> lines(String orderId) {
        return latestOf(orderId).map(e -> e.items() == null ? List.<OrderPlacement.Line>of()
                : e.items().stream().map(i -> new OrderPlacement.Line(i.sku(), i.quantity())).toList());
    }

    @Override
    public String redeliver(String orderId) {
        throw new IllegalStateException("orders.redeliver doesn't apply at the subsystem tier: order-service publishes "
                + "OrderPlaced here, and the harness can't make it publish one again");
    }

    private Optional<Wire.OrderPlaced> latestOf(String orderId) {
        observer.checkRunning();
        return Optional.ofNullable(latest.get(orderId));
    }

    @Override
    public void close() {
        observer.close();
    }
}
