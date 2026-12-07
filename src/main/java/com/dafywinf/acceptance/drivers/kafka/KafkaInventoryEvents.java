package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryEvents;

import java.util.List;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * {@link InventoryEvents} from one observer on {@code inventory.v1} for the whole run (see {@link TopicObserver} for
 * where it starts reading and how a dead consumer is reported). Every event is kept in arrival order, including ones
 * it can't read, as {@link InventoryEvents.Unrecognised}.
 */
public final class KafkaInventoryEvents implements InventoryEvents, AutoCloseable {

    private final List<Event> events = new CopyOnWriteArrayList<>();
    private final TopicObserver observer;

    public KafkaInventoryEvents(String bootstrapServers, String topic) {
        this.observer = new TopicObserver(bootstrapServers, topic,
                record -> events.add(Wire.inventoryEvent(record.key(), TopicObserver.type(record), record.value())));
    }

    @Override
    public List<Event> forOrder(String orderId) {
        observer.checkRunning();
        return events.stream().filter(e -> Objects.equals(orderId, e.orderId())).toList();
    }

    @Override
    public void close() {
        observer.close();
    }
}
