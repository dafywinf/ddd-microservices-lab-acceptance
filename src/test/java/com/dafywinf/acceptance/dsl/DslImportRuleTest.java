package com.dafywinf.acceptance.dsl;

import com.tngtech.archunit.base.DescribedPredicate;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import com.tngtech.archunit.core.importer.ImportOption;
import com.tngtech.archunit.lang.ArchRule;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.core.domain.JavaClass.Predicates.resideInAPackage;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.classes;
import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The DSL's import rule: a class under {@code dsl/} depends on nothing from a driver package except the driver
 * interfaces (and the types declared inside them). That's what lets one DSL sentence run at both tiers: the
 * environment picks the implementation. Checked on the compiled classes, so a fully qualified reference counts as
 * much as an import.
 */
@Epic("Acceptance Harness")
@Feature("DSL")
class DslImportRuleTest {

    private static final String ROOT = "com.dafywinf.acceptance";
    private static final String DRIVERS = ROOT + ".drivers";

    /** A top-level interface in {@code drivers}, or a type nested in one ({@code InventoryApi.StockLevel}). */
    private static final DescribedPredicate<JavaClass> DRIVER_INTERFACE =
            DescribedPredicate.describe("driver interfaces", c -> {
                var top = c;
                while (top.getEnclosingClass().isPresent()) {
                    top = top.getEnclosingClass().get();
                }
                return top.getPackageName().equals(DRIVERS) && top.isInterface();
            });

    static final ArchRule DSL_USES_DRIVER_INTERFACES_ONLY = noClasses()
            .that().resideInAPackage("..dsl..")
            .should().dependOnClassesThat(resideInAPackage(DRIVERS + "..").and(DescribedPredicate.not(DRIVER_INTERFACE)))
            .because("the DSL must run unchanged at both tiers; the environment chooses the driver implementation");

    /** Keeps the boundary honest: the {@code drivers} package itself holds only interfaces, implementations live below. */
    static final ArchRule DRIVERS_PACKAGE_HOLDS_ONLY_INTERFACES = classes()
            .that().resideInAPackage(DRIVERS).and().areTopLevelClasses()
            .should().beInterfaces();

    private static final JavaClasses MAIN = new ClassFileImporter()
            .withImportOption(ImportOption.Predefined.DO_NOT_INCLUDE_TESTS)
            .importPackages(ROOT);

    @Test
    @Story("The DSL depends on driver interfaces only")
    void dslClassesDependOnDriverInterfacesOnly() {
        // Not vacuous: the DSL classes are there, and they do use the driver interfaces
        assertThat(MAIN.stream().filter(c -> c.getPackageName().equals(ROOT + ".dsl")).map(JavaClass::getSimpleName))
                .contains("Stock", "Orders");
        assertThat(MAIN.get(Stock.class).getDirectDependenciesFromSelf())
                .anyMatch(d -> d.getTargetClass().getPackageName().equals(DRIVERS));

        DSL_USES_DRIVER_INTERFACES_ONLY.check(MAIN);
    }

    @Test
    @Story("The DSL depends on driver interfaces only")
    void theDriversPackageHoldsOnlyInterfaces() {
        DRIVERS_PACKAGE_HOLDS_ONLY_INTERFACES.check(MAIN);
    }

    @Test
    @Story("The DSL depends on driver interfaces only")
    void theRuleCatchesADslClassThatUsesADriverImplementation() {
        var fixture = new ClassFileImporter().importPackages(ROOT + ".dslrulefixture");

        assertThatThrownBy(() -> DSL_USES_DRIVER_INTERFACES_ONLY.check(fixture))
                .isInstanceOf(AssertionError.class)
                .hasMessageContaining("BadStock")
                .hasMessageContaining("drivers.http.HttpInventoryApi")
                .hasMessageContaining("drivers.kafka.KafkaOrderPlacement");
    }
}
