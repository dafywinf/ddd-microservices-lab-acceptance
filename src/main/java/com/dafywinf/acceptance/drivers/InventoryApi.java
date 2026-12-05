package com.dafywinf.acceptance.drivers;

import java.util.Optional;

/**
 * inventory-service's REST API: {@code POST /inventory/seed} and {@code GET /inventory}. The same at both tiers; only
 * the base URL differs.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling. A non-2xx response is an error, never an
 * empty result.
 */
public interface InventoryApi {

    /** Sets the available stock for {@code sku}, overwriting what was there (reserved goes back to 0). */
    void seed(String sku, int available);

    /** The stock held for {@code sku} right now, or empty if inventory-service doesn't know the SKU. */
    Optional<StockLevel> level(String sku);

    record StockLevel(String sku, int available, int reserved) {}
}
