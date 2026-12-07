package com.dafywinf.acceptance.drivers;

/**
 * Control over the {@code OrderPlaced} events the harness itself published: inventory-service's component tier only,
 * where the harness stands in for order-service. At other tiers order-service publishes, and a spec can't make it
 * repeat itself or tell it which event ID to use.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface OrderPlacedEvents {

    /**
     * Publishes the order's latest {@code OrderPlaced} again, unchanged (same {@code eventId}), and then a marker: an
     * {@code OrderPlaced} with no lines for the same order and a new {@code eventId}, which it returns. Both are keyed
     * by the order, so inventory-service consumes them in that order: a reply whose {@code causationId} is the marker's
     * means the duplicate has been handled. Throws if this run never placed the order.
     * <p>
     * Relies on inventory-service answering an {@code OrderPlaced} with no lines (1.7.0 replies {@code StockReserved},
     * changing nothing). If a later version stops answering one, {@code orders.redeliver} times out on a working
     * service: look here first, and pick a marker the service does answer.
     */
    String redeliver(String orderId);

    /** The {@code eventId} of the order's latest {@code OrderPlaced} (not a redelivery's marker). Throws if never placed. */
    String latestEventId(String orderId);
}
