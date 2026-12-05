package com.dafywinf.acceptance.specs.inventory;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.Pending;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * Each reply names the {@code OrderPlaced} it answers, so a consumer (or a spec) can tell a reply to this placement
 * from a reply to an earlier delivery. Component tier only: the harness publishes the event, so it knows its ID.
 * DRAFT (dafywinf/ddd-microservices-lab#46) for the owner to approve line by line.
 */
@Epic("Inventory Management")
@Feature("Kafka Event Pipeline")
@Component("inventory-service")
@Pending("#46: inventory-service's replies don't carry causationId")
class ReplyCorrelationSpec extends AcceptanceSpec {

    @Test
    @Story("A reply names the placement it answers")
    void aReplyNamesThePlacementItAnswers() {
        stock.seed("sku: SKU-A", "available: 10");

        orders.place("order: o1", "line: SKU-A x1");

        stock.confirmReplyNamesPlacement("order: o1");
    }
}
