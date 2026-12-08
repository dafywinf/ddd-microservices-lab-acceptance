package com.dafywinf.acceptance.specs.inventory;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.Subsystem;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * Reserving stock for a placed order: every line or none. Authored by the owner (T09).
 * <p>
 * All but the redelivery spec run at both tiers. order-service accepts any SKU on a line, so an unknown one reaches
 * inventory-service at the subsystem tier too. Redelivery needs the component tier: a spec can't make order-service
 * publish an event twice.
 */
@Epic("Inventory Management")
@Feature("Stock Reservation Rules")
@Component("inventory-service")
class ReserveStockSpec extends AcceptanceSpec {

    @Test
    @Subsystem
    @Story("Sufficient stock reserves every line")
    void sufficientStockReservesEveryLine() {
        stock.seed("sku: SKU-A", "available: 10");
        stock.seed("sku: SKU-B", "available: 5");

        orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");

        stock.confirmReserved("order: o1");
        stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
        stock.confirmLevel("sku: SKU-B", "available: 4", "reserved: 1");
    }

    @Test
    @Subsystem
    @Story("Any short line reserves nothing")
    void anyShortLineReservesNothing() {
        stock.seed("sku: SKU-A", "available: 10");
        stock.seed("sku: SKU-B", "available: 1");

        orders.place("order: o2", "line: SKU-A x3", "line: SKU-B x5");

        stock.confirmReservationFailed("order: o2");
        stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
        stock.confirmLevel("sku: SKU-B", "available: 1", "reserved: 0");
    }

    @Test
    @Subsystem
    @Story("An unknown SKU fails reservation")
    void anUnknownSkuFailsReservation() {
        stock.seed("sku: SKU-A", "available: 10");

        orders.place("order: o3", "line: SKU-A x1", "line: SKU-UNKNOWN x1");

        stock.confirmReservationFailed("order: o3");
        stock.confirmLevel("sku: SKU-A", "available: 10", "reserved: 0");
    }

    @Test
    @Story("A duplicate OrderPlaced reserves once")
    void aDuplicateOrderPlacedReservesOnce() {
        stock.seed("sku: SKU-A", "available: 10");
        orders.place("order: o4", "line: SKU-A x2");
        stock.confirmReserved("order: o4");

        orders.redeliver("order: o4");

        stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
    }
}
