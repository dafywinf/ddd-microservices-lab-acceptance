package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.InventoryApi.StockLevel;
import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.awaitility.core.ConditionTimeoutException;
import org.awaitility.core.TerminalFailureException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The stock DSL against in-memory drivers: it aliases what it sends, and each {@code confirm…} passes on the
 * outcome, fails when it doesn't come, and fails at once on the opposite outcome. The real drivers are covered by
 * the specs at the component tier.
 */
@Epic("Acceptance Harness")
@Feature("DSL")
class StockTest {

    /** Short, so the failing cases don't wait the full 5 s default. */
    private static final Duration TIMEOUT = Duration.ofMillis(500);

    private final Aliases aliases = Aliases.forNewTest();
    private final FakeDrivers drivers = new FakeDrivers();
    private final FakeOrderService orderService = new FakeOrderService();
    private final OrderIds ids = new OrderIds(aliases);
    private final Stock stock = stock(drivers, TIMEOUT);
    private final Orders orders = new Orders(aliases, ids, drivers, orderService, drivers, drivers, orderService);

    private Stock stock(FakeDrivers inventory, Duration timeout) {
        return new Stock(aliases, ids, inventory, inventory, orderService, inventory, timeout);
    }

    /** Places the order and returns the {@code eventId} of that placement, which a reply names as its causationId. */
    private String placed(String order) {
        orders.place("order: " + order, "line: SKU-A x1");
        return drivers.latestEventId(aliases.of(order)).orElseThrow();
    }

