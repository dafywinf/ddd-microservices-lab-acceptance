package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryApi;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Step;

import java.time.Duration;
import java.util.Optional;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The inventory side of the DSL: seed stock, then confirm what inventory-service did with it.
 * <p>
 * Every {@code confirm…} is a bounded poll ({@link #DEFAULT_TIMEOUT}), never a sleep: it passes as soon as the
 * outcome is seen and fails when the time is up, showing what was seen instead. Reservation confirmations look
 * only at the replies to the order's latest {@code orders.place}: those whose {@code causationId} is that
 * {@code OrderPlaced}'s {@code eventId}. They fail at once if the opposite outcome arrives. Every SKU and order ID
 * goes through {@link Aliases}. Depends on driver interfaces only (enforced by a test).
 */
public final class Stock {

    /** How long a {@code confirm…} waits. Don't raise it to make a spec pass; find out why it's slow. */
    public static final Duration DEFAULT_TIMEOUT = Duration.ofSeconds(5);
    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private final Aliases aliases;
    private final InventoryApi inventory;
    private final InventoryEvents events;
    private final InventoryScript script;
    private final OrderPlacedEvents placedEvents;
    private final OrderIds ids;
    private final Duration timeout;

    public Stock(Aliases aliases, OrderIds ids, InventoryApi inventory, InventoryEvents events, InventoryScript script,
                 OrderPlacedEvents placedEvents) {
        this(aliases, ids, inventory, events, script, placedEvents, DEFAULT_TIMEOUT);
    }

    /** For the DSL's own tests, which prove a {@code confirm…} fails without waiting the full default. */
    Stock(Aliases aliases, OrderIds ids, InventoryApi inventory, InventoryEvents events, InventoryScript script,
          OrderPlacedEvents placedEvents, Duration timeout) {
        this.aliases = aliases;
        this.ids = ids;
        this.inventory = inventory;
        this.events = events;
        this.script = script;
        this.placedEvents = placedEvents;
        this.timeout = timeout;
    }

    /**
     * {@code stock.willReserve("sku: SKU-A", "sku: SKU-B")}: at order-service's component tier, the fake inventory
     * reserves these SKUs for any order. Scripts the fake; nothing is sent until an order is placed.
     */
    @Step("stock.willReserve {args}")
    public void willReserve(String... args) {
        var skus = Args.parse("stock.willReserve", Set.of("sku"), args).all("sku");
        if (skus.isEmpty()) {
            throw new IllegalArgumentException("stock.willReserve: give at least one \"sku: …\"");
        }
        skus.forEach(sku -> script.willReserve(aliases.of(sku)));
    }

    /**
     * {@code stock.willReject("sku: SKU-B")}: at order-service's component tier, the fake inventory fails any order
     * with a line for these SKUs, as inventory-service does for insufficient stock.
     */
    @Step("stock.willReject {args}")
    public void willReject(String... args) {
        var skus = Args.parse("stock.willReject", Set.of("sku"), args).all("sku");
        if (skus.isEmpty()) {
            throw new IllegalArgumentException("stock.willReject: give at least one \"sku: …\"");
        }
        skus.forEach(sku -> script.willReject(aliases.of(sku)));
    }

    /** {@code stock.seed("sku: SKU-A", "available: 10")}: sets the SKU's available stock (and reserved to 0). */
    @Step("stock.seed {args}")
    public void seed(String... args) {
        var parsed = Args.parse("stock.seed", Set.of("sku", "available"), args);
        inventory.seed(aliases.of(parsed.required("sku")), parsed.requiredInt("available"));
    }

    /**
     * {@code stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2")}: waits until the SKU shows those levels.
     * Give {@code available}, {@code reserved} or both.
     */
    @Step("stock.confirmLevel {args}")
    public void confirmLevel(String... args) {
        var parsed = Args.parse("stock.confirmLevel", Set.of("sku", "available", "reserved"), args);
        var sku = aliases.of(parsed.required("sku"));
        var available = parsed.optionalInt("available");
        var reserved = parsed.optionalInt("reserved");
        if (available.isEmpty() && reserved.isEmpty()) {
            throw parsed.error("give \"available: …\", \"reserved: …\" or both");
        }
        await("stock.confirmLevel " + sku).atMost(timeout).pollInterval(POLL_INTERVAL).untilAsserted(() -> {
            var level = inventory.level(sku);
            assertThat(level).as("stock level of %s", sku).isPresent();
            available.ifPresent(a -> assertThat(level.get().available()).as("available for %s", sku).isEqualTo(a));
            reserved.ifPresent(r -> assertThat(level.get().reserved()).as("reserved for %s", sku).isEqualTo(r));
        });
    }

    /**
     * {@code stock.confirmLookup("sku: SKU-A", "available: 10", "reserved: 0")}: waits until looking the SKU up by
     * itself ({@code GET /inventory/{sku}}) answers with those levels. Give {@code available}, {@code reserved} or both.
     */
    @Step("stock.confirmLookup {args}")
    public void confirmLookup(String... args) {
        var parsed = Args.parse("stock.confirmLookup", Set.of("sku", "available", "reserved"), args);
        var sku = aliases.of(parsed.required("sku"));
        var available = parsed.optionalInt("available");
        var reserved = parsed.optionalInt("reserved");
        if (available.isEmpty() && reserved.isEmpty()) {
            throw parsed.error("give \"available: …\", \"reserved: …\" or both");
        }
        await("stock.confirmLookup " + sku).atMost(timeout).pollInterval(POLL_INTERVAL).untilAsserted(() -> {
            var lookup = inventory.lookUp(sku);
            assertThat(lookup).as("looking up %s", sku).isInstanceOf(InventoryApi.Found.class);
            var level = ((InventoryApi.Found) lookup).level();
            assertThat(level.sku()).as("SKU looked up").isEqualTo(sku);
            available.ifPresent(v -> assertThat(level.available()).as("available for %s", sku).isEqualTo(v));
            reserved.ifPresent(v -> assertThat(level.reserved()).as("reserved for %s", sku).isEqualTo(v));
        });
    }

    /**
     * {@code stock.confirmLookupRefused("sku: SKU-Z", "status: 404", "code: SKU_NOT_FOUND")}: looking the SKU up
     * is refused with that status and problem-details {@code code}. Asserts the code, never the {@code detail} text.
     */
    @Step("stock.confirmLookupRefused {args}")
    public void confirmLookupRefused(String... args) {
        var parsed = Args.parse("stock.confirmLookupRefused", Set.of("sku", "status", "code"), args);
        var sku = aliases.of(parsed.required("sku"));
        var status = parsed.requiredInt("status");
        var code = parsed.required("code");
        await("stock.confirmLookupRefused " + sku).atMost(timeout).pollInterval(POLL_INTERVAL).untilAsserted(() -> {
            var lookup = inventory.lookUp(sku);
            assertThat(lookup).as("looking up %s", sku).isInstanceOf(InventoryApi.Refused.class);
            var refused = (InventoryApi.Refused) lookup;
            assertThat(refused.status()).as("status looking up %s (body: %s)", sku, refused.body()).isEqualTo(status);
            assertThat(refused.code()).as("problem-details code looking up %s (body: %s)", sku, refused.body())
                    .isEqualTo(code);
        });
    }

    /**
     * {@code stock.confirmReserved("order: o1")}: waits until inventory-service answers the order's latest placement
     * with {@code StockReserved}.
     */
    @Step("stock.confirmReserved {args}")
    public void confirmReserved(String... args) {
        var orderId = ids.of(Args.parse("stock.confirmReserved", Set.of("order"), args).required("order"));
        awaitOutcome(orderId, InventoryEvents.StockReserved.class, InventoryEvents.StockReservationFailed.class);
    }

    /**
     * {@code stock.confirmReservationFailed("order: o1")}: waits until inventory-service answers the order's latest
     * placement with {@code StockReservationFailed}.
     */
    @Step("stock.confirmReservationFailed {args}")
    public void confirmReservationFailed(String... args) {
        var orderId = ids.of(Args.parse("stock.confirmReservationFailed", Set.of("order"), args).required("order"));
        awaitOutcome(orderId, InventoryEvents.StockReservationFailed.class, InventoryEvents.StockReserved.class);
    }

    /**
     * {@code stock.confirmReplyNamesPlacement("order: o1")}: inventory-service's reply to the order's latest placement
     * names that placement: its {@code causationId} is the {@code OrderPlaced}'s {@code eventId}. inventory-service's
     * component tier only, where the harness knows the event ID (dafywinf/ddd-microservices-lab#46).
     */
    @Step("stock.confirmReplyNamesPlacement {args}")
    public void confirmReplyNamesPlacement(String... args) {
        var orderId = ids.of(Args.parse("stock.confirmReplyNamesPlacement", Set.of("order"), args).required("order"));
        var eventId = awaitPlacement(orderId);
        await("a reply naming OrderPlaced " + eventId + " for " + orderId)
                .atMost(timeout)
                .pollInterval(POLL_INTERVAL)
                .untilAsserted(() -> assertThat(events.forOrder(orderId))
                        .as("inventory.v1 events for %s", orderId)
                        .anySatisfy(e -> assertThat(e.causationId()).as("causationId").isEqualTo(eventId)));
    }

    private void awaitOutcome(String orderId,
                              Class<? extends InventoryEvents.Event> expected,
                              Class<? extends InventoryEvents.Event> opposite) {
        var eventId = awaitPlacement(orderId);
        await(expected.getSimpleName() + " answering OrderPlaced " + eventId + " for " + orderId)
                .atMost(timeout)
                .pollInterval(POLL_INTERVAL)
                .failFast("inventory-service answered OrderPlaced " + eventId + " for " + orderId + " with "
                                + opposite.getSimpleName() + ", expected " + expected.getSimpleName(),
                        () -> events.forOrder(orderId).stream()
                                .anyMatch(e -> opposite.isInstance(e) && eventId.equals(e.causationId())))
                .untilAsserted(() -> assertThat(events.forOrder(orderId))
                        .as("inventory.v1 events for %s (expected one answering OrderPlaced %s)", orderId, eventId)
                        .anyMatch(e -> expected.isInstance(e) && eventId.equals(e.causationId())));
    }

    /**
     * The {@code eventId} of the order's latest placement, once it's published: at once where the harness publishes,
     * shortly after {@code orders.place} where order-service does (subsystem tier). Bounded by the same timeout as
     * the confirm that follows, so a confirm waits at most twice the timeout in all.
     */
    private String awaitPlacement(String orderId) {
        return await("the OrderPlaced for " + orderId)
                .atMost(timeout)
                .pollInterval(POLL_INTERVAL)
                .until(() -> placedEvents.latestEventId(orderId), Optional::isPresent)
                .orElseThrow();
    }
}
