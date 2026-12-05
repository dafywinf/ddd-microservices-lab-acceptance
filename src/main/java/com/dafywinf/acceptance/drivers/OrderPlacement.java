package com.dafywinf.acceptance.drivers;

import java.util.List;

/**
 * Places an order. What that means depends on the tier: at inventory-service's component tier, order-service isn't
 * running, so the Kafka driver publishes {@code OrderPlaced} straight to {@code orders.v1}; at the subsystem tier
 * (T17) a REST driver creates the order, adds its lines and places it through order-service.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface OrderPlacement {

    /** Places order {@code orderId} with {@code lines}, returning once the placement is accepted (sent, or 2xx). */
    void place(String orderId, List<Line> lines);

    record Line(String sku, int quantity) {}
}
