package com.dafywinf.acceptance.specs.flows;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Subsystem;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * An order placed through order-service is answered by the real inventory-service: the flow across both services
 * that no component spec covers. Subsystem tier only. DRAFT (T18) for the owner to approve line by line.
 */
@Epic("Order Management")
@Feature("Place Order Flow")
@Subsystem
class PlaceOrderFlowSpec extends AcceptanceSpec {

    @Test
    @Story("An order with stock for every line is confirmed and reserves it")
    void anOrderWithStockForEveryLineIsConfirmed() {
        stock.seed("sku: SKU-A", "available: 10");
        stock.seed("sku: SKU-B", "available: 5");

        orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");

        orders.confirmStatus("order: o1", "status: CONFIRMED");
        stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
        stock.confirmLevel("sku: SKU-B", "available: 4", "reserved: 1");
    }

    @Test
    @Story("An order short of stock is rejected and reserves nothing")
    void anOrderShortOfStockIsRejected() {
        stock.seed("sku: SKU-A", "available: 10");
        stock.seed("sku: SKU-B", "available: 1");

        orders.place("order: o2", "line: SKU-A x1", "line: SKU-B x5");

        orders.confirmStatus("order: o2", "status: REJECTED", "reason: INSUFFICIENT_STOCK", "sku: SKU-B");
        stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
    }

    @Test
    @Story("An order for an unknown SKU is rejected and reserves nothing")
    void anOrderForAnUnknownSkuIsRejected() {
        stock.seed("sku: SKU-A", "available: 10");

        orders.place("order: o3", "line: SKU-A x1", "line: SKU-UNKNOWN x1");

        orders.confirmStatus("order: o3", "status: REJECTED", "reason: UNKNOWN_SKU", "sku: SKU-UNKNOWN");
        stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
    }
}
