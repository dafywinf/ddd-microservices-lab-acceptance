package com.dafywinf.acceptance.specs.inventory;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.Pending;
import com.dafywinf.acceptance.tiers.Subsystem;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * Stock can be looked up one SKU at a time, and an unknown SKU is a 404 with a problem-details code. DRAFT for the
 * owner to approve line by line.
 */
@Epic("Inventory Management")
@Feature("Stock Queries")
@Component("inventory-service")
@Subsystem
@Pending("GET /inventory/{sku}, with 404 SKU_NOT_FOUND for an unknown SKU (inventory-service)")
class StockLookupSpec extends AcceptanceSpec {

    @Test
    @Story("Look up stock by SKU")
    void aSeededSkuCanBeLookedUp() {
        stock.seed("sku: SKU-A", "available: 10");

        stock.confirmLookup("sku: SKU-A", "available: 10", "reserved: 0");
    }

    @Test
    @Story("Look up stock by SKU")
    void theLookupShowsReservedStock() {
        stock.seed("sku: SKU-A", "available: 10");
        orders.place("order: o1", "line: SKU-A x2");
        stock.confirmReserved("order: o1");

        stock.confirmLookup("sku: SKU-A", "available: 8", "reserved: 2");
    }

    @Test
    @Story("Look up stock by SKU")
    void anUnknownSkuIsNotFound() {
        stock.confirmLookupRefused("sku: SKU-Z", "status: 404", "code: SKU_NOT_FOUND");
    }
}
