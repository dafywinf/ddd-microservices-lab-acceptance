package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.drivers.http.HttpInventoryApi;
import com.dafywinf.acceptance.drivers.http.HttpOrderApi;
import com.dafywinf.acceptance.drivers.http.RestOrderPlacement;
import com.dafywinf.acceptance.drivers.kafka.KafkaInventoryEvents;
import com.dafywinf.acceptance.drivers.kafka.KafkaOrderPlacedEvents;
import com.dafywinf.acceptance.drivers.kafka.ObservedInventory;
import com.dafywinf.acceptance.tiers.Subsystem;
import com.dafywinf.acceptance.tiers.TierCondition;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.platform.commons.support.AnnotationSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.UnaryOperator;

/**
 * The subsystem tier: both services already running, with their real Mongo and Redpanda, reached by address. Nothing
 * is started here. In SIT the addresses are the services' cluster DNS names (the runner image runs as a Job in the
 * namespace); for the local stack ({@code stack/compose.yml}) they're localhost ports.
 * <p>
 * Each address is read from a system property, else an environment variable, else the default of the environment
 * {@code sut.env} names: {@code sit} (default) or {@code local}.
 * <table>
 *   <caption>Addresses</caption>
 *   <tr><th>System property</th><th>Environment variable</th><th>sit</th><th>local</th></tr>
 *   <tr><td>{@code sut.order-service.url}</td><td>{@code SUT_ORDER_SERVICE_URL}</td>
 *       <td>{@code http://order-service:8081}</td><td>{@code http://localhost:8081}</td></tr>
 *   <tr><td>{@code sut.inventory-service.url}</td><td>{@code SUT_INVENTORY_SERVICE_URL}</td>
 *       <td>{@code http://inventory-service:8082}</td><td>{@code http://localhost:8082}</td></tr>
 *   <tr><td>{@code sut.kafka.bootstrap-servers}</td><td>{@code SUT_KAFKA_BOOTSTRAP_SERVERS}</td>
 *       <td>{@code redpanda-0.redpanda:9092}</td><td>{@code localhost:19092}</td></tr>
 * </table>
 * <p>
 * Connected once per run, on the first {@code @Subsystem} test at {@code sut.tier=subsystem}, and kept in JUnit's root
 * store. It first waits (up to {@link #READY_TIMEOUT}) for both services' {@code /actuator/health} to answer 200, since
 * in SIT the Job can start while a rollout settles, and locally the stack may still be starting. Then the observers
 * start, before any spec places an order. Aliasing keeps specs apart from each other and from anything else in SIT.
 * <p>
 * Registered on {@code AcceptanceSpec}: before each subsystem test it connects the spec's DSL to the drivers.
 */
public final class SitEnvironment implements BeforeEachCallback {

    public static final String ENV = "sut.env";
    static final Duration READY_TIMEOUT = Duration.ofMinutes(2);

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(SitEnvironment.class);

    /** Where the services and the broker are. */
    public record Endpoints(String orderServiceUrl, String inventoryServiceUrl, String kafkaBootstrapServers) {

        private static final Map<String, Endpoints> DEFAULTS = Map.of(
                "sit", new Endpoints("http://order-service:8081", "http://inventory-service:8082",
                        "redpanda-0.redpanda:9092"),
                "local", new Endpoints("http://localhost:8081", "http://localhost:8082", "localhost:19092"));

        /**
         * Resolves each address from {@code property} (system properties or JUnit configuration), else {@code env},
         * else the defaults of the environment {@code sut.env} names.
         */
        static Endpoints resolve(UnaryOperator<String> property, UnaryOperator<String> env) {
            var name = Optional.ofNullable(property.apply(ENV)).filter(s -> !s.isBlank()).orElse("sit");
            var defaults = DEFAULTS.get(name);
            if (defaults == null) {
                throw new IllegalStateException(ENV + " must be one of " + DEFAULTS.keySet() + ", not '" + name + "'");
            }
            return new Endpoints(
                    pick(property, env, "sut.order-service.url", "SUT_ORDER_SERVICE_URL", defaults.orderServiceUrl),
                    pick(property, env, "sut.inventory-service.url", "SUT_INVENTORY_SERVICE_URL", defaults.inventoryServiceUrl),
                    pick(property, env, "sut.kafka.bootstrap-servers", "SUT_KAFKA_BOOTSTRAP_SERVERS",
                            defaults.kafkaBootstrapServers));
        }

