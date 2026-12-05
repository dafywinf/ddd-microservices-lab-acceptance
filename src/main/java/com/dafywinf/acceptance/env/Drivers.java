package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.drivers.InventoryApi;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.OrderRedelivery;

import java.util.Optional;

/**
 * The drivers an environment gives the DSL. Each tier fills it differently: the component tier with Kafka for
 * {@link OrderPlacement}, the subsystem tier (T17) with order-service's REST API.
 */
public record Drivers(InventoryApi inventoryApi, OrderPlacement orderPlacement, OrderRedelivery orderRedelivery,
                      InventoryEvents inventoryEvents) {

    /**
     * For a test no environment runs: an untiered harness test, or a tier this run didn't select. Any use throws
     * and says why, rather than talking to nothing.
     */
    public static Drivers unavailable() {
        return new Drivers(
                new InventoryApi() {
                    @Override
                    public void seed(String sku, int available) {
                        throw noEnvironment();
                    }

                    @Override
                    public Optional<StockLevel> level(String sku) {
                        throw noEnvironment();
                    }

                    @Override
                    public Lookup lookUp(String sku) {
                        throw noEnvironment();
                    }
                },
                (orderId, lines) -> {
                    throw noEnvironment();
                },
                orderId -> {
                    throw noEnvironment();
                },
                orderId -> {
                    throw noEnvironment();
                });
    }

    private static IllegalStateException noEnvironment() {
        return new IllegalStateException("No environment is running for this test. Tag the spec "
                + "@Component(\"inventory-service\") and/or @Subsystem, and run that tier");
    }
}
