package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderApi;
import com.dafywinf.acceptance.drivers.OrderPlacement;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * An in-memory order-service and fake-inventory script for testing the order sentences on their own. It records
 * what the DSL sends and answers what the test sets up; it doesn't model order-service's rules.
 */
class FakeOrderService implements OrderApi, InventoryScript {

    final Map<String, OrderView> orders = new ConcurrentHashMap<>();
    final Map<String, String> scripted = new ConcurrentHashMap<>();
    final Map<String, List<String>> problems = new ConcurrentHashMap<>();
    final Map<String, List<OrderPlacement.Line>> received = new ConcurrentHashMap<>();
    final List<String> calls = new CopyOnWriteArrayList<>();
    /** The answer to the next addLine or place; null to accept. */
    volatile Refused refuseNext;
    private final AtomicInteger created = new AtomicInteger();

    @Override
    public String create() {
        var id = "srv-" + created.incrementAndGet();
        orders.put(id, new OrderView(id, "DRAFT", List.of(), null, null));
        calls.add("create " + id);
        return id;
    }

    @Override
    public Result addLine(String orderId, String sku, int quantity) {
        calls.add("addLine " + orderId + " " + sku + " x" + quantity);
        if (refuseNext != null) {
            var refused = refuseNext;
            refuseNext = null;
            return refused;
        }
        var order = orders.get(orderId);
        var lines = new ArrayList<>(order.lines());
        lines.add(new OrderPlacement.Line(sku, quantity));
        orders.put(orderId, new OrderView(orderId, order.status(), lines, null, null));
        return new Accepted(204);
    }

    @Override
    public Result place(String orderId) {
        calls.add("place " + orderId);
        if (refuseNext != null) {
            var refused = refuseNext;
            refuseNext = null;
            return refused;
        }
        var order = orders.get(orderId);
        orders.put(orderId, new OrderView(orderId, "PLACED", order.lines(), null, null));
        return new Accepted(204);
    }

    @Override
    public Lookup get(String orderId) {
        var order = orders.get(orderId);
        return order != null ? new Found(order)
                : new Refused(404, "ORDER_NOT_FOUND", "{\"code\":\"ORDER_NOT_FOUND\"}");
    }

    @Override
    public void willReserve(String sku) {
        scripted.put(sku, "RESERVE");
    }

    @Override
    public void willReject(String sku) {
        scripted.put(sku, "REJECT");
    }

    @Override
    public Optional<List<OrderPlacement.Line>> received(String orderId) {
        return Optional.ofNullable(received.get(orderId));
    }

    @Override
    public List<String> problems(String orderId) {
        return problems.getOrDefault(orderId, List.of());
    }
}