        private static String pick(UnaryOperator<String> property, UnaryOperator<String> env, String key,
                                   String variable, String fallback) {
            return Optional.ofNullable(property.apply(key)).filter(s -> !s.isBlank())
                    .or(() -> Optional.ofNullable(env.apply(variable)).filter(s -> !s.isBlank()))
                    .map(String::strip)
                    .orElse(fallback);
        }
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        if (!runsHere(context)) {
            return;
        }
        var connected = context.getRoot().getStore(NAMESPACE).computeIfAbsent(Connected.class,
                key -> Connected.connect(Endpoints.resolve(
                        k -> context.getConfigurationParameter(k).orElse(null), System::getenv)),
                Connected.class);
        context.getTestInstance()
                .filter(AcceptanceSpec.class::isInstance)
                .map(AcceptanceSpec.class::cast)
                .ifPresent(spec -> spec.connect(connected.drivers()));
    }

    /** A {@link Subsystem} test (on the method or its class) in a subsystem-tier run. */
    private static boolean runsHere(ExtensionContext context) {
        var tier = context.getConfigurationParameter(TierCondition.TIER).map(String::strip).orElse("");
        if (!tier.equals("subsystem")) {
            return false;
        }
        return AnnotationSupport.findAnnotation(context.getTestMethod(), Subsystem.class)
                .or(() -> AnnotationSupport.findAnnotation(context.getTestClass(), Subsystem.class))
                .isPresent();
    }

    /** The drivers for one run, connected to the running services. Closed by JUnit at the end of the run. */
    static final class Connected implements AutoCloseable {

        private static final Logger log = LoggerFactory.getLogger(SitEnvironment.class);

        private final List<AutoCloseable> closeables = new ArrayList<>();
        private Drivers drivers;

        static Connected connect(Endpoints endpoints) {
            log.info("Connecting the subsystem tier to {}", endpoints);
            awaitHealthy("order-service", endpoints.orderServiceUrl());
            awaitHealthy("inventory-service", endpoints.inventoryServiceUrl());
            var connected = new Connected();
            try {
                // Both observers start before any spec places an order, so they see every event after this point
                var placed = connected.track(new KafkaOrderPlacedEvents(endpoints.kafkaBootstrapServers(),
                        ComponentEnvironment.ORDERS_TOPIC));
                var replies = connected.track(new KafkaInventoryEvents(endpoints.kafkaBootstrapServers(),
                        ComponentEnvironment.INVENTORY_TOPIC));
                var orders = new HttpOrderApi(endpoints.orderServiceUrl());
                connected.drivers = Drivers.forTier("the subsystem tier")
                        .with(new HttpInventoryApi(endpoints.inventoryServiceUrl()))
                        .with(orders)
                        .with(new RestOrderPlacement(orders))
                        .with(placed)
                        .with(replies)
                        .with(new ObservedInventory(placed::lines));
            } catch (RuntimeException e) {
                connected.close();
                throw e;
            }
            return connected;
        }

        Drivers drivers() {
            return drivers;
        }

        private <T extends AutoCloseable> T track(T closeable) {
            closeables.add(closeable);
            return closeable;
        }

        private static void awaitHealthy(String service, String baseUrl) {
            var client = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
            var request = HttpRequest.newBuilder(URI.create(baseUrl + "/actuator/health"))
                    .timeout(Duration.ofSeconds(5))
                    .build();
            var deadline = Instant.now().plus(READY_TIMEOUT);
            String last = "no answer";
            while (Instant.now().isBefore(deadline)) {
                try {
                    var response = client.send(request, HttpResponse.BodyHandlers.ofString());
                    if (response.statusCode() == 200) {
                        log.info("{} is healthy at {}", service, baseUrl);
                        return;
                    }
                    last = response.statusCode() + " " + response.body();
                } catch (IOException e) {
                    last = e.toString();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted waiting for " + service, e);
                }
                try {
                    Thread.sleep(Duration.ofSeconds(1));
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Interrupted waiting for " + service, e);
                }
            }
            throw new IllegalStateException(service + " at " + baseUrl + " wasn't healthy within " + READY_TIMEOUT
                    + " (last: " + last + "). Check the address (" + ENV + ", or the SUT_* variables) and that it's running");
        }

        @Override
        public void close() {
            for (var closeable : closeables.reversed()) {
                try {
                    closeable.close();
                } catch (Exception e) {
                    log.warn("Could not close {}", closeable, e);
                }
            }
        }
    }
}
