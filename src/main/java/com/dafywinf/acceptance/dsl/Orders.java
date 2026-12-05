package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.InventoryScript;
import com.dafywinf.acceptance.drivers.OrderApi;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Step;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/**
 * The orders side of the DSL.
 * <ul>
 *   <li>{@code orders.place} means "an order with these lines has been placed"; the driver decides how: at
 *       inventory-service's component tier it publishes {@code OrderPlaced}, elsewhere it goes through order-service's
 *       REST API. The spec reads the same at every tier.</li>
 *   <li>{@code create}, {@code addLine} and the {@code try…} sentences drive order-service step by step (order-service
 *       component tier, subsystem tier). A plain step must succeed; a {@code try…} step records the answer, and
 *       {@code orders.confirmRefused} checks it was refused as expected.</li>
 * </ul>
 * Every order name and SKU goes through {@link OrderIds} and {@link Aliases}. Every {@code confirm…} is a bounded
 * poll. Depends on driver interfaces only (enforced by a test).
 */
public final class Orders {

    private static final Pattern LINE = Pattern.compile("(\\S+)\\s+x(\\d+)");
    private static final Duration POLL_INTERVAL = Duration.ofMillis(100);

    private final Aliases aliases;
    private final OrderIds ids;
    private final OrderPlacement placement;
    private final OrderApi api;
    private final OrderPlacedEvents placedEvents;
    private final InventoryEvents events;
    private final InventoryScript script;
    private final Placements placements;
    private final Duration timeout;
    /** The lines this test placed, per system order ID, to check the order order-service published. */
    private final Map<String, List<OrderPlacement.Line>> placedLines = new HashMap<>();
    private Object lastAttempt;
    private String lastAttemptDescription;

    public Orders(Aliases aliases, OrderIds ids, OrderPlacement placement, OrderApi api, OrderPlacedEvents placedEvents,
                  InventoryEvents events, InventoryScript script, Placements placements) {
        this(aliases, ids, placement, api, placedEvents, events, script, placements, Stock.DEFAULT_TIMEOUT);
    }

    /** For the DSL's own tests, which prove a failing poll fails without waiting the full default. */
    Orders(Aliases aliases, OrderIds ids, OrderPlacement placement, OrderApi api, OrderPlacedEvents placedEvents,
           InventoryEvents events, InventoryScript script, Placements placements, Duration timeout) {
        this.aliases = aliases;
        this.ids = ids;
        this.placement = placement;
        this.api = api;
        this.placedEvents = placedEvents;
        this.events = events;
        this.script = script;
        this.placements = placements;
        this.timeout = timeout;
    }

    /**
     * {@code orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1")}: a new order with these lines is placed.
     * For a draft this test created ({@code orders.create}), adds any lines given and places it. Each call is
     * a new placement, not a redelivery of an earlier one; {@code stock.confirm…} then looks only at replies after it.
     * Any refusal throws: to expect one, use {@code orders.tryPlace}.
     */
    @Step("orders.place {args}")
    public void place(String... args) {
        var parsed = Args.parse("orders.place", Set.of("order", "line"), args);
        var name = parsed.required("order");
        var lines = lines(parsed);
        if (ids.draft(name)) {
            var id = ids.of(name);
            for (var line : lines) {
                mustSucceed(api.addLine(id, line.sku(), line.quantity()), "orders.place: add " + line + " to " + name);
                placedLines.computeIfAbsent(id, k -> new ArrayList<>()).add(line);
            }
            placements.placed(id, events.forOrder(id).size());
            mustSucceed(api.place(id), "orders.place: place " + name);
            ids.placed(name, id);
        } else {
            var suggested = aliases.of(name);
            placements.placed(suggested, events.forOrder(suggested).size());
            var id = placement.place(suggested, lines);
            ids.placed(name, id);
            placedLines.put(id, lines);
            if (!id.equals(suggested)) {
                // A new ID the service just chose has no earlier replies. Counting now could count its own reply,
                // which may already be here, and so hide it from confirm…
                placements.placed(id, 0);
            }
        }
    }

    /** {@code orders.create("order: o1")}: a draft order, with no lines yet. */
    @Step("orders.create {args}")
    public void create(String... args) {
        var name = Args.parse("orders.create", Set.of("order"), args).required("order");
        ids.created(name, api.create());
    }

