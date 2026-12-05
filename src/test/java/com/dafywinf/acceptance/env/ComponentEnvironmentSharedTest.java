package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A second component spec class in the same run. Whichever of this and {@link ComponentEnvironmentTest} runs second
 * must find the containers already started, so the start count is still 1.
 */
@Epic("Acceptance Harness")
@Feature("Component Environment")
@Component("inventory-service")
class ComponentEnvironmentSharedTest extends AcceptanceSpec {

    @Test
    @Story("The environment starts once per run")
    void anotherSpecClassSharesTheSameEnvironment(ComponentEnvironment.Running env) {
        assertThat(env.serviceUrl()).startsWith("http://");
        assertThat(ComponentEnvironment.starts(ComponentEnvironment.Service.INVENTORY)).isEqualTo(1);
    }
}
