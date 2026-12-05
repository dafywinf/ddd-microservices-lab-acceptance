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
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * {@link InventoryApi} over inventory-service's REST endpoints.
 * <p>
 * inventory-service has no lookup by SKU, so {@link #level} pages through {@code GET /inventory} (sorted by SKU,
 * 100 a page, the service's maximum) until it finds the SKU or runs out of pages. That's one or two requests in a
 * fresh component environment; in SIT, where spec data accumulates, it grows with the data. If it gets slow, the fix
 * is a {@code GET /inventory/{sku}} endpoint in the service, not a cache here.
 * <p>
 * Any status other than the one expected throws, with the status and body. Unknown JSON fields are ignored, so the
 * service can add fields without breaking the harness.
 */
public final class HttpInventoryApi implements InventoryApi {

    private static final Duration TIMEOUT = Duration.ofSeconds(5);
    private static final int PAGE_SIZE = 100;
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
        for (int page = 0; ; page++) {
            var request = HttpRequest.newBuilder(baseUrl.resolve("inventory?page=" + page + "&size=" + PAGE_SIZE))
                    .timeout(TIMEOUT)
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            var response = send(request);
            expect(200, response, "list inventory page " + page);
            var result = JSON.readValue(response.body(), InventoryPage.class);
            var found = result.items().stream().filter(item -> sku.equals(item.sku())).findFirst();
            if (found.isPresent()) {
                var item = found.get();
                return Optional.of(new StockLevel(item.sku(), item.available(), item.reserved()));
            }
            if (page + 1 >= result.totalPages()) {
                return Optional.empty();
            }
        }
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

    // The wire format: inventory-service's InventoryController.SeedRequest and InventoryPage, and StockItem's fields
    private record SeedRequest(String sku, int available) {}

    private record InventoryPage(List<Item> items, int page, int size, long totalElements, int totalPages) {}

    private record Item(String sku, int available, int reserved) {}
}