    /** {@code orders.addLine("order: o1", "line: SKU-A x2")}: adds lines to a draft order; any refusal throws. */
    @Step("orders.addLine {args}")
    public void addLine(String... args) {
        var parsed = Args.parse("orders.addLine", Set.of("order", "line"), args);
        var name = parsed.required("order");
        for (var line : lines(parsed)) {
            mustSucceed(api.addLine(ids.of(name), line.sku(), line.quantity()), "orders.addLine: add " + line + " to " + name);
            placedLines.computeIfAbsent(ids.of(name), k -> new ArrayList<>()).add(line);
        }
    }

    /** {@code orders.tryAddLine("order: o1", "line: SKU-A x0")}: tries to add one line; check with {@code confirmRefused}. */
    @Step("orders.tryAddLine {args}")
    public void tryAddLine(String... args) {
        var parsed = Args.parse("orders.tryAddLine", Set.of("order", "line"), args);
        var name = parsed.required("order");
        var line = parsed.required("line");
        var parsedLine = line(parsed, line);
        attempted("adding " + line + " to " + name, api.addLine(ids.of(name), parsedLine.sku(), parsedLine.quantity()));
    }

    /** {@code orders.tryPlace("order: o1")}: tries to place an order this test created; check with {@code confirmRefused}. */
    @Step("orders.tryPlace {args}")
    public void tryPlace(String... args) {
        var name = Args.parse("orders.tryPlace", Set.of("order"), args).required("order");
        var id = ids.of(name);
        placements.placed(id, events.forOrder(id).size());
        var answer = api.place(id);
        if (answer instanceof OrderApi.Accepted) {
            ids.placed(name, id);
        }
        attempted("placing " + name, answer);
    }

    /** {@code orders.tryLookUp("order: o9")}: tries to look an order up; check with {@code confirmRefused}. */
    @Step("orders.tryLookUp {args}")
    public void tryLookUp(String... args) {
        var name = Args.parse("orders.tryLookUp", Set.of("order"), args).required("order");
        attempted("looking up " + name, api.get(ids.of(name)));
    }

    /**
     * {@code orders.confirmRefused("status: 422", "code: ORDER_EMPTY")}: the last {@code try…} was refused with that
     * status and problem-details {@code code}. Asserts the code, never the {@code detail} text.
     */
    @Step("orders.confirmRefused {args}")
    public void confirmRefused(String... args) {
        var parsed = Args.parse("orders.confirmRefused", Set.of("status", "code"), args);
        var status = parsed.requiredInt("status");
        var code = parsed.required("code");
        if (lastAttempt == null) {
            throw parsed.error("nothing to check: call an orders.try… sentence first");
        }
        assertThat(lastAttempt).as("the answer to %s", lastAttemptDescription).isInstanceOf(OrderApi.Refused.class);
        var refused = (OrderApi.Refused) lastAttempt;
        assertThat(refused.status()).as("status for %s (body: %s)", lastAttemptDescription, refused.body())
                .isEqualTo(status);
        assertThat(refused.code()).as("problem-details code for %s (body: %s)", lastAttemptDescription, refused.body())
                .isEqualTo(code);
    }

    /**
     * {@code orders.confirmStatus("order: o1", "status: CONFIRMED")}: waits until order-service shows the order in that
     * status. For a rejection, {@code "reason: INSUFFICIENT_STOCK"} and {@code "sku: SKU-B"} also check why. Where a
     * fake inventory answers, fails at once if it couldn't answer the order (an unscripted SKU, say), or if the
     * {@code OrderPlaced} it received doesn't carry the lines this test placed.
     */
    @Step("orders.confirmStatus {args}")
    public void confirmStatus(String... args) {
        var parsed = Args.parse("orders.confirmStatus", Set.of("order", "status", "reason", "sku"), args);
        var name = parsed.required("order");
        var id = ids.of(name);
        var status = parsed.required("status");
        var reason = parsed.optional("reason");
        var sku = parsed.optional("sku").map(aliases::of);
        await("orders.confirmStatus " + name)
                .atMost(timeout)
                .pollInterval(POLL_INTERVAL)
                // One condition: Awaitility keeps only the last failFast given
                .failFast("the fake inventory couldn't answer " + name + ", or the OrderPlaced it received doesn't "
                                + "carry the lines placed (" + placedLines.get(id) + ")",
                        () -> !script.problems(id).isEmpty()
                                || placedLines.containsKey(id) && script.received(id)
                                        .map(got -> !sameLines(got, placedLines.get(id))).orElse(false))
                .untilAsserted(() -> {
                    var lookup = api.get(id);
                    assertThat(lookup).as("looking up %s", name).isInstanceOf(OrderApi.Found.class);
                    var order = ((OrderApi.Found) lookup).order();
                    assertThat(order.status()).as("status of %s", name).isEqualTo(status);
                    reason.ifPresent(r -> assertThat(order.reasonCode()).as("reason code of %s", name).isEqualTo(r));
                    sku.ifPresent(s -> assertThat(order.rejectedSku()).as("rejected SKU of %s", name).isEqualTo(s));
                });
    }

