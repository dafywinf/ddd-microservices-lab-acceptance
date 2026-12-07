package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.OrderPlacement.Line;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Epic("Acceptance Harness")
@Feature("Subsystem Environment")
class ObservedInventoryTest {

    private final Map<String, List<Line>> published = Map.of("o1", List.of(new Line("SKU-A", 2)));
    private final ObservedInventory inventory = new ObservedInventory(id -> Optional.ofNullable(published.get(id)));

    @Test
    @Story("Where the real inventory answers, there's nothing to script")
    void scriptingTheFakeSaysToSeedStockInstead() {
        assertThatThrownBy(() -> inventory.willReserve("SKU-A"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("stock.seed");
        assertThatThrownBy(() -> inventory.willReject("SKU-A"))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("stock.seed");
    }

    @Test
    @Story("Where the real inventory answers, there's nothing to script")
    void reportsNoProblemsAndThePublishedLines() {
        assertThat(inventory.problems("o1")).isEmpty();
        assertThat(inventory.received("o1")).contains(List.of(new Line("SKU-A", 2)));
        assertThat(inventory.received("o2")).isEmpty();
    }
}
