package com.dafywinf.acceptance.drivers;

/**
 * Delivers an order's {@code OrderPlaced} again, as Kafka's at-least-once delivery may. Component tier only: at the
 * subsystem tier order-service publishes, and a spec can't make it repeat itself.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface OrderRedelivery {

    /**
     * Publishes the order's latest {@code OrderPlaced} again, unchanged (same {@code eventId}), and then a marker: an
     * {@code OrderPlaced} with no lines for the same order. Both are keyed by the order, so inventory-service consumes
     * them in that order, and any reply that follows the duplicate means the duplicate has been handled.
     * Throws if this run never placed the order.
     * <p>
     * Relies on inventory-service answering an {@code OrderPlaced} with no lines (1.6.0 replies {@code StockReserved},
     * changing nothing). If a later version stops answering one, {@code orders.redeliver} times out on a working
     * service: look here first, and pick a marker the service does answer.
     */
    void redeliver(String orderId);
}
