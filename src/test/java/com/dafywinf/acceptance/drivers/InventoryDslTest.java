package com.dafywinf.acceptance.drivers;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * The inventory DSL and its component-tier drivers against the real inventory-service image: REST seeding and
 * reading, {@code OrderPlaced} on {@code orders.v1}, and both replies on {@code inventory.v1}. A harness test, not a
 * spec: it proves the drivers speak the service's wire format. The owner's inventory specs arrive in T09
 * (under {@code specs/}); once they cover these paths this can go.
 */
@Epic("Acceptance Harness")
@Feature("Drivers")
@Component("inventory-service")
class InventoryDslTest extends AcceptanceSpec {

    @Test
    @Story("The component-tier drivers talk to inventory-service")
    void aPlacedOrderIsReservedAndTheLevelsMove() {
        stock.seed("sku: SKU-A", "available: 10");
        stock.seed("sku: SKU-B", "available: 5");

        orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");

        stock.confirmReserved("order: o1");
        stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
        stock.confirmLevel("sku: SKU-B", "available: 4", "reserved: 1");
    }

    @Test
    @Story("The component-tier drivers talk to inventory-service")
    void anOrderForAnUnknownSkuFailsReservation() {
        stock.seed("sku: SKU-A", "available: 10");

        orders.place("order: o1", "line: SKU-A x1", "line: SKU-NONE x1");

        stock.confirmReservationFailed("order: o1");
        // Checked after the failure reply, which inventory-service sends only once it has handled the order, so
        // this isn't just reading back the seed
        stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
    }
}
