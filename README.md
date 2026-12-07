# ddd-microservices-lab-acceptance

Executable acceptance specs for [ddd-microservices-lab](https://github.com/dafywinf/ddd-microservices-lab).
They run against built service images, never against service code:

- **Component tier** (`@Component("<service>")`): one service's image under Testcontainers, with Mongo, Redpanda and
  fakes for its neighbour. Runs in each service's CI against the commit's `sha-` image.
- **Subsystem tier** (`@Subsystem`): both services running together, reached by address. In SIT, the runner image
  (`ghcr.io/dafywinf/ddd-lab-acceptance:<version>`) runs them as an Argo CD PostSync Job after each rollout; locally
  and in this repo's CI, against the stack in `stack/compose.yml`.

Specs talk to the services only through a DSL (`stock.seed(…)`, `orders.place(…)`) that reaches them through REST
and the `orders.v1` / `inventory.v1` topics. Why and how: [design](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/design.md),
[tasks](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/tasks.md).
How the pieces fit together (repos, CI jobs, image tags, the red–green loop, the task roadmap, trade-offs), written
to be reused for other systems: [the pattern](docs/atdd-pattern/acceptance-testing-pattern.md)
([PDF](docs/atdd-pattern/acceptance-testing-pattern.pdf)).

## Layout

```text
src/main/java/com/dafywinf/acceptance/
  AcceptanceSpec.java     base class of every spec: per-test aliases and the DSL (stock, orders)
  tiers/                  @Component, @Subsystem, @Pending, and TierCondition, which picks what runs
  support/Aliases.java    per-test suffix on SKUs and order IDs
  env/ComponentEnvironment.java  component tier: one service's image + its own Mongo + Redpanda, once per run per service
  env/SitEnvironment.java subsystem tier: connects to running services by address (SUT_* variables, sut.env)
  env/TestImages.java     every container image (Renovate keeps them current)
  env/Drivers.java        the drivers an environment hands the DSL
  dsl/                    Stock, Orders: the sentences specs use; depend on driver interfaces only
  drivers/                driver interfaces (InventoryApi, OrderApi, OrderPlacement, OrderPlacedEvents, InventoryEvents,
                          InventoryScript)
  drivers/http/ kafka/    their implementations: REST, the orders.v1 / inventory.v1 wire format and observers, and
                          the fake inventory that answers order-service at its component tier
src/test/java/com/dafywinf/acceptance/
  specs/                  the specs (owner-authored; see CODEOWNERS)
  tiers/ support/ env/ dsl/ drivers/  tests of the harness itself (DslImportRuleTest enforces the DSL's import rule)
stack/compose.yml         the local subsystem stack: both released services, Mongo, Redpanda with the topics
Dockerfile, docker/       the runner image: the subsystem specs, run by the JUnit console launcher
```

## Running

```bash
mvn verify                                                       # component tier, every service
mvn verify -Dsut.tier=component -Dsut.service=inventory-service  # one service
mvn verify -Dsut.service=order-service -Dsut.version=sha-1a2b3c4 # another image tag for that service (default: latest release)
docker compose -f stack/compose.yml up -d                        # the local subsystem stack
mvn verify -Dsut.tier=subsystem -Dsut.env=local                  # subsystem specs against it
docker compose -f stack/compose.yml --profile specs run --rm --build specs  # the same, from the runner image
docker compose -f stack/compose.yml down                         # stop the stack
mvn verify -DexcludedGroups=pending                              # without red specs
mvn allure:serve                                                 # Allure report
```

The subsystem tier finds the services through `SUT_ORDER_SERVICE_URL`, `SUT_INVENTORY_SERVICE_URL` and
`SUT_KAFKA_BOOTSTRAP_SERVERS` (or the matching `sut.*` system properties), defaulting to SIT's service DNS, or to
localhost with `-Dsut.env=local`.

`@Pending("what's missing")` marks a spec for behaviour the services don't have yet. It runs and is expected to
fail, so it's excluded from the CI gate (`-DexcludedGroups=pending`); check it fails when you add it, and run
`mvn verify -Dgroups=pending` after service releases to find ones that now pass.
