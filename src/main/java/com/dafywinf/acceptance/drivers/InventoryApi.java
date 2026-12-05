package com.dafywinf.acceptance.drivers;

import java.util.Optional;

/**
 * inventory-service's REST API: {@code POST /inventory/seed}, {@code GET /inventory} and {@code GET /inventory/{sku}}.
 * The same at both tiers; only the base URL differs.
 * <p>
 * Names here are the system's names: the DSL aliases them before calling. For {@link #seed} and {@link #level} a
 * non-2xx response is an error, never an empty result; {@link #lookUp} returns the refusal, because specs assert on it.
 */
public interface InventoryApi {

    /** Sets the available stock for {@code sku}, overwriting what was there (reserved goes back to 0). */
    void seed(String sku, int available);

    /** The stock held for {@code sku} right now, or empty if inventory-service doesn't know the SKU. */
    Optional<StockLevel> level(String sku);

    /** {@code GET /inventory/{sku}}: the SKU's stock, or the service's refusal (status and problem-details code). */
    Lookup lookUp(String sku);

    record StockLevel(String sku, int available, int reserved) {}

    sealed interface Lookup {
    }

    /** 200, with the stock. */
    record Found(StockLevel level) implements Lookup {}

    /**
     * Any other status. {@code code} is the RFC 9457 problem-details {@code code} property, or null when the body
     * isn't a problem with a code; {@code body} is kept for failure messages only, never asserted on.
     */
    record Refused(int status, String code, String body) implements Lookup {}
}
