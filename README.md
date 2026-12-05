# ddd-microservices-lab-acceptance

Executable acceptance specs for [ddd-microservices-lab](https://github.com/dafywinf/ddd-microservices-lab).
They run against built service images, never against service code:

- **Component tier** (`@Component("<service>")`): one service's image under Testcontainers, with Mongo, Redpanda and
  fakes for its neighbour. Runs in each service's CI against the commit's `sha-` image.
- **Subsystem tier** (`@Subsystem`): the deployed services in SIT, from a runner image started by an Argo CD
  PostSync Job after each rollout.

Specs talk to the services only through a DSL (`stock.seed(…)`, `orders.place(…)`) that reaches them through REST
and the `orders.v1` / `inventory.v1` topics. Why and how: [design](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/design.md),
[tasks](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/tasks.md).
How the pieces fit together (repos, CI jobs, image tags, the red–green loop, the task roadmap, trade-offs), written
to be reused for other systems: [the pattern](docs/atdd-pattern/acceptance-testing-pattern.md)
([PDF](docs/atdd-pattern/acceptance-testing-pattern.pdf)).

## Layout

```text
src/main/java/com/dafywinf/acceptance/
  AcceptanceSpec.java     base class of every spec: per-test aliases (and the DSL, from T08)
  tiers/                  @Component, @Subsystem, @Pending, and TierCondition, which picks what runs
  support/Aliases.java    per-test suffix on SKUs and order IDs
  env/ComponentEnvironment.java  component tier: inventory-service image + Mongo + Redpanda, started once per run
  env/TestImages.java     every container image (Renovate keeps them current)
  dsl/ drivers/           from T08 onwards
src/test/java/com/dafywinf/acceptance/
  specs/                  the specs (owner-authored; see CODEOWNERS)
  tiers/ support/ env/    tests of the harness itself
```

## Running

```bash
mvn verify                                                       # component tier, every service
mvn verify -Dsut.tier=component -Dsut.service=inventory-service  # one service
mvn verify -Dsut.version=sha-1a2b3c4                             # another image tag (default: latest release)
mvn verify -Dsut.tier=subsystem                                  # SIT (from T17)
mvn verify -DexcludedGroups=pending                              # without red specs
mvn allure:serve                                                 # Allure report
```

`@Pending("what's missing")` marks a spec for behaviour the services don't have yet. It runs and is expected to
fail; CI's red-check (T10) proves it does.
