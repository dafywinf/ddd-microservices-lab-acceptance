package com.dafywinf.acceptance.drivers;

import java.util.Optional;

/**
 * The {@code OrderPlaced} events behind each order: who published them depends on the tier.
 * <ul>
 *   <li>inventory-service's component tier: the harness, standing in for order-service. It can also
 *       {@link #redeliver} one.</li>
 *   <li>subsystem tier: order-service, observed on {@code orders.v1}. {@link #redeliver} throws: a spec can't make
 *       order-service publish an event again.</li>
 * </ul>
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

    /**
     * The {@code eventId} of the order's latest {@code OrderPlaced} (not a redelivery's marker); empty until it's
     * published, which at the subsystem tier is after {@code orders.place} returns. Callers poll.
     */
    Optional<String> latestEventId(String orderId);
}