    @Test
    @Story("Sentences alias every SKU and order ID")
    void seedSendsTheAliasedSku() {
        stock.seed("sku: SKU-A", "available: 10");

        assertThat(drivers.levels).containsOnlyKeys("SKU-A-" + aliases.suffix());
        assertThat(drivers.levels.get(aliases.of("SKU-A")).available()).isEqualTo(10);
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmLevelPassesWhenTheLevelArrivesWithinTheTimeout() {
        var sku = aliases.of("SKU-A");
        CompletableFuture.runAsync(() -> drivers.levels.put(sku, new StockLevel(sku, 8, 2)),
                CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS));

        stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmLevelFailsWhenTheLevelIsWrong() {
        stock.seed("sku: SKU-A", "available: 10");

        assertThatThrownBy(() -> stock.confirmLevel("sku: SKU-A", "available: 8"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("available for " + aliases.of("SKU-A"));
        assertThatThrownBy(() -> stock.confirmLevel("sku: SKU-A", "reserved: 2"))
                .isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmLevelFailsForAnUnknownSku() {
        assertThatThrownBy(() -> stock.confirmLevel("sku: SKU-Z", "available: 0"))
                .isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmReservedPassesOnStockReservedForThatOrder() {
        var placement = placed("o1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1"), placement));

        stock.confirmReserved("order: o1");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmReservedIgnoresOtherOrdersAndTimesOut() {
        var placement = placed("o1");
        drivers.events.add(new InventoryEvents.StockReserved("o1", placement));             // unaliased: another test's order
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o2"), placement));

        assertThatThrownBy(() -> stock.confirmReserved("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class);
    }

    @Test
    @Story("confirm… looks only at replies to the latest placement")
    void confirmReservedIgnoresAReplyThatDoesNotNameThePlacement() {
        placed("o1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1")));                // no causationId
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1"), "another-event"));

        assertThatThrownBy(() -> stock.confirmReserved("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("another-event");
    }

    @Test
    @Story("confirm… fails at once on the opposite outcome")
    void confirmReservedFailsAtOnceWhenTheReservationFailed() {
        var placement = placed("o1");
        drivers.events.add(new InventoryEvents.StockReservationFailed(aliases.of("o1"), "insufficient stock", placement));
        var slow = stock(drivers, Duration.ofSeconds(30));
        var started = System.nanoTime();

        assertThatThrownBy(() -> slow.confirmReserved("order: o1"))
                .isInstanceOf(TerminalFailureException.class)
                .hasMessageContaining("StockReservationFailed");
        assertThat(Duration.ofNanos(System.nanoTime() - started)).isLessThan(Duration.ofSeconds(5));
    }

    @Test
    @Story("confirm… polls for the outcome")
    void confirmReservationFailedPassesOnStockReservationFailed() {
        var placement = placed("o1");
        drivers.events.add(new InventoryEvents.StockReservationFailed(aliases.of("o1"), "unknown sku", placement));

        stock.confirmReservationFailed("order: o1");
    }

    @Test
    @Story("confirm… fails at once on the opposite outcome")
    void confirmReservationFailedFailsAtOnceWhenStockWasReserved() {
        var placement = placed("o1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1"), placement));

        assertThatThrownBy(() -> stock.confirmReservationFailed("order: o1"))
                .isInstanceOf(TerminalFailureException.class)
                .hasMessageContaining("StockReserved");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void anUnrecognisedEventDoesNotCountAsAnOutcome() {
        placed("o1");
        drivers.events.add(new InventoryEvents.Unrecognised(aliases.of("o1"), "StockReserved", "{not json"));

        assertThatThrownBy(() -> stock.confirmReserved("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("{not json");
    }

    @Test
    @Story("confirm… looks only at replies to the latest placement")
    void aSecondPlacementIsNotConfirmedByTheReplyToTheFirst() {
        var first = placed("o1");
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1"), first));
        stock.confirmReserved("order: o1");

        var second = placed("o1");

        assertThatThrownBy(() -> stock.confirmReserved("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class);
        drivers.events.add(new InventoryEvents.StockReservationFailed(aliases.of("o1"), "insufficient stock", second));
        stock.confirmReservationFailed("order: o1");
    }

    @Test
    @Story("confirm… looks only at replies to the latest placement")
    void aLateReplyToAnEarlierPlacementIsIgnored() {
        var first = placed("o1");
        var second = placed("o1");
        drivers.events.add(new InventoryEvents.StockReservationFailed(aliases.of("o1"), "insufficient stock", first));
        drivers.events.add(new InventoryEvents.StockReserved(aliases.of("o1"), second));

        stock.confirmReserved("order: o1");
    }

    @Test
    @Story("confirm… polls for the outcome")
    void aConfirmBeforeAnyPlacementSaysSo() {
        assertThatThrownBy(() -> stock.confirmReserved("order: o1"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("the OrderPlaced for " + aliases.of("o1"));
    }

    @Test
    @Story("confirm… looks only at replies to the latest placement")
    void aConfirmWaitsForThePlacementToBePublished() {
        var id = aliases.of("o1");
        CompletableFuture.runAsync(() -> {
                    drivers.placedOrders.add(id);
                    drivers.events.add(new InventoryEvents.StockReserved(id, drivers.latestEventId(id).orElseThrow()));
                }, CompletableFuture.delayedExecutor(150, TimeUnit.MILLISECONDS));

        stock.confirmReserved("order: o1");
    }

    @Test
    @Story("Look up stock by SKU")
    void confirmLookupPassesWhenTheSkuIsFoundWithThoseLevels() {
        stock.seed("sku: SKU-A", "available: 10");

        stock.confirmLookup("sku: SKU-A", "available: 10", "reserved: 0");
    }

    @Test
    @Story("Look up stock by SKU")
    void confirmLookupFailsWhenTheLookupIsRefusedOrTheLevelsDiffer() {
        assertThatThrownBy(() -> stock.confirmLookup("sku: SKU-A", "available: 10"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("Refused");

        stock.seed("sku: SKU-A", "available: 10");
        assertThatThrownBy(() -> stock.confirmLookup("sku: SKU-A", "available: 9"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("available for " + aliases.of("SKU-A"));
    }

    @Test
    @Story("Look up stock by SKU")
    void confirmLookupRefusedPassesOnThatStatusAndCode() {
        stock.confirmLookupRefused("sku: SKU-Z", "status: 404", "code: SKU_NOT_FOUND");
    }

    @Test
    @Story("Look up stock by SKU")
    void confirmLookupRefusedFailsOnAnotherCodeAStatusOnlyRefusalOrAFoundSku() {
        assertThatThrownBy(() -> stock.confirmLookupRefused("sku: SKU-Z", "status: 404", "code: ORDER_NOT_FOUND"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("problem-details code");

        var plain404 = new FakeDrivers() {
            @Override
            public Lookup lookUp(String sku) {
                return new Refused(404, null, "{\"status\":404,\"error\":\"Not Found\"}");
            }
        };
        var onPlain404 = stock(plain404, TIMEOUT);
        assertThatThrownBy(() -> onPlain404.confirmLookupRefused("sku: SKU-Z", "status: 404", "code: SKU_NOT_FOUND"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("problem-details code");

        stock.seed("sku: SKU-A", "available: 1");
        assertThatThrownBy(() -> stock.confirmLookupRefused("sku: SKU-A", "status: 404", "code: SKU_NOT_FOUND"))
                .isInstanceOf(ConditionTimeoutException.class)
                .hasMessageContaining("Found");
    }

    @Test
    @Story("Malformed sentences fail loudly")
    void malformedSentencesAreRefused() {
        assertThatThrownBy(() -> stock.seed("sku: SKU-A"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("\"available: …\" is required");
        assertThatThrownBy(() -> stock.seed("sku: SKU-A", "availble: 10"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unknown key \"availble\"");
        assertThatThrownBy(() -> stock.seed("sku SKU-A", "available: 10"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("expected \"key: value\"");
        assertThatThrownBy(() -> stock.seed("sku: SKU-A", "available: ten"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("whole number");
        assertThatThrownBy(() -> stock.seed("sku: SKU-A", "sku: SKU-B", "available: 1"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("given 2 times");
        assertThatThrownBy(() -> stock.confirmLevel("sku: SKU-A"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("or both");
        assertThatThrownBy(() -> stock.confirmReservationFailed("order: o1", "reason: insufficient stock"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("unknown key \"reason\"");
        assertThat(drivers.levels).isEmpty();
    }
}
