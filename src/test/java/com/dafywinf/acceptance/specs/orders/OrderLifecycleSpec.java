package com.dafywinf.acceptance.specs.orders;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.Pending;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * A placed order follows inventory's answer: confirmed when stock is reserved, rejected (with the reason) when it
 * isn't. At order-service's component tier a fake inventory answers, as each spec scripts it. DRAFT (T13) for the
 * owner to approve line by line.
 */
@Epic("Order Management")
@Feature("Order State Machine")
@Component("order-service")
class OrderLifecycleSpec extends AcceptanceSpec {

    @Test
    @Story("A placed order is confirmed when stock is reserved")
    void aPlacedOrderIsConfirmedWhenStockIsReserved() {
        stock.willReserve("sku: SKU-A", "sku: SKU-B");

        orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");

        orders.confirmStatus("order: o1", "status: CONFIRMED");
    }

    @Test
    @Pending("T15: order-service doesn't store or return the rejection reason and SKU")
    @Story("A rejected order shows why")
    void aRejectedOrderShowsTheReasonAndTheSku() {
        stock.willReserve("sku: SKU-A");
        stock.willReject("sku: SKU-B");

        orders.place("order: o2", "line: SKU-A x1", "line: SKU-B x5");

        orders.confirmStatus("order: o2", "status: REJECTED", "reason: INSUFFICIENT_STOCK", "sku: SKU-B");
    }
}
