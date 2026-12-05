package com.dafywinf.acceptance.drivers;

import java.util.List;

/**
 * Places a new order with its lines. What that means depends on the tier:
 * <ul>
 *   <li>inventory-service's component tier: order-service isn't running, so the Kafka driver publishes
 *       {@code OrderPlaced} straight to {@code orders.v1}, under the ID it's given;</li>
 *   <li>order-service's component tier and the subsystem tier: the REST driver creates the order, adds its lines and
 *       places it through order-service, which chooses the ID.</li>
 * </ul>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface OrderPlacement {

    /**
     * Places a new order with {@code lines} and returns its ID in the system: {@code suggestedId} where the driver
     * chooses IDs, otherwise the one the service assigned. Returns once the placement is accepted (sent, or 2xx);
     * anything else throws.
     */
    String place(String suggestedId, List<Line> lines);

    record Line(String sku, int quantity) {}
}
