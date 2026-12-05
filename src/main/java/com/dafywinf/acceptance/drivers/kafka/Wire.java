package com.dafywinf.acceptance.drivers.kafka;

import com.dafywinf.acceptance.drivers.InventoryEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * The Kafka wire format the services use today, written out here rather than imported: the harness tests images, so
 * it never compiles against service code. Mirrors {@code com.dafywinf.{order,inventory}.events.Events} and the
 * outbox publishers:
 * <ul>
 *   <li>value: the event as JSON; {@code occurredAt} an ISO-8601 instant;</li>
 *   <li>key: the order ID (the outbox's aggregate ID);</li>
 *   <li>header {@code type}: the event's simple name, for example {@code OrderPlaced}.</li>
 * </ul>
 * When T15 adds {@code reasonCode} and {@code sku} to {@code StockReservationFailed}, they're read here.
 */
final class Wire {

    static final String TYPE_HEADER = "type";
    static final String ORDER_PLACED = "OrderPlaced";
    static final String STOCK_RESERVED = "StockReserved";
    static final String STOCK_RESERVATION_FAILED = "StockReservationFailed";

    /** Unknown fields are ignored, so a service can add fields without breaking the harness. */
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private Wire() {
    }

    record OrderPlaced(String eventId, String occurredAt, String orderId, List<LineItem> items) {
        record LineItem(String sku, int quantity) {}
    }

    /** {@code causationId}: not sent yet (dafywinf/ddd-microservices-lab#46); null until it is. */
    record StockReserved(String eventId, String occurredAt, String orderId, String causationId) {}

    /** {@code reasonCode} and {@code sku}: T15; {@code causationId}: #46. Each null until the service sends it. */
    record StockReservationFailed(String eventId, String occurredAt, String orderId, String reason,
                                  String reasonCode, String sku, String causationId) {}

    /** A new {@code OrderPlaced}: a fresh event ID, so every call is a new event, not a redelivery. */
    static OrderPlaced newOrderPlaced(String orderId, List<OrderPlacement.Line> lines) {
        var items = lines.stream().map(l -> new OrderPlaced.LineItem(l.sku(), l.quantity())).toList();
        return new OrderPlaced(UUID.randomUUID().toString(), Instant.now().toString(), orderId, items);
    }

    /** A new {@code OrderPlaced} as JSON. */
    static String orderPlaced(String orderId, List<OrderPlacement.Line> lines) {
        return json(newOrderPlaced(orderId, lines));
    }

    static String json(Object event) {
        return JSON.writeValueAsString(event);
    }

    /** Reads an {@code orders.v1} payload; throws {@code JacksonException} if it doesn't parse. */
    static OrderPlaced readOrderPlaced(String payload) {
        return JSON.readValue(payload, OrderPlaced.class);
    }

    /** {@code StockReserved} as the fake inventory sends it. */
    static String stockReserved(String orderId) {
        return json(new StockReserved(UUID.randomUUID().toString(), Instant.now().toString(), orderId, null));
    }

    /**
     * {@code StockReservationFailed} as the fake inventory sends it: today's free-text {@code reason}, as
     * inventory-service writes it, plus T15's {@code reasonCode} and {@code sku}. order-service ignores fields it
     * doesn't know, so the fake is ready for T15 without breaking older images.
     */
    static String stockReservationFailed(String orderId, String reasonCode, String sku) {
        return json(new StockReservationFailed(UUID.randomUUID().toString(), Instant.now().toString(), orderId,
                "insufficient stock for sku=" + sku, reasonCode, sku, null));
    }

    /** One {@code inventory.v1} record as an event; anything unreadable becomes {@link InventoryEvents.Unrecognised}. */
    static InventoryEvents.Event inventoryEvent(String key, String type, String payload) {
        try {
            return switch (type == null ? "" : type) {
                case STOCK_RESERVED -> {
                    var e = JSON.readValue(payload, StockReserved.class);
                    yield new InventoryEvents.StockReserved(required(e.orderId()), e.causationId());
                }
                case STOCK_RESERVATION_FAILED -> {
                    var e = JSON.readValue(payload, StockReservationFailed.class);
                    yield new InventoryEvents.StockReservationFailed(required(e.orderId()), e.reason(), e.causationId());
                }
                default -> new InventoryEvents.Unrecognised(key, type, payload);
            };
        } catch (JacksonException | IllegalArgumentException e) {
            return new InventoryEvents.Unrecognised(key, type, payload);
        }
    }

    private static String required(String orderId) {
        if (orderId == null || orderId.isBlank()) {
            throw new IllegalArgumentException("no orderId");
        }
        return orderId;
    }
}
