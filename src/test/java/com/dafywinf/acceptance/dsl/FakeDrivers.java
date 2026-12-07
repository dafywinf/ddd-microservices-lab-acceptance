package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryApi;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;

import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * In-memory drivers for testing the DSL on its own: what it sends, and how its {@code confirm…} polls behave. They
 * record calls and return what the test scripts; they don't model inventory-service's rules.
 */
class FakeDrivers implements InventoryApi, OrderPlacement, OrderPlacedEvents, InventoryEvents {

    final Map<String, StockLevel> levels = new ConcurrentHashMap<>();
    final List<String> placedOrders = new CopyOnWriteArrayList<>();
    final Map<String, List<Line>> placedLines = new ConcurrentHashMap<>();
    final List<Event> events = new CopyOnWriteArrayList<>();
    final List<String> redelivered = new CopyOnWriteArrayList<>();
    /** Whether inventory-service "replies" to a redelivery's marker. */
    volatile boolean answersRedelivery;

    @Override
    public void seed(String sku, int available) {
        levels.put(sku, new StockLevel(sku, available, 0));
    }

    @Override
    public Optional<StockLevel> level(String sku) {
        return Optional.ofNullable(levels.get(sku));
    }

    @Override
    public Lookup lookUp(String sku) {
        var level = levels.get(sku);
        return level != null ? new Found(level)
                : new Refused(404, "SKU_NOT_FOUND", "{\"code\":\"SKU_NOT_FOUND\"}");
    }

    @Override
    public String place(String orderId, List<Line> lines) {
        placedOrders.add(orderId);
        placedLines.put(orderId, lines);
        return orderId;
    }

    @Override
    public Optional<String> latestEventId(String orderId) {
        if (!placedOrders.contains(orderId)) {
            return Optional.empty();
        }
        return Optional.of("event-" + orderId + "-" + placedOrders.lastIndexOf(orderId));
    }

    @Override
    public String redeliver(String orderId) {
        if (latestEventId(orderId).isEmpty()) {
            throw new IllegalStateException("never placed " + orderId);
        }
        redelivered.add(orderId);
        var marker = "marker-" + orderId + "-" + redelivered.size();
        if (answersRedelivery) {
            events.add(new StockReserved(orderId, marker));
        }
        return marker;
    }

    @Override
    public List<Event> forOrder(String orderId) {
        return events.stream().filter(e -> Objects.equals(orderId, e.orderId())).toList();
    }
}
