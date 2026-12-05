package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.drivers.OrderPlacedEvents;
import com.dafywinf.acceptance.drivers.OrderPlacement;
import com.dafywinf.acceptance.drivers.http.HttpInventoryApi;
import com.dafywinf.acceptance.drivers.http.HttpOrderApi;
import com.dafywinf.acceptance.drivers.http.RestOrderPlacement;
import com.dafywinf.acceptance.drivers.kafka.KafkaInventoryEvents;
import com.dafywinf.acceptance.drivers.kafka.KafkaInventoryFake;
import com.dafywinf.acceptance.drivers.kafka.KafkaOrderPlacement;
import com.dafywinf.acceptance.tiers.Component;
import com.dafywinf.acceptance.tiers.TierCondition;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.NewTopic;
import org.junit.jupiter.api.extension.BeforeEachCallback;
import org.junit.jupiter.api.extension.ExtensionContext;
import org.junit.jupiter.api.extension.ParameterContext;
import org.junit.jupiter.api.extension.ParameterResolutionException;
import org.junit.jupiter.api.extension.ParameterResolver;
import org.junit.platform.commons.support.AnnotationSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.containers.Network;
import org.testcontainers.containers.output.Slf4jLogConsumer;
import org.testcontainers.containers.wait.strategy.Wait;
import org.testcontainers.lifecycle.Startables;
import org.testcontainers.mongodb.MongoDBContainer;
import org.testcontainers.redpanda.RedpandaContainer;
import org.testcontainers.utility.DockerImageName;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The component tier: one service's image with a real Mongo and Redpanda, all on one Docker network, and fakes or
 * the harness standing in for its neighbour.
 * <ul>
 *   <li>inventory-service: the harness publishes {@code OrderPlaced} in place of order-service and observes the
 *       replies;</li>
 *   <li>order-service: a fake inventory answers {@code OrderPlaced} as the spec scripts it.</li>
 * </ul>
 * Each service gets its own environment, with its own Mongo and Redpanda: on a shared broker the real
 * inventory-service would answer order-service's orders too, racing the fake.
 * <p>
 * Environments are singletons per service. Each starts on the first test that needs it and lives in JUnit's root
 * store, so every spec class in the run shares it, and JUnit closes it when the run ends. Aliasing makes the sharing
 * safe. Nothing starts for a test that doesn't run at the component tier.
 * <p>
 * A test's service is the one its {@link Component} names, narrowed by {@code -Dsut.service}. The image tag comes
 * from {@code -Dsut.version} (for example {@code sha-1a2b3c4} in service CI), which needs {@code -Dsut.service} to
 * say whose tag it is; without it each service runs its latest release, pinned in {@link TestImages}.
 * <p>
 * Topics are created up front with the Kafka AdminClient, as SIT's {@code redpanda-create-topics} job does.
 * Testcontainers runs Redpanda in dev-container mode, which auto-creates topics, so auto-creation is switched off
 * first: a topic the harness forgot to create is missing here just as it would be in SIT. A service is ready when
 * {@code /actuator/health} answers 200. "Once per run" means once per test JVM; the pom pins surefire to one fork.
 * <p>
 * Registered on {@code AcceptanceSpec}. Before each component test it connects the spec's DSL to the environment's
 * {@link Drivers}. A harness test can also get the environment by declaring a {@link Running} parameter.
 */
public final class ComponentEnvironment implements BeforeEachCallback, ParameterResolver {

    /** The service image tag; empty means the latest release in {@link TestImages}. Needs {@code sut.service}. */
    public static final String VERSION = "sut.version";
    static final String SERVICE = "sut.service";

    public static final String ORDERS_TOPIC = "orders.v1";
    public static final String INVENTORY_TOPIC = "inventory.v1";

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(ComponentEnvironment.class);
    private static final Map<Service, AtomicInteger> STARTS = new ConcurrentHashMap<>();

    /** The services this tier can run, with what each needs. */
    public enum Service {
        INVENTORY("inventory-service", TestImages.INVENTORY_SERVICE, 8082, "inventory_db"),
        ORDER("order-service", TestImages.ORDER_SERVICE, 8081, "orders");

        private final String id;
        private final DockerImageName release;
        private final int port;
        private final String database;

        Service(String id, DockerImageName release, int port, String database) {
            this.id = id;
            this.release = release;
            this.port = port;
            this.database = database;
        }

        public String id() {
            return id;
        }

        /** The image this run uses: the release pinned in {@link TestImages}, or {@code version}'s tag. */
        DockerImageName image(String version) {
            return version.isBlank() ? release : release.withTag(version);
        }