    /**
     * {@code orders.redeliver("order: o1")}: the order's latest {@code OrderPlaced} arrives again, unchanged, as Kafka
     * may redeliver it. Returns once inventory-service has consumed the duplicate, so a {@code stock.confirmLevel}
     * after it checks the state the duplicate left, not the state before it arrived. inventory-service's component
     * tier only.
     * <p>
     * How it knows: the driver follows the duplicate with an empty {@code OrderPlaced} for the same order, which Kafka
     * delivers after it, and this waits for a reply. Replies so far don't count for later {@code confirm…}s. The
     * original placement must already be answered (confirm it first), so its reply can't be mistaken for the marker's.
     * Both rules are workarounds for replies not naming the event they answer; dafywinf/ddd-microservices-lab#46
     * (a {@code causationId} on replies) removes them.
     */
    @Step("orders.redeliver {args}")
    public void redeliver(String... args) {
        var orderId = ids.of(Args.parse("orders.redeliver", Set.of("order"), args).required("order"));
        var before = events.forOrder(orderId).size();
        if (before <= placements.eventsBefore(orderId)) {
            // Otherwise the original's late reply could be taken for the marker's, and the duplicate still be unread
            throw new IllegalStateException("orders.redeliver: confirm the placement of " + orderId
                    + " (stock.confirmReserved or stock.confirmReservationFailed) before redelivering it");
        }
        placedEvents.redeliver(orderId);
        await("inventory-service consumed the redelivered OrderPlaced for " + orderId)
                .atMost(timeout)
                .pollInterval(POLL_INTERVAL)
                .untilAsserted(() -> assertThat(events.forOrder(orderId))
                        .as("inventory.v1 events for %s after redelivery", orderId)
                        .hasSizeGreaterThan(before));
        placements.placed(orderId, events.forOrder(orderId).size());
    }

    /** Same lines, in any order (the event's order isn't part of the contract). */
    private static boolean sameLines(List<OrderPlacement.Line> a, List<OrderPlacement.Line> b) {
        var counts = new HashMap<OrderPlacement.Line, Integer>();
        a.forEach(l -> counts.merge(l, 1, Integer::sum));
        b.forEach(l -> counts.merge(l, -1, Integer::sum));
        return counts.values().stream().allMatch(c -> c == 0);
    }

    private void attempted(String description, Object answer) {
        lastAttemptDescription = description;
        lastAttempt = answer;
    }

    private List<OrderPlacement.Line> lines(Args parsed) {
        return parsed.all("line").stream().map(line -> line(parsed, line)).toList();
    }

    private OrderPlacement.Line line(Args parsed, String line) {
        var m = LINE.matcher(line);
        if (!m.matches()) {
            throw parsed.error("a line is \"<sku> x<quantity>\", for example \"SKU-A x2\", but got \"" + line + "\"");
        }
        return new OrderPlacement.Line(aliases.of(m.group(1)), Integer.parseInt(m.group(2)));
    }

    private static void mustSucceed(OrderApi.Result result, String step) {
        if (result instanceof OrderApi.Refused refused) {
            throw new IllegalStateException(step + " was refused with " + refused.status()
                    + (refused.code() == null ? "" : " " + refused.code()) + ": " + refused.body()
                    + ". To expect a refusal, use an orders.try… sentence and orders.confirmRefused");
        }
    }
}
