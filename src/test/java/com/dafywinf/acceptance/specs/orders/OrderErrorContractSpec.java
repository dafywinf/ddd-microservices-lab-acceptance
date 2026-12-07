package com.dafywinf.acceptance.specs.orders;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.Subsystem;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;

/**
 * order-service refuses bad requests with RFC 9457 problem details and a stable code (design: error contract). Specs
 * assert the status and code, never the detail text. DRAFT (T13) for the owner to approve line by line.
 * <p>
 * All but the placed-order spec also run at the subsystem tier. That one scripts the fake inventory
 * ({@code stock.willReserve}) to get an order placed, and there's no fake where the real inventory-service answers.
 */
@Epic("Order Management")
@Feature("Error Contract")
@Component("order-service")
class OrderErrorContractSpec extends AcceptanceSpec {

    @Test
    @Subsystem
    @Story("Placing an empty order is refused")
    void placingAnEmptyOrderIsRefused() {
        orders.create("order: o1");

        orders.tryPlace("order: o1");

        orders.confirmRefused("status: 422", "code: ORDER_EMPTY");
    }

    @Test
    @Story("Lines can't be added to a placed order")
    void aLineCannotBeAddedToAPlacedOrder() {
        stock.willReserve("sku: SKU-A", "sku: SKU-B");
        orders.place("order: o1", "line: SKU-A x1");

        orders.tryAddLine("order: o1", "line: SKU-B x1");

        orders.confirmRefused("status: 409", "code: ORDER_NOT_DRAFT");
    }

    @Test
    @Subsystem
    @Story("An unknown order is not found")
    void anUnknownOrderIsNotFound() {
        orders.tryLookUp("order: o9");

        orders.confirmRefused("status: 404", "code: ORDER_NOT_FOUND");
    }

    @Test
    @Subsystem
    @Story("An invalid line is refused")
    void aLineWithNoQuantityIsRefused() {
        orders.create("order: o1");

        orders.tryAddLine("order: o1", "line: SKU-A x0");

        orders.confirmRefused("status: 400", "code: VALIDATION_FAILED");
    }
}
