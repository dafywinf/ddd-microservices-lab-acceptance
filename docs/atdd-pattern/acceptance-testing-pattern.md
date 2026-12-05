# Separating acceptance specs from service code

**The ddd-lab ATDD pattern: design, flow, roadmap and trade-offs**

| | |
| --- | --- |
| Status | Proposal being implemented. Phase 1 is done (T01–T05). In the spec repo, the skeleton (T06) and the component environment for inventory-service (T07) are merged; the drivers and DSL (T08) are next. |
| Describes | The **end state** after task T25, and how each task gets there |
| Sources | [design.md](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/design.md) (the decisions) and [tasks.md](https://github.com/dafywinf/ddd-microservices-lab/blob/main/docs/atdd/tasks.md) (the work) in the service repo |
| Audience | Anyone adopting the pattern for another system; reviewers of the ddd-lab rollout |

This document explains *how the pieces fit*. The design records *what was decided and why*; the task list records
*who does what, in which order*. Where this document and those disagree, they win, and this document should be fixed.

**Reading the diagrams.** Shapes with a thick border are spec stages: the points where acceptance specs run. Dashed
lines and boxes marked *(planned, Tnn)* don't exist yet; each names the task that builds it.

---

## 1. The idea on one page

1. **Behaviour is specified once, outside the services.** A separate *spec repo* holds the acceptance specs, written
   in a small domain language: `stock.seed(…)`, `orders.place(…)`, `stock.confirmReserved(…)`. Specs never see
   service code.
2. **Specs run against images, not code.** Every service commit produces a container image (`sha-<commit>`). The
   specs test that image: the same bytes that get released and deployed.
3. **One spec, two tiers.** A spec runs at the **component tier** (one service's image under Testcontainers, with
   fakes for its neighbours) in that service's CI, and at the **subsystem tier** (the deployed services in SIT) after
   each Argo CD rollout. The spec text is identical; only the *drivers* underneath differ.
4. **Specs are versioned and pulled, not pushed.** A service pins a spec release in an `acceptance.version` file.
   Renovate proposes a bump when the spec repo tags a release, so a new spec reaches a service only through a
   reviewed PR in that service's repo.
5. **Red first.** Wanted behaviour that doesn't exist yet is merged as an `@Pending` spec. CI proves it fails today.
   The implementer makes it pass, and then the tag comes off. That is ATDD: the failing acceptance test comes first.
6. **Separation of duties.** Three roles, each kept to its own repo: a *builder* writes the harness and drafts specs,
   the *owner* (you) authors and approves every spec line, and an *implementer* makes failing specs pass. The
   implementer can't change specs, and the builder can't change service code.

```mermaid
flowchart LR
    owner(["Owner<br/>authors specs"]) --> specs["Spec repo<br/>specs · DSL · drivers"]
    builder(["Builder agent<br/>harness and drafts"]) --> specs
    specs -- "tagged release<br/>pinned in acceptance.version" --> svc["Service repo<br/>code · unit and<br/>mechanism tests"]
    impl(["Implementer agent<br/>makes specs pass"]) --> svc
    svc -- "sha- image" --> comp[["Component specs<br/>in service CI"]]
    comp -- "release promotes<br/>the tested image" --> deploy["Deploy repo<br/>Helm · Argo CD"]
    deploy -- "rollout to SIT" --> sub[["Subsystem specs<br/>PostSync Job"]]
    classDef spec stroke-width:4px,stroke:#b45309
    class comp,sub spec
```

---

## 2. Vocabulary

| Term | Meaning here |
| --- | --- |
| **SUT** | System under test: one service image (component tier) or the deployed subsystem (SIT). |
| **Spec** | An executable acceptance test written only in the DSL, in `src/test/java/.../specs/` of the spec repo. Owner-authored. |
| **DSL** | The domain sentences specs are written in (`stock.…`, `orders.…`). Classes under `dsl/`, each method an Allure `@Step`. |
| **Driver** | What the DSL calls to reach the SUT: REST, Kafka publish/observe, or a fake neighbour. The DSL sees only driver *interfaces*. |
| **Component tier** | `@Component("<service>")`. One service's image, real Mongo and Redpanda in Testcontainers, fakes for the other service. |
| **Subsystem tier** | `@Subsystem`. Both services as deployed in SIT, reached by service DNS from a Job in the cluster. |
| **Aliasing** | A per-test suffix on every SKU and order ID (`SKU-A` → `SKU-A-7f3c`), so specs share containers and SIT safely. |
| **`@Pending`** | A spec for behaviour that doesn't exist yet. It runs, and must fail; it never blocks a service build. |
| **Red-check** | Spec-repo CI job: every `@Pending` spec must fail, and every other spec must pass, against the latest released images. |
| **`sha-` image** | `ghcr.io/dafywinf/<service>:sha-<7-char commit>`, built by every service CI run; pushed on `main`. |
| **Promotion** | The release job tags the tested `sha-` image as `:<version>` instead of rebuilding it. |
| **`acceptance.version`** | File in the service repo naming the spec release the service is tested against. |
| **PostSync Job** | A Kubernetes Job Argo CD runs after it syncs an app; here it runs the subsystem specs. |

---

## 3. Where we started: the traditional approach

Before the restructure, ddd-lab tested the way most Spring microservice repos do. Each service carried its own
integration tests, which booted a Spring context in-process against Testcontainers, and assertions reached straight
into the service's beans and repositories.

```mermaid
flowchart LR
    subgraph svcrepo["Service repo (before)"]
        direction TB
        code["order-service and<br/>inventory-service code"]
        tests["44 integration tests<br/>across both services<br/>Spring context in-process<br/>copy-pasted container start-up<br/>Thread.sleep before Mongo PRIMARY"]
        code --- tests
    end
    tests -- "mvn verify" --> ci["CI build job<br/>tests the code, not an image"]
    ci -- "feat or fix merged" --> rel["Release job<br/>builds the image after tests<br/>a second build of the commit"]
    rel --> ghcr[("GHCR :version")]
    ghcr -- "Renovate bump" --> deploy["Deploy repo"]
    deploy -- "Argo CD sync" --> sit["SIT<br/>nothing checks it after rollout"]
```

What this cost, from the review that started the work:

| Problem | Effect |
| --- | --- |
| Tests ran against **code in a Spring context**, not the shipped image | Packaging, config keys, env vars and start-up were never tested. The Boot 3 Mongo key in order-service was silently ignored for local runs (T02). |
| **Image built only on release**, by a second build | The image in SIT was never the artefact the tests had run against. |
| **Copy-pasted container start-up** with a fixed sleep | Flaky suites (order-service had 11 of 22 errors in one run); 45–100 s per service. |
| **No end-to-end check** of the order → inventory flow | `KafkaEndToEndTest` existed per service, but nothing tested both services together, or SIT after a rollout. |
| **Tests coupled to internals** (repositories, outbox rows) | Refactoring broke tests that weren't about behaviour; behaviour gaps (HTTP 500 for domain errors, a rejection reason that was never stored) went unspecified. |
| **Event records copied** into both services | Schema drift between producer and consumer goes undetected. |
| **Whoever changes the code also changes the tests** | An agent (or person) can "fix" a failing test by weakening it. |

---

## 4. The target: three repos, three roles

```mermaid
flowchart LR
    subgraph svc["Service repo"]
        direction TB
        v1["order-service/<br/>inventory-service/"]
        v2["unit, mechanism and<br/>operational tests"]
        v3["acceptance.version<br/>(planned, T11)"]
    end
    subgraph spec["Spec repo"]
        direction TB
        s1["specs/<br/>owner-authored, CODEOWNERS"]
        s2["dsl/ · drivers/ · env/<br/>builder"]
        s3["contracts/ JSON Schemas<br/>(planned, T20)"]
        s4["runner image<br/>(planned, T17)"]
    end
    subgraph dep["Deploy repo"]
        direction TB
        d1["charts/spring-service<br/>Helm chart"]
        d2["environments/sit<br/>values and infra"]
        d3["argocd/sit<br/>Argo CD apps"]
        d4["PostSync spec Job<br/>(planned, T19)"]
    end
    v3 -. "checks out the pinned tag<br/>read-only" .-> s1
    v1 -. "compiles against contracts only<br/>(planned, T21)" .-> s3
    v1 -- "images via GHCR<br/>and Renovate" --> d2
    d4 -. "runs" .-> s4
```

| Repo | Owns | Writes it | Never |
| --- | --- | --- | --- |
| **Service** `ddd-microservices-lab` | Service code, unit tests, mechanism tests (outbox, transactions), operational tests (docs, metrics), Dockerfile, CI | Implementer agent | Edits specs. The spec repo is a read-only checkout at a pinned version. |
| **Spec** `ddd-microservices-lab-acceptance` | Specs, DSL, drivers, environments, tier rules, runner image, contracts | Builder agent drafts; owner authors and approves `specs/` and `contracts/` | Edits service code; touches Mongo, service classes or logs from a spec |
| **Deploy** `ddd-microservices-lab-deploy` | Helm chart, SIT values and infra, Argo CD apps, the PostSync spec Job | Deploy session; Renovate for image bumps | Contains test logic: it only *runs* the runner image |

**The one deliberate compile-time link** is the contracts artefact (T20–T21): JSON Schemas for `OrderPlaced`,
`StockReserved` and `StockReservationFailed`, owned by the spec repo, which services depend on so that event schemas
have a single owner. Everything else is a runtime relationship through images.

### Why the services never compile against the spec repo

The spec repo is a **test runner, not a library**. It starts images and talks to them over the wire. That keeps the
boundary honest: a spec physically can't call a service method, read its repository, or share a Spring context with
it. If a spec needs something, it needs it *through the public interface*, the same way a client or neighbour would.

---

## 5. Inside the spec repo: specs, DSL, drivers, environments

A spec is a short story in domain language. It never builds an HTTP request or a Kafka record:

```java
@Component("inventory-service") @Subsystem
@Epic("Inventory Management") @Feature("Stock Reservation")
class ReserveStockSpec extends AcceptanceSpec {

  @Test @Story("Sufficient stock reserves every line")
  void reservesEveryLineWhenStockIsSufficient() {
    stock.seed("sku: SKU-A", "available: 10");
    stock.seed("sku: SKU-B", "available: 5");
    orders.place("order: o1", "line: SKU-A x2", "line: SKU-B x1");
    stock.confirmReserved("order: o1");
    stock.confirmLevel("sku: SKU-A", "available: 8", "reserved: 2");
  }
}
```

The layers underneath:

```mermaid
classDiagram
    direction TB
    class ReserveStockSpec {
        tiers: Component and Subsystem
    }
    class AcceptanceSpec {
        aliases
        stock
        orders
    }
    class StockDsl {
        seed()
        confirmLevel()
        confirmReserved()
        confirmReservationFailed()
        willReserve()
        willReject()
    }
    class OrdersDsl {
        place()
        confirmStatus()
        confirmRefused()
    }
    class InventoryDriver {
        <<interface>>
    }
    class OrderDriver {
        <<interface>>
    }
    class InventoryHttpDriver
    class OrderPlacedKafkaPublisher {
        component tier for inventory
    }
    class OrderHttpDriver {
        subsystem tier, order component tier
    }
    class FakeInventoryResponder {
        component tier for order
    }
    class ComponentEnvironment {
        Testcontainers, once per run
    }
    class SitEnvironment {
        service DNS in SIT
    }
    ReserveStockSpec --|> AcceptanceSpec
    AcceptanceSpec --> StockDsl
    AcceptanceSpec --> OrdersDsl
    StockDsl --> InventoryDriver
    OrdersDsl --> OrderDriver
    InventoryDriver <|.. InventoryHttpDriver
    OrderDriver <|.. OrderPlacedKafkaPublisher
    OrderDriver <|.. OrderHttpDriver
    InventoryDriver <|.. FakeInventoryResponder
    InventoryHttpDriver ..> ComponentEnvironment : endpoints
    InventoryHttpDriver ..> SitEnvironment : endpoints
```

### One sentence, two drivers

The core trick: **the DSL sentence is fixed, the driver is chosen by tier**. `orders.place(...)` means:

| Tier | What `orders.place("order: o1", "line: SKU-A x2")` does |
| --- | --- |
| Inventory component | order-service isn't running, so the driver **publishes `OrderPlaced`** straight to `orders.v1`. |
| Order component | The driver calls `POST /orders`, `/lines` and `/place` on order-service. The **fake inventory responder** answers `OrderPlaced` on `inventory.v1` as the spec scripted it (`stock.willReject("sku: SKU-B")`). |
| Subsystem (SIT) | The driver calls order-service REST; the real inventory-service answers. |

So the same `ReserveStockSpec` checks inventory-service alone in its CI, and checks the two services working together
in SIT.

### Rules that keep the boundary honest

| Rule | Enforced by |
| --- | --- |
| Specs reach services only through REST and `orders.v1` / `inventory.v1`. Never Mongo, service classes or logs. | No service dependency on the classpath; `CLAUDE.md`; spec-reviewer checklist item 4 |
| Specs talk only through the DSL; DSL depends on driver *interfaces* only | T08 "Done when" (no `dsl/` class imports a driver implementation); reviewer item 5 |
| Every SKU and order ID goes through `aliases` | DSL does it for you; reviewer item 5 |
| Errors asserted by HTTP status and problem-details `code`, never `detail` text | RFC 9457 error contract (T14); reviewer item 4 |
| No sleeps; `confirm…` uses bounded Awaitility polls (5 s) | Reviewer items 2 and 8 |
| Every spec is tiered; `TierCondition` picks what runs | `-Dsut.tier`, `-Dsut.service`; reviewer item 7 |
| Every spec, DSL method and harness test reports in Allure | `@Epic`/`@Feature`/`@Story`, `@Step`; reviewer item 9 |

---

## 6. Where each kind of testing happens

The restructure doesn't move *all* testing out of the services. It moves **behaviour** out and keeps **mechanism**
in.

```mermaid
flowchart TB
    subgraph svcrepo["Service repo"]
        u["Unit tests<br/>Order state machine, StockItem.reserve<br/>no Spring, under 1 s (T03)"]
        m["Mechanism tests<br/>outbox and processed_events in one transaction<br/>shared SharedContainers fixture (T01)"]
        o["Operational tests<br/>API docs, Prometheus metrics"]
    end
    subgraph specrepo["Spec repo"]
        c[["Component specs<br/>one image + Mongo + Redpanda + fakes"]]
        s[["Subsystem specs<br/>both services in SIT"]]
        k["Contract checks<br/>JSON Schema compatibility (T20)"]
    end
    u --> m --> o --> c
    c -- "after release and rollout" --> s
    k -. "drivers validate every observed message" .-> c
    classDef spec stroke-width:4px,stroke:#b45309
    class c,s spec
```

| Level | Question it answers | Lives in | Runs where, when | Gates |
| --- | --- | --- | --- | --- |
| Unit | Is the domain rule right? | Service repo | Service CI `build` job, every commit | The service PR |
| Mechanism | Does the outbox, idempotency or transaction work? | Service repo | Service CI `build` job | The service PR |
| Operational | Are docs and metrics exposed? | Service repo | Service CI `build` job | The service PR |
| **Component spec** | Does *this image* behave as specified, alone? | Spec repo | Service CI, against the commit's `sha-` image (T11); spec-repo CI against released images (T10) | The service PR (non-pending specs only) |
| **Subsystem spec** | Do the deployed services behave together? | Spec repo | SIT, Argo CD PostSync Job after each rollout (T19) | Marks the Argo CD sync failed (after the fact) |
| Contract | Is the event schema change compatible? Does every message conform? | Spec repo `contracts/` | Spec-repo CI (T20); drivers at both tiers | Contracts PRs; any spec observing a bad message |

**What moves, what stays** (from design.md, done in T25 once replacements are green):

| Today | Becomes | Where |
| --- | --- | --- |
| `KafkaEndToEndTest` (both services) | Component specs: reserve, fail, confirm, reject | Spec repo |
| `ListOrdersTest`, `ListInventoryTest` | Component specs for paging and ordering, seeded only through REST | Spec repo |
| `HandleOrderPlacedTest`, `PlaceOrderTest` | Scenarios become specs; 1–2 tests stay to assert the outbox row and `processed_events` are written in one transaction | Both |
| `ApiDocumentationTest`, `PrometheusMetricsTest` | Kept as operational checks | Service repo |
| (none) | Unit tests for `Order` and `StockItem` | Service repo |

---

## 7. The end-to-end flow

### 7.1 From a service commit to SIT

This is the full path of one inventory-service change in the end state. The two spec stages are marked.

```mermaid
flowchart TB
    subgraph sci["1 · Service CI on the PR · inventory-service-ci.yml"]
        direction LR
        dev(["Implementer<br/>opens a PR"]) --> b1["build job<br/>mvn verify: unit,<br/>mechanism, operational"]
        b1 --> b2["docker build<br/>sha-abc1234<br/>kept on the runner"]
        b2 --> b3[["Component specs (T11)<br/>spec repo @ acceptance.version<br/>-Dsut.version=sha-abc1234"]]
        b3 --> b4{"non-pending<br/>specs green?"}
        b4 -- "no" --> red(["PR blocked"])
        b4 -- "yes" --> merge(["owner merges"])
    end
    subgraph main["2 · Same workflow on main"]
        direction LR
        m1["build job on the<br/>merge commit<br/>pushes sha-def5678"] --> m2["release job<br/>semantic-release<br/>tags v1.6.0"]
        m2 --> m3["image job<br/>FROM sha-def5678<br/>ENV APP_VERSION=1.6.0<br/>push :1.6.0, no rebuild"]
    end
    subgraph drepo["3 · Deploy repo"]
        direction LR
        r1["Renovate PR<br/>environments/sit/<br/>tag 1.6.0 + digest"] --> r2["Validate<br/>helm template"] --> r3["Renovate<br/>automerges"]
    end
    subgraph k3s["4 · SIT on k3s"]
        direction LR
        a1["Argo CD syncs<br/>inventory-service"] --> a2[["PostSync Job (T19)<br/>runner image<br/>@Subsystem specs"]]
        a2 --> a3{"green?"}
        a3 -- "yes" --> ok(["sync healthy<br/>Allure stored"])
        a3 -- "no" --> bad(["sync failed<br/>alert"])
    end
    sci -- "merge to main" --> main
    main -- "trigger-renovate.sh" --> drepo
    drepo -- "Argo CD polls" --> k3s
    classDef spec stroke-width:4px,stroke:#b45309
    class b3,a2 spec
```

Two properties of this flow matter most:

* **The image SIT runs is the image the component specs passed.** The `build` job is the only thing that builds an
  image. The release job adds an `ENV` and a `LABEL`, which add no filesystem layer, so the jar and every layer are
  byte-identical to `sha-<commit>`. The `org.opencontainers.image.revision` label ties `:1.6.0` back to the commit.
* **No step pushes a spec into a service.** The service repo chooses its spec version in `acceptance.version`.

### 7.2 The same flow as a sequence

```mermaid
sequenceDiagram
    autonumber
    actor I as Implementer
    participant SR as Service repo CI
    participant SP as Spec repo @ acceptance.version
    participant G as GHCR
    participant R as Renovate
    participant D as Deploy repo
    participant A as Argo CD (SIT)
    participant J as PostSync spec Job
    I->>SR: PR (branch push)
    SR->>SR: mvn verify (unit, mechanism, operational)
    SR->>SR: docker build sha-abc1234 (local)
    SR->>SP: checkout pinned tag (read-only)
    SR->>SR: component specs vs sha-abc1234
    Note over SR: gate = non-pending specs<br/>pending = information only
    I-->>SR: owner merges
    SR->>G: push sha-def5678 (main build)
    SR->>SR: semantic-release tags v1.6.0
    SR->>G: promote sha-def5678 to :1.6.0
    SR->>R: trigger run
    R->>D: PR bumps tag + digest
    D->>D: Validate, automerge
    A->>D: poll, sync inventory-service
    A->>J: PostSync hook
    J->>J: @Subsystem specs against service DNS
    J-->>A: exit code (fail marks the sync failed)
```

### 7.3 Jobs, triggers and what they produce

GitHub Actions runs ddd-lab's pipeline. Each service also has a `Jenkinsfile` that only builds and tests (`mvn clean
verify`). The right-hand column says where each job would sit in a Jenkins pipeline, for teams applying the pattern
there.

| Repo · job | Trigger | Does | Produces | Fails on | Jenkins equivalent |
| --- | --- | --- | --- | --- | --- |
| Service · `build` | Every push and PR touching the service | `mvn verify` with `-Drevision=0.0.0-sha.<short>`; `docker build` | `sha-<short>` image (pushed on `main` only); Allure report | Any service test | Multibranch pipeline: *Build and Test* + *Image* stages |
| Service · component specs **(T11)** | Inside `build`, after the image | Checks out the spec repo at `acceptance.version`; runs `@Component("<service>")` specs vs `sha-<short>` | Spec results: gating and pending listed separately | A non-pending spec | *Acceptance (component)* stage in the same pipeline, same agent, same Docker daemon |
| Service · `report`, `pr-comment` | `main` / PRs | Publish Allure to Pages; comment on the PR | Report links | Never | `allure` and PR-comment post steps |
| Service · `release` | `main`, after `build` | semantic-release on Conventional Commits | Tag `<service>-vX.Y.Z`, GitHub Release | Release error | *Release* stage, `main` only |
| Service · `image` | After a release | Promote `sha-` to `:<version>` with `APP_VERSION`; trigger Renovate | `:<version>` in GHCR | Missing base image (rebuilds it from the tag) | *Promote* stage |
| Spec · `verify` | Every push and PR | `mvn verify`: harness tests + specs the tier selects | Allure results | Any failure | Spec-repo pipeline |
| Spec · reviewer **(T10)** | Every PR | `claude -p` with the spec-reviewer checklist | PR comment | Never (advisory) | PR pipeline step |
| Spec · red-check **(T10)** | Push and PR, against the latest released images | Pending specs must fail, others pass; baseline of spec count and IDs | Status check | A pending spec passing, a non-pending failing, a spec vanishing | Nightly + PR job |
| Spec · release + runner image **(T17)** | Spec-repo tag | Publish `ghcr.io/dafywinf/ddd-lab-acceptance:<version>` | Runner image; Renovate PRs in service and deploy repos | Build error | Tag-triggered pipeline |
| Spec · contracts **(T20)** | PRs touching `contracts/` | Register schemas in a Testcontainers Redpanda, `BACKWARD` compatibility | Contracts artefact | Incompatible change | Contracts pipeline |
| Deploy · Validate | Every PR | `helm template` and checks | Status check | Invalid chart or values | Deploy-repo PR job |
| Argo CD · PostSync Job **(T19)** | After each sync of a service app with `acceptance.enabled` | Runs the runner image | Allure results (PVC or Pages) | Any subsystem spec | *Not Jenkins*: pull-based; with push-based deploys this would be a post-deploy stage |

---

## 8. Image and version lifecycle

Five kinds of version move through the system. Keeping them distinct is most of the design.

| Thing | Tag / version | Created by | Moved by | Consumed by |
| --- | --- | --- | --- | --- |
| Service commit image | `sha-<7 chars>` | Service `build` job (pushed on `main`; local on a PR) | — | Component specs in the same job (T11) |
| Service release image | `:<X.Y.Z>`, same layers as its `sha-` image | Service `image` job (promotion) | Renovate (digest pinned) into `environments/sit/*.yaml` | Argo CD → SIT; spec-repo red-check as "latest release" |
| Spec release | git tag on the spec repo | Owner, after an approved spec PR | Renovate into `acceptance.version` (T11) | Service CI component stage |
| Spec runner image | `ghcr.io/dafywinf/ddd-lab-acceptance:<spec version>` | Spec-repo tag (T17) | Renovate into the SIT values (T19) | PostSync Job |
| Infra images | `mongo:9.0.8`, `redpandadata/redpanda:v26.3.1` | Upstream | Renovate, in `TestImages.java` (both repos), `platform.yml`, SIT infra | Testcontainers, platform, SIT |

```mermaid
stateDiagram-v2
    direction LR
    [*] --> LocalSha: PR build
    LocalSha: sha-abc1234 (runner only)
    LocalSha --> [*]: job ends, image discarded
    [*] --> PushedSha: main build
    PushedSha: sha-def5678 in GHCR
    PushedSha --> PushedSha: chore or docs merge, no release
    PushedSha --> Released: feat or fix, image job promotes
    Released: 1.6.0 in GHCR, ENV APP_VERSION=1.6.0
    Released --> InSIT: Renovate PR automerged, Argo CD syncs
    InSIT: running in SIT, digest pinned
    InSIT --> Checked: PostSync subsystem specs
    Checked: SIT verified
```

**Renovate is the conveyor belt.** It moves service images into SIT (automerge for minor and patch), spec versions into
the service repo, the runner image into SIT values, and infra images everywhere. Images are written so Renovate can
find them, which is why the spec repo keeps every image in `TestImages` as `DockerImageName.parse("name:tag")`: its
regex manager only matches that form.

---

## 9. How a spec change moves across

A new or changed spec travels the opposite direction to code: from the spec repo into the services.

```mermaid
sequenceDiagram
    autonumber
    actor O as Owner
    participant B as Builder agent
    participant SP as Spec repo
    participant RV as Reviewer (CI)
    participant RC as Red-check
    participant R as Renovate
    participant SV as Service repo CI
    B->>SP: PR: draft spec (+ DSL or driver if needed)
    RV->>SP: checklist comment
    RC->>SP: run vs latest released images
    O->>SP: edits and approves every spec line (CODEOWNERS)
    O->>SP: merge, tag spec release
    R->>SV: PR bumps acceptance.version
    SV->>SV: component specs at new version vs sha- image
    Note over SV: the bump PR's diff shows exactly which specs changed
    O->>SV: merge the bump
```

If the bump PR goes red on a **non-pending** spec, either the spec is wrong (fix it in the spec repo) or the service
regressed. The bump PR is where that conversation happens, with both versions pinned.

---

## 10. The red–green loop

This is where ATDD earns its keep. A behaviour gap becomes a spec *before* any code changes.

```mermaid
stateDiagram-v2
    direction TB
    [*] --> Drafted: owner wants a behaviour
    Drafted: drafted in a builder PR
    Drafted --> Pending: approved, merged with @Pending("T14 ...")
    Pending: red-check requires it to FAIL vs released images
    Pending --> Informational: spec release reaches the service via acceptance.version
    Informational: service CI reports it, never fails on it
    Informational --> Passing: implementer's change makes it pass in the PR
    Passing: listed as "now passes" in the job summary
    Passing --> Released: service release
    Released: red-check goes RED on spec-repo main, a pending spec passed
    Released --> Gating: builder removes @Pending (T16), new spec release
    Gating: gates every service PR from now on
    Gating --> [*]
```

Why each step exists:

* **The red-check requires a pending spec to fail.** A spec that passes before the behaviour exists can't detect the
  gap (a vacuous spec, or a typo'd endpoint "failing" for the wrong reason). T22 also checks it fails *for the right
  reason*.
* **Pending specs never gate service CI.** Otherwise the implementer's fix would fail its own build in the window
  before the tag comes off.
* **The red-check going red on `main` is the expected signal**, not a breakage. It tells the builder a release has
  delivered the behaviour, and the tag should come off.

The first red specs in ddd-lab, all found by the review:

| Spec | Implemented by |
| --- | --- |
| Empty order refused, 422 `ORDER_EMPTY`; line on placed order, 409 `ORDER_NOT_DRAFT`; unknown order, 404 `ORDER_NOT_FOUND`; bad body, 400 `VALIDATION_FAILED` | T14 (RFC 9457 problem details) |
| Rejected order shows `INSUFFICIENT_STOCK` and the SKU | T15 |
| Malformed `OrderPlaced` lands on `orders.v1.dlt`; outcome for an unknown order lands on `inventory.v1.dlt` | T23 |
| Placed order still published after a broker outage | T24 |
| Every observed event matches its registered schema | T20–T21 |

---

## 11. Roles and guardrails

```mermaid
flowchart LR
    subgraph people["People and agents"]
        O(["Owner"])
        BU(["Builder agent<br/>spec-repo session"])
        RE(["Reviewer<br/>CI claude -p + spec-reviewer"])
        IM(["Implementer agent<br/>service-repo session"])
        DE(["Deploy session"])
    end
    subgraph specR["Spec repo"]
        SPECS["specs/ · contracts/"]
        HARN["dsl/ · drivers/ · env/ · CI"]
    end
    subgraph svcR["Service repo"]
        CODE["service code + tests"]
    end
    subgraph depR["Deploy repo"]
        CH["chart · values · Argo CD"]
    end
    O -- "authors, approves<br/>CODEOWNERS" --> SPECS
    BU -- "drafts" --> SPECS
    BU -- "writes" --> HARN
    RE -- "comments only" --> SPECS
    IM -- "writes" --> CODE
    IM -. "read-only checkout<br/>at pinned version" .-> SPECS
    DE -- "writes" --> CH
```

| Role | Can change | Instruction that matters most |
| --- | --- | --- |
| Builder | `dsl/`, `drivers/`, `env/`, tiers, CI; drafts `specs/` | "Specs reach the service only through REST and the two topics. Never Mongo." Stop if a spec needs a service change. |
| Reviewer | PR comments only | Flag vacuous assertions, weakened defaults, drivers hiding failures, internals leaking into specs. |
| Implementer | `order-service/`, `inventory-service/` | "Make the listed failing specs pass. You cannot change specs. If a spec looks wrong, stop and say why." |
| Owner | Approves everything; authors spec wording | Read every spec line. |

**The control is the platform, not the prompt.** A GitHub ruleset on `main` in each repo (PR only, required checks,
no direct pushes) binds people, agents and CI alike. `CLAUDE.md` files and `.claude/settings.json` denies are
reminders. One task is one branch and one PR, and the PR lists each "Done when" check and how it was verified.

---

## 12. The component tier in detail

`ComponentEnvironment` (built in T07 for inventory-service; order-service is added in T12) is a JUnit extension that starts the component tier **once
per test run** and shares it between every spec. Aliasing is what makes sharing safe: `/inventory/seed` overwrites,
but no two tests ever use the same SKU.

```mermaid
flowchart LR
    subgraph jvm["Test JVM · mvn verify"]
        specs["Component specs"]
        drv["Drivers<br/>HTTP · Kafka · fakes"]
        env["ComponentEnvironment<br/>root-store singleton"]
        specs --> drv
        env -. "endpoints" .-> drv
    end
    subgraph net["Docker network"]
        mongo[("mongo:9.0.8<br/>.withReplicaSet()")]
        rp[("Redpanda v26.3.1<br/>orders.v1 · inventory.v1<br/>created with AdminClient")]
        inv["inventory-service image<br/>sut.version or TestImages<br/>waits on /actuator/health"]
        ord["order-service image (T12)"]
        inv --> mongo
        inv --> rp
        ord -.-> mongo
        ord -.-> rp
    end
    drv -- "REST (mapped port)" --> inv
    drv -- "Kafka (mapped port)" --> rp
    drv -. "REST (T12)" .-> ord
```

| Concern | Choice | Why |
| --- | --- | --- |
| Mongo | `MongoDBContainer(...).withReplicaSet()` | Testcontainers 2.x starts standalone otherwise, and every transaction fails. Replaces a hand-rolled `rs.initiate` + 1.5 s sleep. |
| Kafka | `RedpandaContainer`, topic auto-creation switched off, then `orders.v1` and `inventory.v1` created with AdminClient | Mirrors SIT's `redpanda-create-topics` job. Testcontainers' Redpanda auto-creates topics by default, so it's switched off: a topic the harness forgot is missing here, just as in SIT. |
| Service image | `TestImages.INVENTORY_SERVICE` (latest release), its tag overridden by `-Dsut.version` | Spec-repo CI tests released images (red-check); service CI tests `sha-<commit>` (T11). Today `sut.version` sets inventory-service's tag; T12 decides how it names one service once both run. |
| Readiness | Wait on `/actuator/health` | The service is ready when Spring says so; no sleeps. |
| Lifetime | Started by the first test that runs at the component tier for the service, kept in JUnit's root store, closed at the end of the run | Once per test JVM: surefire is pinned to one fork. A subsystem run, or untiered harness tests, start nothing. |
| Access | A test declares a `ComponentEnvironment.Running` parameter for the endpoints; the drivers (T08) take the same | Specs themselves never touch it: they go through the DSL. |
| Async assertions | One consumer per topic per run, partition assignment awaited once; `confirm…` polls up to 5 s | Avoids the consumer-rebalance flake seen in the old end-to-end tests. |

Which specs run is decided per test by `TierCondition`:

```bash
# service CI (T11): one service, the commit's image
mvn verify -Dsut.tier=component -Dsut.service=inventory-service -Dsut.version=sha-abc1234
# spec-repo CI: every service, latest released images
mvn verify -Dsut.tier=component
# runner image in SIT (T17)
mvn verify -Dsut.tier=subsystem
# the gate service CI uses
mvn verify -DexcludedGroups=pending
```

## 13. The subsystem tier in detail

```mermaid
flowchart TB
    subgraph argo["Argo CD"]
        app["inventory-service app<br/>charts/spring-service + environments/sit/inventory-service.yaml"]
    end
    subgraph ns["SIT namespace"]
        dep["Deployment inventory-service"]
        job[["Job acceptance-specs<br/>hook: PostSync<br/>hook-delete-policy: BeforeHookCreation<br/>rendered only if acceptance.enabled"]]
        os["order-service:8081"]
        is["inventory-service:8082"]
        rp[("redpanda-0.redpanda:9092")]
        mg[("mongo")]
    end
    app -- "1 sync" --> dep
    app -- "2 after sync" --> job
    job -- "REST" --> os
    job -- "REST" --> is
    job -- "Kafka" --> rp
    os --> mg
    is --> mg
    job -- "3 Allure results" --> pvc[("PVC or GitHub Pages")]
    job -- "exit code" --> app
    classDef spec stroke-width:4px,stroke:#b45309
    class job spec
```

* **Why a chart template, not a file in `environments/sit/`.** Each SIT Argo CD app renders `charts/spring-service`
  with a values file, so a loose Job manifest would never be deployed, and the infra app doesn't sync on an image
  bump. A template behind `acceptance.enabled`, turned on in both services' SIT values, runs the specs after a bump of
  either service.
* **No ingress needed.** Drivers use service DNS from inside the namespace.
* **SIT data persists across runs.** Aliasing keeps spec data apart from anything else in SIT, and from earlier runs.
* **Limitation accepted.** Argo CD is pull-based, so a red PostSync Job reports that SIT is broken *after* the
  rollout. Fine for SIT. A later environment would gate Renovate's promotion on the SIT result. Ephemeral per-PR
  namespaces (`helm install` into `acc-<sha>`) can come later if SIT contention becomes a problem.

---

## 14. Roadmap: how the tasks tie together

Twenty-five tasks in five phases, each one session and one PR. Arrows are "depends on" from tasks.md. Status as of
5 December 2026.

```mermaid
flowchart TB
    T01["<b>T01</b> · P1 · service<br/>shared container fixture"]
    T02["<b>T02</b> · P1 · service<br/>Boot 4 Mongo key"]
    T03["<b>T03</b> · P1 · service<br/>domain unit tests"]
    T04["<b>T04</b> · P1 · service<br/>sha- image every commit"]
    T05["<b>T05</b> · P1 · service<br/>agent housekeeping"]
    T06["<b>T06</b> · P2 · spec<br/>spec repo skeleton"]
    T07["<b>T07</b> · P2 · spec<br/>component environment"]
    T08["<b>T08</b> · P2 · spec<br/>inventory drivers + DSL"]
    T09["<b>T09</b> · P2 · spec<br/>four inventory specs"]
    T10["<b>T10</b> · P2 · spec<br/>reviewer + red-check"]
    T11["<b>T11</b> · P2 · service<br/>specs in service CI"]
    T12["<b>T12</b> · P3 · spec<br/>order env, drivers, fake"]
    T13["<b>T13</b> · P3 · spec<br/>order specs, red as @Pending"]
    T14["<b>T14</b> · P3 · service<br/>RFC 9457 errors"]
    T15["<b>T15</b> · P3 · service<br/>rejection reason"]
    T16["<b>T16</b> · P3 · spec<br/>un-pend order specs"]
    T17["<b>T17</b> · P4 · spec<br/>runner image + SitEnvironment"]
    T18["<b>T18</b> · P4 · spec<br/>PlaceOrderFlowSpec"]
    T19["<b>T19</b> · P4 · deploy<br/>PostSync Job"]
    T20["<b>T20</b> · P5 · spec<br/>contracts module"]
    T21["<b>T21</b> · P5 · service<br/>services adopt contracts"]
    T22["<b>T22</b> · P5 · spec<br/>reliability specs"]
    T23["<b>T23</b> · P5 · service<br/>consumer retry, DLT"]
    T24["<b>T24</b> · P5 · service<br/>outbox retry + park"]
    T25["<b>T25</b> · P5 · service<br/>prune old service tests"]
    T01 --> T05
    T06 --> T07
    T07 --> T08
    T08 --> T09
    T09 --> T10
    T04 --> T11
    T09 --> T11
    T08 --> T12
    T12 --> T13
    T13 --> T14
    T11 --> T14
    T13 --> T15
    T14 --> T16
    T15 --> T16
    T09 --> T17
    T17 --> T18
    T12 --> T18
    T17 --> T19
    T06 --> T20
    T15 --> T20
    T20 --> T21
    T12 --> T22
    T20 --> T22
    T22 --> T23
    T21 --> T23
    T22 --> T24
    T16 --> T25
    T23 --> T25
    T24 --> T25
    classDef done fill:#dcfce7,stroke:#15803d,color:#14532d
    classDef todo fill:#f8fafc,stroke:#64748b,color:#334155
    class T01,T02,T03,T04,T05,T06,T07 done
    class T08,T09,T10,T11,T12,T13,T14,T15,T16,T17,T18,T19,T20,T21,T22,T23,T24,T25 todo
```

Green: done. Grey: not started. Each box gives the phase (P1–P5) and the repo the task runs
in. Read it top to bottom: a task can start once everything with an arrow into it is merged. Phase 1 runs in the
service repo; after that the work alternates between the spec repo (specs and harness) and the service repo (making
them pass), with T19 in the deploy repo. The longest chain, T06 → T07 → T08 → T12 → T13 → T15 → T20 → T22 → T23 → T25,
sets the pace.

### 14.1 Who does each task

| Task | Repo · role | Delivers | Unlocks |
| --- | --- | --- | --- |
| T01 ✅ | Service · implementer | One `SharedContainers` fixture per service; no sleeps; suites 101 s → 50 s and 71 s → 47 s | Trustworthy service suites |
| T02 ✅ | Service · implementer | Boot 4 key `spring.mongodb.uri` | Local runs hit the right Mongo |
| T03 ✅ | Service · implementer | Pure unit tests for `Order` and `StockItem` | Fast feedback for implementers |
| T04 ✅ | Service · implementer | `sha-` image per commit; release promotes it; `APP_VERSION` | Component specs can test the commit's image (T11) |
| T05 ✅ | Service · implementer + you | `CLAUDE.md` files, push-to-`main` deny, rulesets | Agents in their lanes |
| T06 ✅ | Spec · builder + you | Skeleton, tier annotations, `@Pending`, aliasing, CODEOWNERS, reviewer agent | Everything in the spec repo |
| T07 ✅ | Spec · builder | `ComponentEnvironment`: Mongo, Redpanda, inventory image, topics, health | Drivers (T08) |
| T08 | Spec · builder | Inventory HTTP and Kafka drivers; `stock.*`, `orders.place` DSL | Specs (T09), order drivers (T12) |
| T09 | Spec · you author | Four inventory specs, green; red against a broken image | Red-check (T10), service CI (T11), runner (T17) |
| T10 | Spec · builder + you | Reviewer job, red-check, spec-count baseline | Safe un-pending (T16) |
| T11 | Service · implementer + you | `acceptance.version`, component specs in service CI, Renovate bump | Specs gate service PRs |
| T12 | Spec · builder | order-service in the environment; problem-details driver; fake inventory | Order specs (T13) |
| T13 | Spec · you author | Order lifecycle specs; error-contract specs as `@Pending` | T14, T15 |
| T14 | Service · implementer | RFC 9457 problem details with `code` | Error specs pass |
| T15 | Service · implementer | `reasonCode` + `sku` in the event, stored on the order | Rejection spec passes |
| T16 | Spec · builder | Remove `@Pending` once released | Error specs gate |
| T17 | Spec · builder | Runner image; `SitEnvironment` | SIT runs (T18, T19) |
| T18 | Spec · builder | Subsystem `orders.place` via REST; `PlaceOrderFlowSpec` | End-to-end check |
| T19 | Deploy · deploy session | PostSync Job template; results storage; Renovate for runner image | SIT verified after each rollout |
| T20 | Spec · you approve | JSON Schemas, compatibility in CI, drivers validate messages | T21, T22 |
| T21 | Service · implementer | Services validate against contracts; copied `Events.java` deleted | Schema drift impossible |
| T22 | Spec · you author | DLT and broker-outage specs as `@Pending` | T23, T24 |
| T23 | Service · implementer | `DefaultErrorHandler`, DLT, transactional idempotency | DLT specs pass |
| T24 | Service · implementer | Outbox retry with back-off, then `PARKED` | Outage spec passes |
| T25 | Service · implementer | Delete service tests superseded by green specs | End state |

### 14.2 What exists today versus the end state

| Element | Today (5 Dec 2026) | End state |
| --- | --- | --- |
| Service tests | 44 integration tests on a shared fixture; unit tests for domain rules | Unit, mechanism and operational tests only |
| Images | `sha-` per commit; release promotes it | Same |
| Spec repo | Skeleton, tiers, aliasing, placeholder spec; component environment for inventory-service (T07) | Inventory and order specs at both tiers, contracts, runner image |
| Service CI | Builds and tests the service and image | Plus component specs at the pinned spec version |
| SIT | Deployed by Renovate + Argo CD; nothing checks it | PostSync Job runs subsystem specs after every rollout |
| Events | Copied `Events.java` per service | Schema-registered JSON, validated on both sides and by drivers |
| Failure handling | 500 for domain errors; lost outcomes; `FAILED` outbox rows never retried | Problem details; DLTs; outbox retry and park |

---

## 15. Traditional versus this approach

| Dimension | Traditional (tests in the service repo) | This pattern (separate spec repo) |
| --- | --- | --- |
| What's tested | Code in a Spring context | The image that ships |
| Who changes tests | Whoever changes the code | Owner authors specs; implementer can't edit them |
| Coupling to internals | Common (repositories, beans, outbox tables) | Impossible: only REST and topics are reachable |
| Cross-service behaviour | Per-service end-to-end tests with embedded fakes | The same spec at the component tier (with fakes) and in SIT (real neighbours) |
| Post-deploy verification | None | Subsystem specs after every rollout |
| Wanted-but-missing behaviour | Lives in tickets | Lives as `@Pending` specs that provably fail |
| Spec reuse | One test, one context | One spec, two tiers |
| Feedback speed | Fast, in-process | Slower: container start-up (shared once per run) |
| Debugging a failure | Breakpoint in the test JVM | Container logs, Allure steps; the service isn't in your debugger |
| Change cost | One PR | A spec change is a spec PR, a tag and a bump PR |
| Version skew | None | Possible by design: each service pins its spec version |

---

## 16. Upsides and downsides

### Upsides

* **Tests the artefact that ships.** Config keys, env vars, packaging and start-up are covered. T02's ignored Mongo
  key is exactly the class of bug this catches.
* **A real separation of duties.** An implementer, human or agent, can't make a red spec green by editing it. For
  agent-driven development this is the most important property: the agent's goal is fixed by someone else.
* **Specs as documentation.** The DSL and Allure `@Step`s turn each spec run into a readable story in the domain's own
  words (seed, place, reserve, confirm, reject).
* **One spec, many environments.** The same sentence checks a service alone and the subsystem deployed.
* **Behaviour gaps become visible and tracked.** `@Pending` specs with a reason, proven to fail, replace "known issues"
  in tickets.
* **Refactoring freedom.** Service internals can change without touching acceptance tests.
* **Explicit, reviewable versioning.** A spec change reaches a service only through a bump PR whose diff shows exactly
  what changed.
* **SIT stops being a hope.** Every rollout is checked.

### Downsides and costs

| Downside | Mitigation in this design |
| --- | --- |
| **More moving parts**: a third repo, a runner image, version pins, more Renovate config | Renovate automates the moves; tasks are one PR each |
| **Slower inner loop** than in-process tests | Singleton containers per run; unit tests (T03) keep the fast loop in the service repo |
| **Harder debugging** across a container boundary | Allure steps per DSL call; container logs on failure; mechanism tests stay in the service |
| **Spec and service versions can skew** | Deliberate: pins make skew explicit, and the bump PR is where it's resolved |
| **The DSL is a product to maintain** | Builder role owns it; reviewer checklist guards drivers against hiding failures |
| **Async flakiness** (Kafka) | One consumer per topic per run; bounded polls; "don't raise a timeout to make a spec pass" |
| **Shared environments** (containers, SIT) | Aliasing every ID; no shared seeds; ephemeral namespaces later if contention appears |
| **SIT failures are detected after rollout** | Accepted for SIT; gate promotion to later environments on the SIT result |
| **A spec can't easily set up states only reachable internally** | Intended pressure: if a state can't be reached through the public interface, either clients can't reach it either, or the API is missing something (raise it as a service task) |
| **Process overhead** for small changes | Most service changes don't touch specs; a spec bump is a Renovate PR |
| **Pending-spec lifecycle needs discipline** | The red-check makes un-pending a signal, not a memory exercise |

---

## 17. Using this pattern elsewhere

### 17.1 When it fits

* Services with a **narrow, observable interface** (REST, a few topics). ddd-lab has two services, one flow, and
  everything visible through REST and two topics, so specs never need to touch storage.
* **Images built per commit**, or a willingness to build them (T04 is a prerequisite).
* An **environment that's deployed continuously** (SIT) for the subsystem tier.
* Teams that want **specs owned separately from code**, especially with coding agents in the loop.

It fits less well where most behaviour is only observable through a database, a UI, or third parties you can't fake.

### 17.2 Preconditions checklist

1. Service tests are **trustworthy** first: no sleeps, shared fixtures, three green runs in a row (T01). A flaky
   suite can't be a contract.
2. **One image per commit**, and the release **promotes** it rather than rebuilding (T04).
3. A **public error contract** (RFC 9457 with stable codes) so specs assert outcomes, not text (T14).
4. **Event schemas** with one owner, or a plan for them (T20).
5. **Branch protection** on every repo: PRs only, required checks (T05).

### 17.3 Steps, in order

1. Fix test foundations in the service repo (Phase 1).
2. Create the spec repo: tiers, `@Pending`, aliasing, CODEOWNERS on `specs/`, a reviewer checklist (T06).
3. Build the component environment for **one** service and the drivers it needs (T07–T08).
4. Write the green specs that prove the harness, then break the image on purpose and watch them go red (T09).
5. Add the red-check, then wire the component specs into that service's CI behind a pinned version (T10–T11).
6. Only now write red specs as `@Pending` and hand them to implementers (T13–T15).
7. Add the subsystem tier: runner image, post-deploy job (T17–T19).
8. Contracts and reliability specs; prune superseded service tests last (T20–T25). **Delete nothing until its
   replacement spec is green.**

### 17.4 Adapting to Jenkins

| ddd-lab (GitHub Actions + Argo CD) | Jenkins shop |
| --- | --- |
| `build` job builds `sha-` image and runs component specs | One multibranch pipeline: *Build and Test* → *Image* → *Acceptance (component)*; the agent needs Docker for Testcontainers |
| `release` + `image` jobs | *Release* and *Promote* stages on `main` only |
| Spec repo checked out at `acceptance.version` | `checkout` of the spec repo at the tag in that file, read-only credentials |
| Argo CD PostSync Job | With push-based deploys: a *Post-deploy acceptance* stage that runs the runner image against the environment, and fails the deploy pipeline. With Argo CD: unchanged. |
| Allure to GitHub Pages | Allure Jenkins plugin |
| Renovate bumps `acceptance.version` | Unchanged; Renovate is CI-agnostic |

### 17.5 Anti-patterns to reject in review

* A spec that reads the database "just to check".
* A driver that catches an exception and returns empty.
* Raising a poll timeout to make a spec pass.
* A fixed SKU or order ID that skips aliasing.
* `@Disabled` instead of `@Pending("reason")`.
* Asserting on an error's `detail` text.
* The implementer "adjusting" a spec in a service PR. They can't: the spec repo is read-only to them. If a spec looks
  wrong, they stop and say why.

---

## 18. Open points

* **Version promotion detail.** Release images carry `APP_VERSION`, so `:<version>` and `sha-<commit>` have different
  digests but identical layers (T04 decision). The `revision` label is the link.
* **Allure results from SIT**: PVC or GitHub Pages is decided in T19.
* **Ephemeral environments** per PR are deferred until SIT contention shows up.
* **Inventory-service error contract** is out of T14's scope; it becomes a task once inventory error specs exist.
* **Gating later environments** on SIT results, if a pre-production environment is added.

---

*Sources: `docs/atdd/design.md` and `docs/atdd/tasks.md` in `ddd-microservices-lab`;
`.github/workflows/inventory-service-ci.yml` (service repo); `renovate.json`, `environments/sit/`, `charts/` (deploy
repo). The PDF next to this file is generated by `build-pdf.sh`.*
