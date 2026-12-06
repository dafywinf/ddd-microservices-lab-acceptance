package com.dafywinf.acceptance.env;

import org.testcontainers.utility.DockerImageName;

/**
 * Every container image the harness starts. Mongo and Redpanda match the service repo's {@code TestImages} (and so
 * {@code platform/platform.yml}); the service images default to their latest release. Renovate updates all of them,
 * so a new service release moves the default here through a Renovate PR.
 * <p>
 * Keep each image written as {@code DockerImageName.parse("name:tag")}: Renovate's regex manager only finds that form.
 */
public final class TestImages {

    public static final DockerImageName MONGO             = DockerImageName.parse("mongo:9.0.8");
    public static final DockerImageName REDPANDA          = DockerImageName.parse("redpandadata/redpanda:v26.3.1");
    public static final DockerImageName INVENTORY_SERVICE = DockerImageName.parse("ghcr.io/dafywinf/inventory-service:1.7.0");
    public static final DockerImageName ORDER_SERVICE     = DockerImageName.parse("ghcr.io/dafywinf/order-service:1.8.0");

    private TestImages() {
    }
}
