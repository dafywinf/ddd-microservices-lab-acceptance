package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import io.qameta.allure.Epic;
import io.qameta.allure.Feature;
import io.qameta.allure.Story;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The Kafka payloads match what the services exchange today (their {@code Events} records, serialised by Spring's
 * Jackson 3 mapper). {@code ReserveStockSpec} proves the same against the real inventory-service image.
 */
@Epic("Acceptance Harness")
@Feature("Drivers")
class WireTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    @Test
    @Story("Kafka messages use the services' wire format")
    void orderPlacedHasTheFieldsOrderServicePublishes() {
        var json = JSON.readTree(Wire.orderPlaced("o1-1a2b3c4d", List.of(
                new OrderPlacement.Line("SKU-A-1a2b3c4d", 2),
                new OrderPlacement.Line("SKU-B-1a2b3c4d", 1))));

        assertThat(json.propertyNames()).containsExactly("eventId", "occurredAt", "orderId", "items");
        assertThat(UUID.fromString(json.get("eventId").asString())).isNotNull();
        assertThat(Instant.parse(json.get("occurredAt").asString())).isBeforeOrEqualTo(Instant.now());
        assertThat(json.get("orderId").asString()).isEqualTo("o1-1a2b3c4d");
        assertThat(json.get("items").size()).isEqualTo(2);
        assertThat(json.get("items").get(0).propertyNames()).containsExactly("sku", "quantity");
        assertThat(json.get("items").get(0).get("sku").asString()).isEqualTo("SKU-A-1a2b3c4d");
        assertThat(json.get("items").get(0).get("quantity").isInt()).isTrue();
        assertThat(json.get("items").get(0).get("quantity").asInt()).isEqualTo(2);
    }

    @Test
    @Story("Kafka messages use the services' wire format")
    void everyOrderPlacedIsANewEvent() {
        var first = JSON.readTree(Wire.orderPlaced("o1", List.of())).get("eventId").asString();
        var second = JSON.readTree(Wire.orderPlaced("o1", List.of())).get("eventId").asString();

        assertThat(first).isNotEqualTo(second);
    }

    @Test
    @Story("Kafka messages use the services' wire format")
    void inventoryEventsAreReadByTheirTypeHeader() {
        assertThat(Wire.inventoryEvent("o1", "StockReserved",
                "{\"eventId\":\"e1\",\"occurredAt\":\"2026-12-05T12:00:00.123456Z\",\"orderId\":\"o1\"}"))
                .isEqualTo(new InventoryEvents.StockReserved("o1"));
        assertThat(Wire.inventoryEvent("o2", "StockReservationFailed",
                "{\"eventId\":\"e2\",\"occurredAt\":\"2026-12-05T12:00:00Z\",\"orderId\":\"o2\",\"reason\":\"unknown sku=X\"}"))
                .isEqualTo(new InventoryEvents.StockReservationFailed("o2", "unknown sku=X"));
    }

    @Test
    @Story("Kafka messages use the services' wire format")
    void fieldsAServiceAddsLaterAreIgnored() {
        assertThat(Wire.inventoryEvent("o2", "StockReservationFailed",
                "{\"eventId\":\"e2\",\"orderId\":\"o2\",\"reason\":\"r\",\"reasonCode\":\"UNKNOWN_SKU\",\"sku\":\"X\"}"))
                .isEqualTo(new InventoryEvents.StockReservationFailed("o2", "r"));
    }

    @Test
    @Story("Kafka messages use the services' wire format")
    void theFakeInventoryRepliesAsInventoryServiceDoes() {
        var reserved = JSON.readTree(Wire.stockReserved("o1", "e1"));
        assertThat(reserved.propertyNames()).contains("eventId", "occurredAt", "orderId", "causationId");
        assertThat(reserved.get("orderId").asString()).isEqualTo("o1");
        assertThat(reserved.get("causationId").asString()).isEqualTo("e1");

        var failed = JSON.readTree(Wire.stockReservationFailed("o2", "INSUFFICIENT_STOCK", "SKU-B", "e2"));
        assertThat(failed.propertyNames())
                .contains("eventId", "occurredAt", "orderId", "reason", "reasonCode", "sku", "causationId");
        assertThat(failed.get("causationId").asString()).isEqualTo("e2");
        assertThat(failed.get("reason").asString()).isEqualTo("insufficient stock for sku=SKU-B");
        assertThat(failed.get("reasonCode").asString()).isEqualTo("INSUFFICIENT_STOCK");
        assertThat(failed.get("sku").asString()).isEqualTo("SKU-B");
    }

    @Test
    @Story("Kafka messages use the services' wire format")
    void aCausationIdIsReadWhenTheServiceSendsOne() {
        assertThat(Wire.inventoryEvent("o1", "StockReserved", "{\"orderId\":\"o1\",\"causationId\":\"e9\"}"))
                .isEqualTo(new InventoryEvents.StockReserved("o1", "e9"));
    }

    @Test
    @Story("Unreadable records are kept, not dropped")
    void anUnreadableRecordIsKeptAsUnrecognised() {
        assertThat(Wire.inventoryEvent("o1", "StockReserved", "{not json"))
                .isEqualTo(new InventoryEvents.Unrecognised("o1", "StockReserved", "{not json"));
        assertThat(Wire.inventoryEvent("o1", "StockReserved", "{\"eventId\":\"e1\"}"))
                .isEqualTo(new InventoryEvents.Unrecognised("o1", "StockReserved", "{\"eventId\":\"e1\"}"));
        assertThat(Wire.inventoryEvent("o1", "StockReleased", "{}"))
                .isEqualTo(new InventoryEvents.Unrecognised("o1", "StockReleased", "{}"));
        assertThat(Wire.inventoryEvent("o1", null, "{}"))
                .isEqualTo(new InventoryEvents.Unrecognised("o1", null, "{}"));
    }
}
