package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.OrderPlacement.Line;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderApi;
import org.awaitility.core.ConditionTimeoutException;
import org.awaitility.core.TerminalFailureException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Epic("Acceptance Harness")
@Feature("DSL")
class OrdersTest {

    private final Aliases aliases = Aliases.forNewTest();
    private final FakeDrivers drivers = new FakeDrivers();
    private final Placements placements = new Placements();
    private final FakeOrderService orderService = new FakeOrderService();
    private final Orders orders = new Orders(aliases, new OrderIds(aliases), drivers, orderService, drivers, drivers,
            orderService, placements, Duration.ofMillis(500));

    @Test
    @Story("Sentences alias every SKU and order ID")
    void placeSendsTheAliasedOrderAndLines() {
        orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");

        var orderId = "o1-" + aliases.suffix();
        assertThat(drivers.placedOrders).containsExactly(orderId);
        assertThat(drivers.placedLines.get(orderId)).containsExactly(
                new Line("SKU-A-" + aliases.suffix(), 2),
                new Line("SKU-B-" + aliases.suffix(), 1));
    }

    @Test
    @Story("Sentences alias every SKU and order ID")
    void eachPlaceIsANewPlacement() {
        orders.place("order: o1", "line: SKU-A x1");
        orders.place("order: o1", "line: SKU-A x1");

        assertThat(drivers.placedOrders).hasSize(2);
    }

