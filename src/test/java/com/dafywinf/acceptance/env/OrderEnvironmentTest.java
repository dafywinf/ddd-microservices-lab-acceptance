package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Smoke test of order-service's component environment: the service is healthy, the image is the one asked for, it
 * started once, and it's a separate environment from inventory-service's (its own broker). A harness test, not a
 * spec: it reaches past the DSL to check the environment.
 */
@Epic("Acceptance Harness")
@Feature("Component Environment")
@Component("order-service")
class OrderEnvironmentTest extends AcceptanceSpec {

    @Test
    @Story("The service under test is healthy")
    void orderServiceReportsHealthy(ComponentEnvironment.Running env) throws Exception {
        var response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(env.serviceUrl() + "/actuator/health"))
                        .timeout(Duration.ofSeconds(5))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(env.service()).isEqualTo(ComponentEnvironment.Service.ORDER);
        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @Story("The image tag comes from sut.version")
    void theImageIsTheRequestedVersionOrTheLatestRelease(ComponentEnvironment.Running env) {
        var requested = "order-service".equals(System.getProperty("sut.service", ""))
                ? System.getProperty(ComponentEnvironment.VERSION, "") : "";
        var expected = requested.isBlank() ? TestImages.ORDER_SERVICE.getVersionPart() : requested;

        assertThat(env.serviceImage()).isEqualTo(TestImages.ORDER_SERVICE.withTag(expected).asCanonicalNameString());
    }

    @Test
    @Story("The environment starts once per run")
    void theEnvironmentHasStartedOnce() {
        assertThat(ComponentEnvironment.starts(ComponentEnvironment.Service.ORDER)).isEqualTo(1);
    }
}
