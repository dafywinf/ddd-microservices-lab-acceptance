# CLAUDE.md

Guidance for Claude Code sessions in the spec repo (`ddd-microservices-lab-acceptance`). The design and the task list
live in the service repo: [docs/atdd/design.md](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/design.md)
and [docs/atdd/tasks.md](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/tasks.md).

## Your role: DSL builder

- **You build the harness**: the DSL (`src/main/java/.../dsl/`), drivers (`.../drivers/`), environments
  (`.../env/`), tier support and CI.
- **You draft specs; the owner authors them.** Anything under `src/test/java/.../specs/` (and later `contracts/`) is a
  draft for the owner to edit and approve line by line. CODEOWNERS marks those paths. Don't merge spec wording the
  owner hasn't seen.
- **You never edit service code.** The services live in `ddd-microservices-lab`; if a spec needs the service to
  change, that's an implementer task there. If a spec can't be written without a service change (a missing endpoint
  or field), stop and say so.
- **One task, one branch, one PR.** Branch `atdd/tNN-<short-name>`. The PR description lists each "Done when" check
  and how you verified it. If the task conflicts with what you find, stop and explain rather than improvising.

## Rules for specs

- **Specs reach the services only through REST and the two topics, `orders.v1` and `inventory.v1`. Never Mongo**,
  never a service's classes, never its logs.
- **Specs talk only through the DSL** (`stock.…`, `orders.…`). A spec never builds an HTTP request or a Kafka record.
  Classes under `dsl/` depend on driver *interfaces* only, so one sentence works at both tiers.
- **Every SKU and order ID goes through `aliases`** (the DSL does this). Never seed an unaliased SKU: specs share
  containers and SIT, and SIT data persists across runs.
- **Assert outcomes, not text.** Errors are asserted by HTTP status and problem-details `code`, never `detail` text.
- **No sleeps.** `confirm…` methods use bounded Awaitility polls (5 s default). Don't raise a timeout to make a spec
  pass; find out why it's slow.
- **Unbuilt behaviour is `@Pending("what's missing")`**, not disabled or commented out. A pending spec must fail
  against the latest released images; the red-check (T10) enforces it.
- **Tier every spec**: `@Component("<service>")`, `@Subsystem`, or both. `TierCondition` picks what runs from
  `-Dsut.tier` (`component`/`subsystem`) and `-Dsut.service`.

## Allure is the common language

Every spec, DSL method and harness test reports in Allure, as in the service repo. Label spec classes with
`@Epic`/`@Feature` and tests with `@Story`, reusing the service repo's epic names ("Order Management",
"Inventory Management"); harness tests use "Acceptance Harness". Annotate every DSL method with `@Step` so a spec run
reads as a story.

## Commands

```bash
mvn verify                                                   # every spec this tier selects, plus harness tests
mvn verify -Dsut.tier=component -Dsut.service=inventory-service
docker compose -f stack/compose.yml up -d                    # local subsystem stack (both released services)
mvn verify -Dsut.tier=subsystem -Dsut.env=local              # subsystem specs against it (SIT: SUT_* variables)
mvn verify -DexcludedGroups=pending                          # the gate service CI uses (T11)
mvn allure:serve                                             # the report
```

Stack: Java 25, JUnit Jupiter 6, Testcontainers 2 (`MongoDBContainer` needs `.withReplicaSet()`), Awaitility,
AssertJ, Allure 3. Versions match what the services resolve through Spring Boot 4.2.

## Git

Never push to `main`; push a branch and open a PR. Conventional Commits (`feat:`, `fix:`, `test:`, `docs:`, `ci:`,
`chore:`). Spec releases are git tags, made by CI: every push to `main` that passes the gate runs semantic-release
(`release.config.mjs`), and `test:` (specs) and `feat:` (harness) commits release a minor version, `fix:` a patch, a
breaking change a major. Don't tag by hand. The service repo pins a tag in `acceptance.version`.
