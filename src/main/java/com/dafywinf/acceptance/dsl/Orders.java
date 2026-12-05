package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Step;

import java.util.Set;
import java.util.regex.Pattern;

/**
 * The orders side of the DSL. {@code orders.place} means "an order with these lines has been placed"; the driver
 * decides how: at inventory-service's component tier it publishes {@code OrderPlaced} to {@code orders.v1}, at the
 * subsystem tier (T17) it goes through order-service's REST API. The spec reads the same at both.
 * <p>
 * Every order ID and SKU goes through {@link Aliases}. Depends on driver interfaces only (enforced by a test).
 */
public final class Orders {

    private static final Pattern LINE = Pattern.compile("(\\S+)\\s+x(\\d+)");

    private final Aliases aliases;
    private final OrderPlacement placement;
    private final InventoryEvents events;
    private final Placements placements;

    public Orders(Aliases aliases, OrderPlacement placement, InventoryEvents events, Placements placements) {
        this.aliases = aliases;
        this.placement = placement;
        this.events = events;
        this.placements = placements;
    }

    /**
     * {@code orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1")}. Each call is a new placement (a new
     * event at the component tier), not a redelivery of an earlier one; {@code stock.confirm…} then looks only at
     * replies that arrive after it.
     */
    @Step("orders.place {args}")
    public void place(String... args) {
        var parsed = Args.parse("orders.place", Set.of("order", "line"), args);
        var orderId = aliases.of(parsed.required("order"));
        var lines = parsed.all("line").stream().map(line -> {
            var m = LINE.matcher(line);
            if (!m.matches()) {
                throw parsed.error("a line is \"<sku> x<quantity>\", for example \"SKU-A x2\", but got \"" + line + "\"");
            }
            return new OrderPlacement.Line(aliases.of(m.group(1)), Integer.parseInt(m.group(2)));
        }).toList();
        placements.placed(orderId, events.forOrder(orderId).size());
        placement.place(orderId, lines);
    }
}
