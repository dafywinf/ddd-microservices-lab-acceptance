package com.dafywinf.acceptance.drivers.http;

import com.dafywinf.acceptance.drivers.InventoryApi;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * {@link InventoryApi} over inventory-service's REST endpoints.
 * <p>
 * {@link #level} and {@link #lookUp} both use {@code GET /inventory/{sku}} (inventory-service 1.6.0 onwards): one
 * request, however much data SIT holds. {@link #level} treats 404 {@code SKU_NOT_FOUND} as "not there (yet)".
 * <p>
 * For {@link #seed} and {@link #level}, any other status throws, with the status and body. Unknown JSON fields are ignored, so the
 * service can add fields without breaking the harness.
 */
public final class HttpInventoryApi implements InventoryApi {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final String SKU_NOT_FOUND = "SKU_NOT_FOUND";
    /** Unreserved URI characters: aliased SKUs are always made of these, so no encoding is needed. */
    private static final Pattern PATH_SAFE = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    private final URI baseUrl;
    private final HttpClient http = HttpClient.newBuilder().connectTimeout(TIMEOUT).build();

    /** {@code baseUrl}: inventory-service's root, for example {@code http://localhost:55012}. */
    public HttpInventoryApi(String baseUrl) {
        this.baseUrl = URI.create(baseUrl.endsWith("/") ? baseUrl : baseUrl + "/");
    }

    @Override
    public void seed(String sku, int available) {
        var body = JSON.writeValueAsString(new SeedRequest(sku, available));
        var request = HttpRequest.newBuilder(baseUrl.resolve("inventory/seed"))
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body))
                .build();
        expect(204, send(request), "seed " + sku);
    }

    @Override
    public Optional<StockLevel> level(String sku) {
        return switch (lookUp(sku)) {
            case Found found -> Optional.of(found.level());
            case Refused refused when refused.status() == 404 && SKU_NOT_FOUND.equals(refused.code()) -> Optional.empty();
            case Refused refused -> throw new IllegalStateException("inventory-service: look up " + sku + " returned "
                    + refused.status() + ", expected 200 or 404 " + SKU_NOT_FOUND + ": " + refused.body());
        };
    }

    @Override
    public Lookup lookUp(String sku) {
        if (!PATH_SAFE.matcher(sku).matches()) {
            throw new IllegalArgumentException("SKU \"" + sku + "\" can't go in a URL path as is");
        }
        var request = HttpRequest.newBuilder(baseUrl.resolve("inventory/" + sku))
                .timeout(TIMEOUT)
                .header("Accept", "application/json, application/problem+json")
                .GET()
                .build();
        var response = send(request);
        if (response.statusCode() == 200) {
            var item = JSON.readValue(response.body(), Item.class);
            return new Found(new StockLevel(item.sku(), item.available(), item.reserved()));
        }
        return new Refused(response.statusCode(), problemCode(response.body()), response.body());
    }

    /** The problem-details {@code code}, or null if the body isn't JSON or has none. */
    private static String problemCode(String body) {
        try {
            var code = JSON.readTree(body).get("code");
            return code != null && code.isString() ? code.asString() : null;
        } catch (JacksonException e) {
            return null;
        }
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

    private static void expect(int status, HttpResponse<String> response, String what) {
        if (response.statusCode() != status) {
            throw new IllegalStateException("inventory-service: " + what + " returned " + response.statusCode()
                    + ", expected " + status + ": " + response.body());
        }
    }

    // The wire format: inventory-service's InventoryController.SeedRequest, and StockItem's fields
    private record SeedRequest(String sku, int available) {}

    private record Item(String sku, int available, int reserved) {}
}
