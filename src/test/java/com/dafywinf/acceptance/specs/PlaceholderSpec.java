package com.dafywinf.acceptance.specs;

import com.dafywinf.acceptance.AcceptanceSpec;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Proves the harness runs a spec end to end (discovery, base class, aliasing, Allure) before any environment exists.
 * Not tied to a tier, so it runs in every build. Delete it once T09's inventory specs are in.
 */
@Epic("Acceptance Harness")
@Feature("Spec Runner")
class PlaceholderSpec extends AcceptanceSpec {

    @Test
    @Story("A spec runs with its own aliases")
    void aSpecRunsWithItsOwnAliases() {
        var sku = aliases.of("SKU-A");

        assertThat(sku).isEqualTo("SKU-A-" + aliases.suffix());
        assertThat(aliases.of("SKU-A")).isEqualTo(sku);
    }
}
