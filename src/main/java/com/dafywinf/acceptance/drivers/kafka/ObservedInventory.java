package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderPlacement;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * {@link InventoryScript} where the real inventory-service answers (the subsystem tier): nothing to script, and no
 * fake to report problems. What it "received" is what order-service published on {@code orders.v1}, so
 * {@code orders.confirmStatus} still checks the published lines match the placed ones.
 */
public final class ObservedInventory implements InventoryScript {

    private final Function<String, Optional<List<OrderPlacement.Line>>> published;

    /** {@code published}: an order's lines as order-service published them, for example {@link KafkaOrderPlacedEvents#lines}. */
    public ObservedInventory(Function<String, Optional<List<OrderPlacement.Line>>> published) {
        this.published = published;
    }

    @Override
    public void willReserve(String sku) {
        throw notHere("stock.willReserve");
    }

    @Override
    public void willReject(String sku) {
        throw notHere("stock.willReject");
    }

    @Override
    public List<String> problems(String orderId) {
        return List.of();
    }

    @Override
    public Optional<List<OrderPlacement.Line>> received(String orderId) {
        return published.apply(orderId);
    }

    private static IllegalStateException notHere(String sentence) {
        return new IllegalStateException(sentence + " scripts the fake inventory, which only runs at order-service's "
                + "component tier. Here the real inventory-service answers: give it stock with stock.seed");
    }
}
