package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.drivers.OrderPlacement.Line;
import com.dafywinf.acceptance.env.ComponentEnvironment;
import com.dafywinf.acceptance.tiers.Component;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

/**
 * The orders.v1 observer the subsystem tier uses, checked against a real broker: inventory-service's component
 * environment, where the harness publishes OrderPlaced itself, so the event ID and lines are known. A harness test,
 * not a spec: it reaches past the DSL to the drivers.
 */
@Epic("Acceptance Harness")
@Feature("Subsystem Environment")
@Component("inventory-service")
class KafkaOrderPlacedEventsTest extends AcceptanceSpec {

    @Test
    @Story("The subsystem tier sees what order-service published")
    void seesEachOrdersLatestOrderPlaced(ComponentEnvironment.Running env) {
        var orderId = "observer-" + UUID.randomUUID();
        try (var observer = new KafkaOrderPlacedEvents(env.kafkaBootstrapServers(), ComponentEnvironment.ORDERS_TOPIC);
             var placement = new KafkaOrderPlacement(env.kafkaBootstrapServers(), ComponentEnvironment.ORDERS_TOPIC)) {
            assertThat(observer.latestEventId(orderId)).isEmpty();

            placement.place(orderId, List.of(new Line("SKU-A", 1)));
            placement.place(orderId, List.of(new Line("SKU-A", 2), new Line("SKU-B", 1)));
            var latest = placement.latestEventId(orderId).orElseThrow();

            await().atMost(Duration.ofSeconds(5)).untilAsserted(() -> {
                assertThat(observer.latestEventId(orderId)).contains(latest);
                assertThat(observer.lines(orderId)).contains(List.of(new Line("SKU-A", 2), new Line("SKU-B", 1)));
            });
            assertThatThrownBy(() -> observer.redeliver(orderId))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("subsystem tier");
        }
    }
}
