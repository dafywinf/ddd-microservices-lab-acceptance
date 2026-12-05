package com.dafywinf.acceptance.env;

import com.dafywinf.acceptance.AcceptanceSpec;
import com.dafywinf.acceptance.drivers.http.HttpInventoryApi;
import com.dafywinf.acceptance.drivers.kafka.KafkaInventoryEvents;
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
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * The component tier: inventory-service's image with a real Mongo and Redpanda, all on one Docker network.
 * <p>
 * The containers are singletons. They start on the first component test that needs them and live in JUnit's root
 * store, so every spec class in the run shares them, and JUnit closes them when the run ends. Aliasing makes the
 * sharing safe. They start only for a test that actually runs at the component tier, so a subsystem run, or a run of
 * untiered harness tests, starts nothing.
 * <p>
 * The service image tag comes from {@code -Dsut.version} (for example {@code sha-1a2b3c4} in service CI), defaulting
 * to the latest release pinned in {@link TestImages}. Topics are created up front with the Kafka AdminClient, as
 * SIT's {@code redpanda-create-topics} job does. Testcontainers runs Redpanda in dev-container mode, which
 * auto-creates topics, so auto-creation is switched off first: a topic the harness forgot to create is missing here
 * just as it would be in SIT. The service is ready when {@code /actuator/health} answers 200.
 * <p>
 * "Once per run" means once per test JVM; the pom pins surefire to a single fork.
 * <p>
 * Registered on {@code AcceptanceSpec}. Before each component test it connects the spec's DSL to the environment's
 * {@link Drivers}. A harness test can also get the endpoints by declaring a {@link Running} parameter.
 */
public final class ComponentEnvironment implements BeforeEachCallback, ParameterResolver {

    /** The inventory-service image tag; empty means {@link TestImages#INVENTORY_SERVICE}'s. */
    public static final String VERSION = "sut.version";

    public static final String ORDERS_TOPIC = "orders.v1";
    public static final String INVENTORY_TOPIC = "inventory.v1";

    private static final String INVENTORY_SERVICE = "inventory-service";

    private static final ExtensionContext.Namespace NAMESPACE = ExtensionContext.Namespace.create(ComponentEnvironment.class);
    private static final AtomicInteger STARTS = new AtomicInteger();

    @Override
    public void beforeEach(ExtensionContext context) {
        if (runsAtComponentTier(context)) {
            var running = running(context);
            context.getTestInstance()
                    .filter(AcceptanceSpec.class::isInstance)
                    .map(AcceptanceSpec.class::cast)
                    .ifPresent(spec -> spec.connect(running.drivers()));
        }
    }

    @Override
    public boolean supportsParameter(ParameterContext parameter, ExtensionContext context) {
        return parameter.getParameter().getType() == Running.class;
    }

    @Override
    public Running resolveParameter(ParameterContext parameter, ExtensionContext context) {
        if (!runsAtComponentTier(context)) {
            throw new ParameterResolutionException(
                    "The component environment is only for inventory-service @Component tests at " + TierCondition.TIER + "=component");
        }
        return running(context);
    }

    /** How many times the environment has started in this JVM: once per run. */
    public static int starts() {
        return STARTS.get();
    }

    private static Running running(ExtensionContext context) {
        var version = context.getConfigurationParameter(VERSION)
                .filter(v -> !v.isBlank())
                .orElse(TestImages.INVENTORY_SERVICE.getVersionPart());
        return context.getRoot().getStore(NAMESPACE)
                .computeIfAbsent(Running.class, key -> Running.start(TestImages.INVENTORY_SERVICE.withTag(version)), Running.class);
    }

    /** At the component tier, and a component test of inventory-service, the only service started so far (T12 adds order-service). */
    private static boolean runsAtComponentTier(ExtensionContext context) {
        var tier = context.getConfigurationParameter(TierCondition.TIER).filter(t -> !t.isBlank()).orElse("component");
        var component = AnnotationSupport.findAnnotation(context.getTestMethod(), Component.class)
                .or(() -> AnnotationSupport.findAnnotation(context.getTestClass(), Component.class));
        return tier.equals("component")
                && component.map(c -> Arrays.asList(c.value()).contains(INVENTORY_SERVICE)).orElse(false);
    }

    /** The started containers. Closed by JUnit at the end of the run (Ryuk cleans up if the JVM dies first). */
    public static final class Running implements AutoCloseable {

