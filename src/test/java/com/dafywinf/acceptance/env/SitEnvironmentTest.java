package com.dafywinf.acceptance.env;

import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Where the subsystem tier looks for the services: a system property, else an environment variable, else sut.env's default. */
@Epic("Acceptance Harness")
@Feature("Subsystem Environment")
class SitEnvironmentTest {

    @Test
    @Story("The subsystem tier finds the services by address")
    void defaultsToSitDns() {
        var endpoints = SitEnvironment.Endpoints.resolve(k -> null, k -> null);

        assertThat(endpoints).isEqualTo(new SitEnvironment.Endpoints(
                "http://order-service:8081", "http://inventory-service:8082", "redpanda-0.redpanda:9092"));
    }

    @Test
    @Story("The subsystem tier finds the services by address")
    void localDefaultsMatchTheLocalStack() {
        var endpoints = SitEnvironment.Endpoints.resolve(Map.of("sut.env", "local")::get, k -> null);

        assertThat(endpoints).isEqualTo(new SitEnvironment.Endpoints(
                "http://localhost:8081", "http://localhost:8082", "localhost:19092"));
    }

    @Test
    @Story("The subsystem tier finds the services by address")
    void aPropertyBeatsAVariableWhichBeatsTheDefault() {
        var properties = Map.of("sut.order-service.url", "http://from-property:1");
        var variables = Map.of(
                "SUT_ORDER_SERVICE_URL", "http://from-variable:1",
                "SUT_INVENTORY_SERVICE_URL", " http://from-variable:2 ",
                "SUT_KAFKA_BOOTSTRAP_SERVERS", "");

        var endpoints = SitEnvironment.Endpoints.resolve(properties::get, variables::get);

        assertThat(endpoints.orderServiceUrl()).isEqualTo("http://from-property:1");
        assertThat(endpoints.inventoryServiceUrl()).isEqualTo("http://from-variable:2");
        assertThat(endpoints.kafkaBootstrapServers()).as("blank counts as unset").isEqualTo("redpanda-0.redpanda:9092");
    }

    @Test
    @Story("The subsystem tier finds the services by address")
    void anUnknownEnvironmentIsRefused() {
        assertThatThrownBy(() -> SitEnvironment.Endpoints.resolve(Map.of("sut.env", "prod")::get, k -> null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("sut.env")
                .hasMessageContaining("'prod'");
    }
}