    @Test
    @Story("A redelivered event is consumed before the spec goes on")
    void redeliverReturnsOnceInventoryServiceHasRepliedAfterTheDuplicate() {
        orders.place("order: o1", "line: SKU-A x1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1")));
        drivers.replyToRedelivery = new InventoryEvents.StockReserved(aliases.of("o1"));

        orders.redeliver("order: o1");

        assertThat(drivers.redelivered).containsExactly(aliases.of("o1"));
        // The marker's reply doesn't count for a later confirm…
        assertThat(placements.eventsBefore(aliases.of("o1"))).isEqualTo(2);
    }

    @Test
    @Story("A redelivered event is consumed before the spec goes on")
    void redeliverFailsWhenNoReplyFollowsTheDuplicate() {
        orders.place("order: o1", "line: SKU-A x1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1")));

        assertThatThrownBy(() -> orders.redeliver("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("after redelivery");
    }

    @Test
    @Story("A redelivered event is consumed before the spec goes on")
    void redeliverRefusesBeforeTheOriginalPlacementIsAnswered() {
        orders.place("order: o1", "line: SKU-A x1");

        assertThatThrownBy(() -> orders.redeliver("order: o1"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("before redelivering");
        assertThat(drivers.redelivered).isEmpty();
    }

    @Test
    @Story("Orders are driven step by step through order-service")
    void aCreatedDraftIsFilledAndPlacedThroughOrderService() {
        orders.create("order: o1");
        orders.place("order: o1", "line: SKU-A x2");

        var id = orderService.orders.keySet().iterator().next();
        assertThat(orderService.calls).containsExactly(
                "create " + id, "addLine " + id + " " + aliases.of("SKU-A") + " x2", "place " + id);
        assertThat(drivers.placedOrders).as("not published as an event").isEmpty();
    }

    @Test
    @Story("Refusals are asserted by status and code")
    void confirmRefusedChecksTheLastAttempt() {
        orders.create("order: o1");
        orderService.refuseNext = new OrderApi.Refused(422, "ORDER_EMPTY", "{}");
        orders.tryPlace("order: o1");

        orders.confirmRefused("status: 422", "code: ORDER_EMPTY");
        assertThatThrownBy(() -> orders.confirmRefused("status: 409", "code: ORDER_EMPTY"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("status for placing o1");
        assertThatThrownBy(() -> orders.confirmRefused("status: 422", "code: ORDER_NOT_DRAFT"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("problem-details code");
    }

    @Test
    @Story("Refusals are asserted by status and code")
    void confirmRefusedFailsWhenTheAttemptWasAcceptedOrNeverMade() {
        assertThatThrownBy(() -> orders.confirmRefused("status: 404", "code: ORDER_NOT_FOUND"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("call an orders.try… sentence first");

        orders.create("order: o1");
        orders.tryAddLine("order: o1", "line: SKU-A x1");
        assertThatThrownBy(() -> orders.confirmRefused("status: 400", "code: VALIDATION_FAILED"))
                .isInstanceOf(AssertionError.class).hasMessageContaining("Accepted");
    }

    @Test
    @Story("Refusals are asserted by status and code")
    void anUnknownOrderIsLookedUpUnderAnIdNoServiceHasSeen() {
        orders.tryLookUp("order: o9");

        orders.confirmRefused("status: 404", "code: ORDER_NOT_FOUND");
    }

    @Test
    @Story("Orders are driven step by step through order-service")
    void aPlainStepThatIsRefusedThrows() {
        orders.create("order: o1");
        orderService.refuseNext = new OrderApi.Refused(500, null, "boom");

        assertThatThrownBy(() -> orders.addLine("order: o1", "line: SKU-A x1"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("orders.try…");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmStatusChecksStatusAndTheRejectionReason() {
        orders.create("order: o1");
        var id = orderService.orders.keySet().iterator().next();
        orderService.orders.put(id, new OrderApi.OrderView(id, "REJECTED", List.of(), "INSUFFICIENT_STOCK",
                aliases.of("SKU-B")));

        orders.confirmStatus("order: o1", "status: REJECTED", "reason: INSUFFICIENT_STOCK", "sku: SKU-B");
        assertThatThrownBy(() -> orders.confirmStatus("order: o1", "status: CONFIRMED"))
                .isInstanceOf(ConditionTimeoutException.class).hasMessageContaining("status of o1");
        assertThatThrownBy(() -> orders.confirmStatus("order: o1", "status: REJECTED", "sku: SKU-A"))
                .isInstanceOf(ConditionTimeoutException.class).hasMessageContaining("rejected SKU of o1");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmStatusFailsAtOnceWhenTheFakeInventoryCouldNotAnswer() {
        var slow = new Orders(aliases, new OrderIds(aliases), drivers, orderService, drivers, drivers, orderService,
                placements, Duration.ofSeconds(30));
        slow.create("order: o1");
        var id = orderService.orders.keySet().iterator().next();
        orderService.problems.put(id, List.of("OrderPlaced has SKUs nobody scripted"));

        assertThatThrownBy(() -> slow.confirmStatus("order: o1", "status: CONFIRMED"))
                .isInstanceOf(TerminalFailureException.class).hasMessageContaining("fake inventory");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmStatusFailsAtOnceWhenThePublishedOrderLostALine() {
        var slow = new Orders(aliases, new OrderIds(aliases), drivers, orderService, drivers, drivers, orderService,
                placements, Duration.ofSeconds(30));
        slow.create("order: o1");
        slow.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");
        var id = orderService.orders.keySet().iterator().next();
        orderService.orders.put(id, new OrderApi.OrderView(id, "CONFIRMED", List.of(), null, null));
        orderService.received.put(id, List.of(new com.dafywinf.acceptance.drivers.OrderPlacement.Line(aliases.of("SKU-A"), 2)));

        assertThatThrownBy(() -> slow.confirmStatus("order: o1", "status: CONFIRMED"))
                .isInstanceOf(TerminalFailureException.class).hasMessageContaining("doesn't carry the lines placed")
                .hasMessageContaining(aliases.of("SKU-B"));

        orderService.received.put(id, List.of(
                new com.dafywinf.acceptance.drivers.OrderPlacement.Line(aliases.of("SKU-B"), 1),
                new com.dafywinf.acceptance.drivers.OrderPlacement.Line(aliases.of("SKU-A"), 2)));
        slow.confirmStatus("order: o1", "status: CONFIRMED");
    }

    @Test
    @Story("Malformed sentences fail loudly")
    void malformedSentencesAreRefused() {
        assertThatThrownBy(() -> orders.place("line: SKU-A x2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"order: …\" is required");
        assertThatThrownBy(() -> orders.place("order: o1", "line: SKU-A 2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"<sku> x<quantity>\"");
        assertThatThrownBy(() -> orders.place("order: o1", "lines: SKU-A x2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unknown key \"lines\"");
        assertThat(drivers.placedOrders).isEmpty();
    }
}