        private static final Logger log = LoggerFactory.getLogger(ComponentEnvironment.class);
        private static final int INVENTORY_PORT = 8082;
        private static final String REDPANDA_INTERNAL = "redpanda:19092";

        private final Network network;
        private final MongoDBContainer mongo;
        private final RedpandaContainer redpanda;
        private final GenericContainer<?> inventoryService;
        private KafkaOrderPlacement orderPlacement;
        private KafkaInventoryEvents inventoryEvents;
        private Drivers drivers;

        private Running(DockerImageName inventoryImage) {
            network = Network.newNetwork();
            mongo = new MongoDBContainer(TestImages.MONGO)
                    .withReplicaSet()
                    .withNetwork(network)
                    .withNetworkAliases("mongo");
            redpanda = new RedpandaContainer(TestImages.REDPANDA)
                    .withNetwork(network)
                    .withNetworkAliases("redpanda")
                    .withListener(REDPANDA_INTERNAL);
            inventoryService = new GenericContainer<>(inventoryImage)
                    .withNetwork(network)
                    .withNetworkAliases("inventory-service")
                    // directConnection: the replica set's member address is only resolvable inside the Mongo container
                    .withEnv("SPRING_MONGODB_URI", "mongodb://mongo:27017/inventory_db?directConnection=true")
                    .withEnv("SPRING_KAFKA_BOOTSTRAP_SERVERS", REDPANDA_INTERNAL)
                    .withExposedPorts(INVENTORY_PORT)
                    .waitingFor(Wait.forHttp("/actuator/health")
                            .forPort(INVENTORY_PORT)
                            .forStatusCode(200)
                            .withStartupTimeout(Duration.ofMinutes(2)))
                    // Shown in the build log to diagnose a failed start-up; specs never read it
                    .withLogConsumer(new Slf4jLogConsumer(LoggerFactory.getLogger("inventory-service")).withSeparateOutputStreams());
        }

        static Running start(DockerImageName inventoryImage) {
            log.info("Starting the component environment with {}", inventoryImage.asCanonicalNameString());
            var running = new Running(inventoryImage);
            try {
                Startables.deepStart(running.mongo, running.redpanda).join();
                running.disableTopicAutoCreation();
                running.createTopics();
                running.inventoryService.start();
                running.startDrivers();
            } catch (RuntimeException e) {
                try {
                    running.close();
                } catch (RuntimeException cleanup) {
                    e.addSuppressed(cleanup);
                }
                throw e;
            }
            STARTS.incrementAndGet();
            log.info("Component environment ready: inventory-service at {}", running.inventoryServiceUrl());
            return running;
        }

        /**
         * One producer on {@code orders.v1} and one observer on {@code inventory.v1} for the run. The observer starts
         * before any spec can publish, so it sees every reply.
         */
        private void startDrivers() {
            orderPlacement = new KafkaOrderPlacement(kafkaBootstrapServers(), ORDERS_TOPIC);
            inventoryEvents = new KafkaInventoryEvents(kafkaBootstrapServers(), INVENTORY_TOPIC);
            drivers = new Drivers(new HttpInventoryApi(inventoryServiceUrl()), orderPlacement, orderPlacement, inventoryEvents);
        }

        /** The DSL's drivers at this tier: REST for inventory-service, Kafka in place of order-service. */
        public Drivers drivers() {
            return drivers;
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

        /** inventory-service's base URL from the test JVM, for example {@code http://localhost:55012}. */
        public String inventoryServiceUrl() {
            return "http://" + inventoryService.getHost() + ":" + inventoryService.getMappedPort(INVENTORY_PORT);
        }

        /** Redpanda's bootstrap servers from the test JVM. */
        public String kafkaBootstrapServers() {
            return redpanda.getBootstrapServers();
        }

        /** The image the inventory-service container is running, for example {@code ghcr.io/dafywinf/inventory-service:1.5.0}. */
        public String inventoryServiceImage() {
            return inventoryService.getContainerInfo().getConfig().getImage();
        }

        @Override
        public void close() {
            if (inventoryEvents != null) {
                inventoryEvents.close();
            }
            if (orderPlacement != null) {
                orderPlacement.close();
            }
            inventoryService.close();
            redpanda.close();
            mongo.close();
            network.close();
        }
    }
}
