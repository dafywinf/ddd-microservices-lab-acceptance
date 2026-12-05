package com.dafywinf.acceptance.drivers.http;

import com.dafywinf.acceptance.drivers.OrderApi;
import com.dafywinf.acceptance.drivers.OrderPlacement;

import java.util.List;

/**
 * {@link OrderPlacement} through order-service: create a draft, add each line, place it. order-service chooses the
 * ID, so the suggested one is ignored. Any step that isn't accepted throws with the status and body: a spec that
 * expects a refusal uses the DSL's {@code orders.try…} sentences instead.
 */
public final class RestOrderPlacement implements OrderPlacement {

    private final OrderApi orders;

    public RestOrderPlacement(OrderApi orders) {
        this.orders = orders;
    }

    @Override
    public String place(String suggestedId, List<Line> lines) {
        var id = orders.create();
        for (var line : lines) {
            accepted(orders.addLine(id, line.sku(), line.quantity()), "add line " + line + " to " + id);
        }
        accepted(orders.place(id), "place " + id);
        return id;
    }

    private static void accepted(OrderApi.Result result, String step) {
        if (result instanceof OrderApi.Refused refused) {
            throw new IllegalStateException("order-service: " + step + " returned " + refused.status()
                    + (refused.code() == null ? "" : " " + refused.code()) + ": " + refused.body());
        }
    }
}
