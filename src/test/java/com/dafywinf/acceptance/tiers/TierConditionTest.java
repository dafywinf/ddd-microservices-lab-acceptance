package com.dafywinf.acceptance.tiers;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import org.junit.platform.testkit.engine.EngineExecutionResults;
import org.junit.platform.testkit.engine.EngineTestKit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.platform.engine.discovery.DiscoverySelectors.selectClass;

/** Runs small fixture specs through the JUnit engine with different tier settings, and counts what ran. */
@Epic("Acceptance Harness")
@Feature("Tiers")
class TierConditionTest {

    @Component("inventory-service")
    static class InventoryComponentSpec {
        @Test void spec() { }
    }

    @Subsystem
    static class SubsystemOnlySpec {
        @Test void spec() { }
    }

    @Component("inventory-service")
    @Subsystem
    static class BothTiersSpec {
        @Test void spec() { }
    }

    @Component("order-service")
    static class MixedSpec {
        @Test void componentOnly() { }
        @Subsystem @Test void alsoSubsystem() { }
    }

    static class UntieredSpec {
        @Test void spec() { }
    }

    @Test
    @Story("Component specs run for their service")
    void aComponentSpecRunsForItsServiceAndForAllServices() {
        assertThat(succeeded(run(InventoryComponentSpec.class, "component", "inventory-service"))).isEqualTo(1);
        assertThat(succeeded(run(InventoryComponentSpec.class, "component", ""))).isEqualTo(1);
    }

    @Test
    @Story("Component specs run for their service")
    void aComponentSpecIsSkippedForAnotherService() {
        var results = run(InventoryComponentSpec.class, "component", "order-service");

        assertThat(succeeded(results)).isZero();
        assertThat(skipped(results)).isEqualTo(1);
    }

    @Test
    @Story("Subsystem specs run only in the subsystem tier")
    void aSubsystemSpecRunsOnlyInTheSubsystemTier() {
        assertThat(succeeded(run(SubsystemOnlySpec.class, "subsystem", ""))).isEqualTo(1);
        assertThat(succeeded(run(SubsystemOnlySpec.class, "component", ""))).isZero();
        assertThat(succeeded(run(InventoryComponentSpec.class, "subsystem", ""))).isZero();
    }

    @Test
    @Story("A spec can carry both tiers")
    void aSpecWithBothTiersRunsInEither() {
        assertThat(succeeded(run(BothTiersSpec.class, "component", "inventory-service"))).isEqualTo(1);
        assertThat(succeeded(run(BothTiersSpec.class, "subsystem", ""))).isEqualTo(1);
    }

    @Test
    @Story("A method can add a tier to its class's")
    void aMethodAnnotationAddsToTheClassTier() {
        assertThat(succeeded(run(MixedSpec.class, "component", "order-service"))).isEqualTo(2);
        assertThat(succeeded(run(MixedSpec.class, "subsystem", ""))).isEqualTo(1);
    }

    @Test
    @Story("Untiered tests always run")
    void aSpecWithNoTierAlwaysRuns() {
        assertThat(succeeded(run(UntieredSpec.class, "subsystem", ""))).isEqualTo(1);
        assertThat(succeeded(run(UntieredSpec.class, "component", "order-service"))).isEqualTo(1);
    }

    @Test
    @Story("An unknown tier is an error")
    void anUnknownTierFailsLoudly() {
        var results = run(InventoryComponentSpec.class, "sit", "");

        assertThat(succeeded(results)).isZero();
        assertThat(results.allEvents().failed().count()).isPositive();
    }

    private static EngineExecutionResults run(Class<?> spec, String tier, String service) {
        return EngineTestKit.engine("junit-jupiter")
                .selectors(selectClass(spec))
                .configurationParameter(TierCondition.TIER, tier)
                .configurationParameter(TierCondition.SERVICE, service)
                // Keep the fixture specs out of the Allure report: Allure's Jupiter extension is autodetected
                .configurationParameter("junit.jupiter.extensions.autodetection.enabled", "false")
                .execute();
    }

    private static long succeeded(EngineExecutionResults results) {
        return results.testEvents().succeeded().count();
    }

    private static long skipped(EngineExecutionResults results) {
        return results.allEvents().skipped().count();
    }
}
