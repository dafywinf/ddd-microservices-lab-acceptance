package com.dafywinf.acceptance.drivers;

import java.util.List;

/**
 * order-service's REST API, step by step: {@code POST /orders}, {@code POST /orders/{id}/lines},
 * {@code POST /orders/{id}/place} and {@code GET /orders/{id}}. The same at order-service's component tier and the
 * subsystem tier; only the base URL differs.
 * <p>
 * Steps that a spec may expect to be refused return the refusal (status and RFC 9457 problem-details {@code code})
 * instead of throwing, because specs assert on it. Names here are the system's names.
 */
public interface OrderApi {

    /** Creates a draft order and returns its ID. Anything but success throws: no spec expects creation to fail. */
    String create();

    Result addLine(String orderId, String sku, int quantity);

    Result place(String orderId);

    Lookup get(String orderId);

    sealed interface Result permits Accepted, Refused {
    }

    sealed interface Lookup permits Found, Refused {
    }

    /** A 2xx answer to a step. */
    record Accepted(int status) implements Result {}

    /** 200 from {@code GET /orders/{id}}. */
    record Found(OrderView order) implements Lookup {}

    /**
     * Any non-2xx answer. {@code code} is the problem-details {@code code} property, or null when the body has none;
     * {@code body} is for failure messages only, never asserted on.
     */
    record Refused(int status, String code, String body) implements Result, Lookup {}

    /**
     * An order as {@code GET /orders/{id}} shows it. {@code reasonCode} and {@code rejectedSku} say why a REJECTED
     * order was rejected (T15); null when the service doesn't return them.
     */
    record OrderView(String id, String status, List<OrderPlacement.Line> lines, String reasonCode, String rejectedSku) {}
}
