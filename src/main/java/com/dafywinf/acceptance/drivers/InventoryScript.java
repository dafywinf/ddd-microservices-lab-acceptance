package com.dafywinf.acceptance.drivers;

import java.util.List;

/**
 * Scripts the fake inventory that answers {@code OrderPlaced} at order-service's component tier, where
 * inventory-service isn't running. The fake replies on {@code inventory.v1} as inventory-service would:
 * <ul>
 *   <li>any line whose SKU will be rejected: {@code StockReservationFailed} for that SKU, with reason code
 *       {@code INSUFFICIENT_STOCK};</li>
 *   <li>otherwise, if every line's SKU will be reserved: {@code StockReserved};</li>
 *   <li>otherwise (a SKU nobody scripted): no reply, and a problem is recorded, so the spec fails saying what to
 *       script instead of timing out silently.</li>
 * </ul>
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface InventoryScript {

    void willReserve(String sku);

    void willReject(String sku);

    /** Problems the fake hit answering this order, for example an unscripted SKU; empty when there were none. */
    List<String> problems(String orderId);
}
