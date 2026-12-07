package com.dafywinf.acceptance.drivers.http;

import com.dafywinf.acceptance.drivers.OrderApi;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * {@link OrderApi} over order-service's REST endpoints. Steps return the refusal rather than throwing, so specs can
 * assert on it; only {@link #create} throws, because no spec expects it to fail. Unknown JSON fields are ignored.
 */
public final class HttpOrderApi implements OrderApi {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    /** Unreserved URI characters: order IDs (UUIDs, or aliases for orders that were never created) are made of these. */
    private static final Pattern PATH_SAFE = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private final URI baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    /** {@code baseUrl}: order-service's root, for example {@code http://localhost:55013}. */
    public HttpOrderApi(String baseUrl) {
        this.baseUrl = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
    }

    @Override
    public String create() {
        var response = send(post("orders", ""));
        if (response.statusCode() / 100 != 2) {
            throw new IllegalStateException("order-service: create order returned " + response.statusCode()
                    + ": " + response.body());
        }
        var id = JSON.readValue(response.body(), CreateOrderResponse.class).id();
        if (id == null || id.isBlank()) {
            throw new IllegalStateException("order-service: create order returned no id: " + response.body());
        }
        return id;
    }

    @Override
    public Result addLine(String orderId, String sku, int quantity) {
        return result(send(post("orders/" + safe(orderId) + "/lines",
                JSON.writeValueAsString(new AddLineRequest(sku, quantity)))));
    }

    @Override
    public Result place(String orderId) {
        return result(send(post("orders/" + safe(orderId) + "/place", "")));
    }

    @Override
    public Lookup get(String orderId) {
        var response = send(HttpRequest.newBuilder(baseUrl.resolve("orders/" + safe(orderId)))
                .timeout(TIMEOUT)
                .header("Accept", "application/json, application/problem+json")
                .GET()
                .build());
        if (response.statusCode() == 200) {
            var o = JSON.readValue(response.body(), OrderJson.class);
            var lines = o.lines() == null ? List.<OrderPlacement.Line>of()
                    : o.lines().stream().map(l -> new OrderPlacement.Line(l.sku(), l.quantity())).toList();
            return new Found(new OrderView(o.id(), o.status(), lines, o.reasonCode(), o.rejectedSku()));
        }
        return refused(response);
    }

    private HttpRequest post(String path, String json) {
        return HttpRequest.newBuilder(baseUrl.resolve(path))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json, application/problem+json")
                .POST(HttpRequest.BodyPublishers.ofString(json))
                .build();
    }

    private static Result result(HttpResponse<String> response) {
        return response.statusCode() / 100 == 2 ? new Accepted(response.statusCode()) : refused(response);
    }

    private static Refused refused(HttpResponse<String> response) {
        return new Refused(response.statusCode(), Problems.code(response.body()), response.body());
    }

    private static String safe(String orderId) {
        if (!PATH_SAFE.matcher(orderId).matches()) {
            throw new IllegalArgumentException("Order ID \"" + orderId + "\" can't go in a URL path as is");
        }
        return orderId;
    }

    private HttpResponse<String> send(HttpRequest request) {
        try {
            return http.send(request, HttpResponse.BodyHandlers.ofString());
        } catch (IOException e) {
            throw new IllegalStateException(request.method() + " " + request.uri() + " failed", e);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(request.method() + " " + request.uri() + " interrupted", e);
        }
    }

    // The wire format: order-service's OrderController records and Order's fields. reasonCode and rejectedSku (T15,
    // order-service 1.8.0) are null unless the order was rejected
    private record CreateOrderResponse(String id) {}

    private record AddLineRequest(String sku, int quantity) {}

    private record OrderJson(String id, String status, List<LineJson> lines, String reasonCode, String rejectedSku) {}

    private record LineJson(String sku, int quantity) {}
}