        static Optional<Service> byId(String id) {
            return Arrays.stream(values()).filter(s -> s.id.equals(id)).findFirst();
        }
    }

    @Override
    public void beforeEach(ExtensionContext context) {
        serviceUnderTest(context).ifPresent(service -> {
            var running = running(context, service);
            context.getTestInstance()
                    .filter(AcceptanceSpec.class::isInstance)
                    .map(AcceptanceSpec.class::cast)
                    .ifPresent(spec -> spec.connect(running.drivers()));
        });
    }

    @Override
    public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
        return parameter.getParameter().getType() == Running.class;
    }

    @Override
    public Running resolveParameter(ParameterContext parameter, ExtensionContext context) {
        return serviceUnderTest(context)
                .map(service -> running(context, service))
                .orElseThrow(() -> new ParameterResolutionException(
                        "The component environment is only for @Component tests at " + TierCondition.TIER + "=component"));
    }

    /** How many times {@code service}'s environment has started in this JVM: once per run, or 0 if never needed. */
    public static int starts(Service service) {
        return STARTS.getOrDefault(service, new AtomicInteger()).get();
    }

    private static Running running(ExtensionContext context, Service service) {
        var version = parameter(context, VERSION);
        var selected = parameter(context, SERVICE);
        if (!version.isBlank() && selected.isBlank()) {
            throw new IllegalStateException(VERSION + "=" + version + " is one service's image tag: set " + SERVICE
                    + " to say which service it's for");
        }
        var image = service.image(service.id().equals(selected) ? version : "");
        return context.getRoot().getStore(NAMESPACE)
                .computeIfAbsent(service, key -> Running.start(service, image), Running.class);
    }

    /**
     * The service this test runs against at the component tier: the one its {@link Component} names, narrowed by
     * {@code sut.service}. Empty when the test doesn't run at the component tier. A test naming several services
     * needs {@code sut.service} to pick one.
     */
    private static Optional<Service> serviceUnderTest(ExtensionContext context) {
        var tier = parameter(context, TierCondition.TIER);
        if (!tier.isBlank() && !tier.equals("component")) {
            return Optional.empty();
        }
        var component = AnnotationSupport.findAnnotation(context.getTestMethod(), Component.class)
                .or(() -> AnnotationSupport.findAnnotation(context.getTestClass(), Component.class));
        if (component.isEmpty()) {
            return Optional.empty();
        }
        var selected = parameter(context, SERVICE);
        var candidates = Arrays.stream(component.get().value())
                .filter(id -> selected.isBlank() || id.equals(selected))
                .toList();
        if (candidates.size() > 1) {
            throw new IllegalStateException("This test names several services " + candidates + ": set " + SERVICE
                    + " to pick the one to run it against");
        }
        return candidates.stream().findFirst().map(id -> Service.byId(id).orElseThrow(
                () -> new IllegalStateException("No component environment for '" + id + "'; known: "
                        + Arrays.stream(Service.values()).map(Service::id).toList())));
    }

    private static String parameter(ExtensionContext context, String key) {
        return context.getConfigurationParameter(key).map(String::strip).orElse("");
    }

    /** One service's started containers and drivers. Closed by JUnit at the end of the run (Ryuk cleans up if the JVM dies first). */
    public static final class Running implements AutoCloseable {

        private static final Logger log = LoggerFactory.getLogger(ComponentEnvironment.class);
        private static final String REDPANDA_INTERNAL = "redpanda:19092";

        private final Service service;
        private final Network network;
        private final MongoDBContainer mongo;
        private final RedpandaContainer redpanda;
        private final GenericContainer<?> container;
        private final List<AutoCloseable> drivers = new ArrayList<>();
        private Drivers dsl;

        private Running(Service service, DockerImageName image) {
            this.service = service;
            network = Network.newNetwork();
            mongo = new MongoDBContainer(TestImages.MONGO)
                    .withReplicaSet()
                    .withNetwork(network)
                    .withNetworkAliases("mongo");
            redpanda = new RedpandaContainer(TestImages.REDPANDA)
                    .withNetwork(network)
                    .withNetworkAliases("redpanda")
                    .withListener(REDPANDA_INTERNAL);
            container = new GenericContainer<>(image)
                    .withNetwork(network)
                    .withNetworkAliases(service.id())
                    // directConnection: the replica set's member address is only resolvable inside the Mongo container
                    .withEnv("SPRING_MONGODB_URI", "mongodb://mongo:27017/" + service.database + "?directConnection=true")
                    .withEnv("SPRING_KAFKA_BOOTSTRAP_SERVERS", REDPANDA_INTERNAL)
                    .withExposedPorts(service.port)
                    .waitingFor(Wait.forHttp("/actuator/health")
                            .forPort(service.port)
                            .forStatusCode(200)
                            .withStartupTimeout(Duration.ofMinutes(2)))
                    // Shown in the build log to diagnose a failed start-up; specs never read it
                    .withLogConsumer(new Slf4jLogConsumer(LoggerFactory.getLogger(service.id())).withSeparateOutputStreams());
        }

        static Running start(Service service, DockerImageName image) {
            log.info("Starting the {} component environment with {}", service.id(), image.asCanonicalNameString());
            var running = new Running(service, image);
            try {
                Startables.deepStart(running.mongo, running.redpanda).join();
                running.disableTopicAutoCreation();
                running.createTopics();
                running.container.start();
                running.startDrivers();
            } catch (RuntimeException e) {
                try {
                    running.close();
                } catch (RuntimeException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
            STARTS.computeIfAbsent(service, s -> new AtomicInteger()).incrementAndGet();
            log.info("{} component environment ready at {}", service.id(), running.serviceUrl());
            return running;
        }

        /**
         * The drivers that talk to Kafka start here, before any spec can publish, so they see every message: the
         * inventory observer every reply, the fake inventory every order.
         */
        private void startDrivers() {
            var tier = service.id() + "'s component tier";
            dsl = switch (service) {
                case INVENTORY -> {
                    var placement = track(new KafkaOrderPlacement(kafkaBootstrapServers(), ORDERS_TOPIC));
                    var events = track(new KafkaInventoryEvents(kafkaBootstrapServers(), INVENTORY_TOPIC));
                    yield Drivers.forTier(tier)
                            .with(new HttpInventoryApi(serviceUrl()))
                            .with((OrderPlacement) placement)
                            .with((OrderPlacedEvents) placement)
                            .with(events);
                }
                case ORDER -> {
                    var fake = track(new KafkaInventoryFake(kafkaBootstrapServers(), ORDERS_TOPIC, INVENTORY_TOPIC));
                    // Observes the fake's replies, so confirm… windows work as at inventory's tier
                    var events = track(new KafkaInventoryEvents(kafkaBootstrapServers(), INVENTORY_TOPIC));
                    var orders = new HttpOrderApi(serviceUrl());
                    yield Drivers.forTier(tier)
                            .with(orders)
                            .with(new RestOrderPlacement(orders))
                            .with(fake)
                            .with(events);
                }
            };
        }

        private <T extends AutoCloseable> T track(T driver) {
            drivers.add(driver);
            return driver;
        }

        /** The DSL's drivers at this tier. */
        public Drivers drivers() {
            return dsl;
        }

        private void disableTopicAutoCreation() {
            try {
                var result = redpanda.execInContainer("rpk", "cluster", "config", "set", "auto_create_topics_enabled", "false");
                if (result.getExitCode() != 0) {
                    throw new IllegalStateException("Could not switch off topic auto-creation: " + result.getStderr());
                }
            } catch (IOException e) {
                throw new IllegalStateException("Could not switch off topic auto-creation", e);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IllegalStateException("Interrupted switching off topic auto-creation", e);
            }
        }

        private void createTopics() {
            try (var admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafkaBootstrapServers()))) {
                // Broker defaults for partitions and replication, as SIT's 'rpk topic create' uses
                admin.createTopics(List.of(
                                new NewTopic(ORDERS_TOPIC, Optional.empty(), Optional.empty()),
                                new NewTopic(INVENTORY_TOPIC, Optional.empty(), Optional.empty())))
                        .all().get(30, TimeUnit.SECONDS);
            } catch (Exception e) {
                throw new IllegalStateException("Could not create topics " + ORDERS_TOPIC + " and " + INVENTORY_TOPIC, e);
            }
        }

        public Service service() {
            return service;
        }

        /** The service's base URL from the test JVM, for example {@code http://localhost:55012}. */
        public String serviceUrl() {
            return "http://" + container.getHost() + ":" + container.getMappedPort(service.port);
        }

        /** Redpanda's bootstrap servers from the test JVM. */
        public String kafkaBootstrapServers() {
            return redpanda.getBootstrapServers();
        }

        /** The image the service container is running, for example {@code ghcr.io/dafywinf/inventory-service:1.6.0}. */
        public String serviceImage() {
            return container.getContainerInfo().getConfig().getImage();
        }

        @Override
        public void close() {
            for (var driver : drivers.reversed()) {
                try {
                    driver.close();
                } catch (Exception e) {
                    log.warn("Could not close {}", driver, e);
                }
            }
            container.close();
            redpanda.close();
            mongo.close();
            network.close();
        }
    }
}
