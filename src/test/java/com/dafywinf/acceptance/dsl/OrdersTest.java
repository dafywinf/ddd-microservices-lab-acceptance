package com.dafywinf.acceptance.dsl;

import com.dafywinf.acceptance.drivers.OrderPlacement.Line;
import com.dafywinf.acceptance.support.Aliases;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Epic("Acceptance Harness")
@Feature("DSL")
class OrdersTest {

    private final Aliases aliases = Aliases.forNewTest();
    private final FakeDrivers drivers = new FakeDrivers();
    private final Orders orders = new Orders(aliases, drivers, drivers, new Placements());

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
