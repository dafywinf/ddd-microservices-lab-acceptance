package com.dafywinf.acceptance.drivers;

import java.util.List;

/**
 * What inventory-service has said on {@code inventory.v1}. The driver observes the topic for the whole run, from the
 * moment the environment starts, so every event published after that is here, in arrival order.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface InventoryEvents {

    /**
     * Every event seen so far for {@code orderId}, oldest first. Empty means nothing has arrived <em>yet</em>; callers
     * poll. Throws if the observer has stopped, so a dead consumer is never mistaken for silence.
     */
    List<Event> forOrder(String orderId);

    sealed interface Event {
        String orderId();
    }

    record StockReserved(String orderId) implements Event {}

    /** {@code reason} is inventory-service's free text, kept for failure messages only: specs never assert on it. */
    record StockReservationFailed(String orderId, String reason) implements Event {}

    /**
     * A record keyed by this order that the driver couldn't read: an unknown {@code type} header or a payload that
     * doesn't parse. Kept, not dropped, so a {@code confirm…} that times out can show what did arrive.
     */
    record Unrecognised(String orderId, String type, String payload) implements Event {}
}
