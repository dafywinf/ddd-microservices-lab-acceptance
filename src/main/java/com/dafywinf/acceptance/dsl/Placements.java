package com.dafywinf.acceptance.dsl;

import java.util.HashMap;
import java.util.Map;

/**
 * Where each order's latest {@code orders.place} happened in that order's {@code inventory.v1} history, shared by one
 * test's {@link Orders} and {@link Stock}. A {@code confirm…} looks only at events after it, so placing an order a
 * second time can't be confirmed by the reply to the first. One per test, like the DSL objects it links.
 * <p>
 * A workaround: replies name the order but not the {@code OrderPlaced} they answer. Once they carry a
 * {@code causationId} (dafywinf/ddd-microservices-lab#46), {@code confirm…} matches its own placement's reply and this
 * class goes.
 */
public final class Placements {

    private final Map<String, Integer> eventsBeforeLatestPlacement = new HashMap<>();

    synchronized void placed(String orderId, int eventsSoFar) {
        eventsBeforeLatestPlacement.put(orderId, eventsSoFar);
    }

    /** How many of the order's events predate its latest placement; 0 if this test never placed it. */
    synchronized int eventsBefore(String orderId) {
        return eventsBeforeLatestPlacement.getOrDefault(orderId, 0);
    }
}
