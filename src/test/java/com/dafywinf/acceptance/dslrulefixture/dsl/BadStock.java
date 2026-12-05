package com.dafywinf.acceptance.dslrulefixture.dsl;

import com.dafywinf.acceptance.drivers.InventoryApi;
import com.dafywinf.acceptance.drivers.http.HttpInventoryApi;
import com.dafywinf.acceptance.drivers.kafka.KafkaOrderPlacement;

/**
 * Breaks the DSL import rule on purpose, so {@code DslImportRuleTest} can show the rule catches it. Lives outside the
 * real {@code dsl} package and in test sources, so the real check never sees it. Never instantiated.
 */
@SuppressWarnings("unused")
class BadStock {

    private final InventoryApi allowed = new HttpInventoryApi("http://localhost:1");

    void placeDirectly(KafkaOrderPlacement placement) {
        placement.place("o1", java.util.List.of());
    }
}
