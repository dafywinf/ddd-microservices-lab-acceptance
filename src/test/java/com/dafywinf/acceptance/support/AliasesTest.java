package com.dafywinf.acceptance.support;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Epic("Acceptance Harness")
@Feature("Aliasing")
class AliasesTest {

    @Test
    @Story("Names get a per-test suffix")
    void aNameGetsTheTestsSuffix() {
        var aliases = Aliases.withSuffix("1a2b3c4d");

        assertThat(aliases.of("SKU-A")).isEqualTo("SKU-A-1a2b3c4d");
        assertThat(aliases.of("o1")).isEqualTo("o1-1a2b3c4d");
    }

    @Test
    @Story("Names get a per-test suffix")
    void theSameNameAlwaysGetsTheSameAlias() {
        var aliases = Aliases.withSuffix("1a2b3c4d");

        assertThat(aliases.of("SKU-A")).isEqualTo(aliases.of("SKU-A"));
        assertThat(aliases.all()).containsExactly(java.util.Map.entry("SKU-A", "SKU-A-1a2b3c4d"));
    }

    @Test
    @Story("Names get a per-test suffix")
    void anAliasIsNotAliasedAgain() {
        var aliases = Aliases.withSuffix("1a2b3c4d");

        assertThat(aliases.of(aliases.of("SKU-A"))).isEqualTo("SKU-A-1a2b3c4d");
    }

    @Test
    @Story("Each test has its own suffix")
    void eachTestGetsADifferentEightHexDigitSuffix() {
        var first = Aliases.forNewTest();
        var second = Aliases.forNewTest();

        assertThat(first.suffix()).matches("[0-9a-f]{8}");
        assertThat(second.suffix()).matches("[0-9a-f]{8}");
        assertThat(first.of("SKU-A")).isNotEqualTo(second.of("SKU-A"));
    }

    @Test
    @Story("Names get a per-test suffix")
    void aBlankNameIsRefused() {
        var aliases = Aliases.withSuffix("1a2b3c4d");

        assertThatThrownBy(() -> aliases.of(" ")).isInstanceOf(IllegalArgumentException.class);
    }
}
