package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.OrderRedelivery;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Step;

import java.time.Duration;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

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
    private final OrderRedelivery redelivery;
    private final InventoryEvents events;
    private final Placements placements;
    private final Duration timeout;

    public Orders(Aliases aliases, OrderPlacement placement, OrderRedelivery redelivery, InventoryEvents events,
                  Placements placements) {
        this(aliases, placement, redelivery, events, placements, Stock.DEFAULT_TIMEOUT);
    }

    /** For the DSL's own tests, which prove {@code redeliver} fails without waiting the full default. */
    Orders(Aliases aliases, OrderPlacement placement, OrderRedelivery redelivery, InventoryEvents events,
           Placements placements, Duration timeout) {
        this.aliases = aliases;
        this.placement = placement;
        this.redelivery = redelivery;
        this.events = events;
        this.placements = placements;
        this.timeout = timeout;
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

    /**
     * {@code orders.redeliver("order: o1")}: the order's latest {@code OrderPlaced} arrives again, unchanged, as Kafka
     * may redeliver it. Returns once inventory-service has consumed the duplicate, so a {@code stock.confirmLevel}
     * after it checks the state the duplicate left, not the state before it arrived. Component tier only.
     * <p>
     * How it knows: the driver follows the duplicate with an empty {@code OrderPlaced} for the same order, which Kafka
     * delivers after it, and this waits for a reply. Replies so far don't count for later {@code confirm…}s. The
     * original placement must already be answered (confirm it first), so its reply can't be mistaken for the marker's.
     * Both rules are workarounds for replies not naming the event they answer; dafywinf/ddd-microservices-lab#46
     * (a {@code causationId} on replies) removes them.
     */
    @Step("orders.redeliver {args}")
    public void redeliver(String... args) {
        var orderId = aliases.of(Args.parse("orders.redeliver", Set.of("order"), args).required("order"));
        var before = events.forOrder(orderId).size();
        if (before <= placements.eventsBefore(orderId)) {
            // Otherwise the original's late reply could be taken for the marker's, and the duplicate still be unread
            throw new IllegalStateException("orders.redeliver: confirm the placement of " + orderId
                    + " (stock.confirmReserved or stock.confirmReservationFailed) before redelivering it");
        }
        redelivery.redeliver(orderId);
        await("inventory-service consumed the redelivered OrderPlaced for " + orderId)
                .atMost(timeout)
                .pollInterval(Duration.ofMillis(100))
                .untilAsserted(() -> assertThat(events.forOrder(orderId))
                        .as("inventory.v1 events for %s after redelivery", orderId)
                        .hasSizeGreaterThan(before));
        placements.placed(orderId, events.forOrder(orderId).size());
    }
}
