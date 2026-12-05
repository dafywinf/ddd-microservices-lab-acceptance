package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.errors.TimeoutException;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Smoke test of the component environment: the service is up and healthy, the topics exist, and the image is the one
 * asked for. A harness test, not a spec: it reaches past the DSL (which arrives in T08) to check the environment.
 * {@link ComponentEnvironmentSharedTest} proves a second spec class reuses the same containers.
 */
@Epic("Acceptance Harness")
@Feature("Component Environment")
@Component("inventory-service")
class ComponentEnvironmentTest extends AcceptanceSpec {

    private static final String NOT_CREATED = "not.created.v1";

    @Test
    @Story("The service under test is healthy")
    void inventoryServiceReportsHealthy(ComponentEnvironment.Running env) throws Exception {
        var response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create(env.serviceUrl() + "/actuator/health"))
                        .timeout(Duration.ofSeconds(5))
                        .build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).contains("\"status\":\"UP\"");
    }

    @Test
    @Story("Topics are created up front")
    void bothTopicsExistAndNothingElseIsAutoCreated(ComponentEnvironment.Running env) throws Exception {
        try (var admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, env.kafkaBootstrapServers()))) {
            assertThat(admin.listTopics().names().get(10, TimeUnit.SECONDS))
                    .contains(ComponentEnvironment.ORDERS_TOPIC, ComponentEnvironment.INVENTORY_TOPIC);

            // Auto-creation is off, as in SIT: a producer can't conjure up a topic the harness didn't create
            try (var producer = new KafkaProducer<>(
                    Map.<String, Object>of(
                            ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, env.kafkaBootstrapServers(),
                            ProducerConfig.MAX_BLOCK_MS_CONFIG, 3_000),
                    new StringSerializer(), new StringSerializer())) {
                assertThatThrownBy(() -> producer.send(new ProducerRecord<>(NOT_CREATED, "x")).get(5, TimeUnit.SECONDS))
                        .hasCauseInstanceOf(TimeoutException.class);
            }
            assertThat(admin.listTopics().names().get(10, TimeUnit.SECONDS)).doesNotContain(NOT_CREATED);
        }
    }

    @Test
    @Story("The image tag comes from sut.version")
    void theImageIsTheRequestedVersionOrTheLatestRelease(ComponentEnvironment.Running env) {
        var requested = "inventory-service".equals(System.getProperty("sut.service", ""))
                ? System.getProperty(ComponentEnvironment.VERSION, "") : "";
        var expected = requested.isBlank() ? TestImages.INVENTORY_SERVICE.getVersionPart() : requested;

        assertThat(env.serviceImage())
                .isEqualTo(TestImages.INVENTORY_SERVICE.withTag(expected).asCanonicalNameString());
    }

    @Test
    @Story("The environment starts once per run")
    void theEnvironmentHasStartedOnce() {
        assertThat(ComponentEnvironment.starts(ComponentEnvironment.Service.INVENTORY)).isEqualTo(1);
    }
}
