package com.dafywinf.acceptance.drivers;

import java.util.List;
import java.util.Optional;

/**
 * Scripts the fake inventory that answers {@code OrderPlaced} at order-service's component tier, where
 * inventory-service isn't running. The fake replies on {@code inventory.v1} as inventory-service would:
 * <ul>
 *   <li>an {@code OrderPlaced} with no lines, a quantity under 1, or a SKU nobody scripted: no reply, and a problem
 *       is recorded, so the spec fails saying what's wrong instead of a broken order being confirmed;</li>
 *   <li>otherwise, any line whose SKU will be rejected: {@code StockReservationFailed} for that SKU, with reason code
 *       {@code INSUFFICIENT_STOCK};</li>
 *   <li>otherwise: {@code StockReserved}.</li>
 * </ul>
 * The fake also keeps the lines each order arrived with, so the DSL can check order-service published the order the
 * spec placed.
 * Names here are the system's names: the DSL aliases them before calling.
 */
public interface InventoryScript {

    void willReserve(String sku);

    void willReject(String sku);

    /** Problems the fake hit answering this order, for example an unscripted SKU; empty when there were none. */
    List<String> problems(String orderId);

    /** The lines of the latest {@code OrderPlaced} the fake received for this order; empty if none arrived yet. */
    Optional<List<OrderPlacement.Line>> received(String orderId);
}
