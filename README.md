# Claims Platform

A claims intake and assessment platform: claimants report incidents and track them,
claims officers pick up and assess work, managers see workload and outstanding
liability exposure.

Built as a take-home assessment. Not affiliated with, branded as, or containing any
material from any insurer. All data is synthetic. **Not deployed publicly.**

---

## Status

This is a time-boxed build (3h target, 5h cap). What exists is listed here honestly,
and the commit history shows the order it was built in.

| Area | State |
|---|---|
| Claim domain model and lifecycle state machine | done, 30 unit tests |
| Persistence — JPA, Flyway, PostgreSQL | done, verified against a live database |
| REST API — claimant and officer surfaces | done, verified end to end by `scripts/smoke-test.sh` |
| Kafka outbox, event publishing, read-model projector | done, verified against a live broker, 10 unit tests |
| Manager dashboard - exposure, pipeline, officer workload | done, served off the projection |
| Officer queue view, ageing and SLA buckets | not built - on the cut list |
| Angular frontend | not started |

**40 unit tests in total**, none of which need a database or a broker: the domain and the projection rules are both pure, so `./mvnw test` passes on a clean clone with nothing installed.

Deliberate non-goals are listed in [docs/architecture-plan.md](docs/architecture-plan.md), §8.
They are decisions, not omissions. The largest are real authentication, document
upload, payment disbursement and multi-currency.

## Stack

- **Backend** — Java 17, Spring Boot 4.2, Maven (wrapper committed; no global install needed)
- **Database** — PostgreSQL, schema owned by Flyway, Hibernate set to `validate`
- **Messaging** — Kafka API, for domain events and read-model projection
- **Frontend** — Angular

## Running

### Tests

The domain layer has no infrastructure dependencies, so its tests run with nothing
else installed:

```
cd backend
./mvnw test
```

(On Windows, `.\mvnw.cmd test` from PowerShell.)

**If the first wrapper run fails on Windows** with `Rename-Item ... Access to the path
... is denied` and `Cannot start maven from wrapper`, run it again. The wrapper downloads
Maven to a temp directory and renames it into `~/.m2/wrapper/dists`, and that rename can
lose a race with a virus scanner holding the extracted folder open. The download has
already completed by that point, so the second run finds the cache and succeeds. Observed
once on Windows 11; the retry worked and no change to the committed `mvnw.cmd` was made
for it, because a local scanner's timing is not something to encode in the repository.

`mvnw` (Git Bash, WSL, Linux, macOS) and `mvnw.cmd` (PowerShell, cmd) keep separate cached
copies of the distribution - they derive the cache key differently - so the first run of
each downloads once.

### The application

Needs Docker running.

```
docker compose up -d          # PostgreSQL on 5432, Redpanda on 9092
cd backend && ./mvnw spring-boot:run
```

The API listens on `http://localhost:8080`. Flyway creates the schema on first start.

The application starts without the broker: REST carries everything a user waits for, so
claims can be reported and assessed with Kafka down. Events accumulate in the outbox and
publish when the broker returns - which is the behaviour the outbox exists to provide, and
it was observed rather than assumed, since the first events on the topic were written
during a slice when no broker existed yet.

### Seeing it work

```
./scripts/smoke-test.sh
```

Walks one claim from report to settlement, checks that the refusals refuse — settling
before assessment, reading someone else's claim, calling an officer endpoint as a
claimant, calling anything unidentified — proves a retried submission returns the original
claim, and then polls the manager dashboard until the read model catches up, which
exercises the whole asynchronous path: outbox, broker, projector, projection.

### Identity during development

Authentication is **stubbed**: every request carries its identity in two headers.

```
-H "X-User-Id: a.claimant@example.com" -H "X-User-Role: CLAIMANT"
-H "X-User-Id: officer-7"              -H "X-User-Role: OFFICER"
```

Roles are `CLAIMANT`, `OFFICER`, `MANAGER`, `SYSTEM`. This is confined to a single
argument resolver so that real authentication replaces one class — see
`shared/web/ActorArgumentResolver`.

## The API

Claimant:

| Method | Path | Purpose |
|---|---|---|
| `POST` | `/api/claims` | report an incident (honours `Idempotency-Key`) |
| `GET` | `/api/claims/mine` | my claims |
| `GET` | `/api/claims/{reference}` | track one claim, with its timeline |
| `POST` | `/api/claims/{reference}/information` | answer the outstanding question |
| `POST` | `/api/claims/{reference}/withdrawal` | withdraw |

Claims staff:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/officer/claims/{reference}` | full claim |
| `POST` | `/api/officer/claims/{reference}/assignment` | take ownership |
| `POST` | `/api/officer/claims/{reference}/information-requests` | ask the claimant something |
| `POST` | `/api/officer/claims/{reference}/assessment` | record assessment, revise reserve |
| `POST` | `/api/officer/claims/{reference}/settlement` | settle |
| `POST` | `/api/officer/claims/{reference}/rejection` | reject (reason required) |
| `POST` | `/api/officer/claims/{reference}/reserve` | revise outstanding liability |

Managers and claims staff:

| Method | Path | Purpose |
|---|---|---|
| `GET` | `/api/manager/dashboard` | open claims, unassigned count, outstanding liability per market, pipeline by status, workload per officer |

Served entirely from the event-fed read model, so refreshing it cannot slow down a
claimant reporting an incident. The figures are eventually consistent by about one outbox
poll, and the response carries `asOf` so the staleness is visible rather than implied.
Outstanding liability is reported per market and never summed across them: each market
reserves in its own currency and this build has no FX, so a grand total would mean adding
ringgit to Australian dollars.

Responses carry `allowedActions`, computed from the server's state machine, so the
frontend renders the actions it is told are legal rather than re-implementing the
lifecycle. A refused transition returns `409` and lists the actions that *were*
available.

## Time spent

Target was 2-3 hours with a 5-hour cap. This took roughly **4h45m**, counted from
starting on the plan to stopping work - inside the cap, over the target.

| Block | Work |
|---|---|
| ~0:00-0:25 | read the brief, wrote the plan and the cut list |
| ~0:25-1:10 | scaffold; lost time to a non-existent Boot version from the generator and a TLS quirk |
| ~1:10-2:00 | domain model, lifecycle state machine, 30 unit tests |
| ~2:00-3:10 | persistence, Flyway, REST surfaces; lost time to a stopped Docker daemon |
| ~3:10-3:35 | found and fixed a lazy-loading bug on the retry path |
| ~3:35-4:20 | outbox, Kafka, projector, manager dashboard; found and fixed a self-invocation bug |
| ~4:20-4:45 | design answers document, verification, close-out |

Declared rather than implied, because the commit timestamps cannot evidence it — the
early commits were made retrospectively in build order, which is recorded in
[AI-JOURNAL.md](AI-JOURNAL.md), entry 20. The toolchain problems are counted as working
time; they produced no code but they were real engineering hours.

Narrowing the final slice was a deliberate choice to stay inside the cap. The officer
queue view, ageing and SLA buckets, and a dead-letter topic were cut with reasons rather
than attempted badly.

## Documentation

- [RUN.md](RUN.md) — step-by-step startup, from switching the laptop on
- [DECISIONS.md](DECISIONS.md) — short answers to the questions the brief poses, in point form
- [docs/architecture-plan.md](docs/architecture-plan.md) — scope, architecture, trade-offs, and the cut list
- [docs/adr/](docs/adr) — the decisions, one page each
- [AI-JOURNAL.md](AI-JOURNAL.md) — how AI tooling was used, challenged and overridden

## Layout

```
backend/
  src/main/java/com/claimsplatform/
    shared/              cross-module value types (Market, ProductLine, Actor, Money)
    shared/web/          stubbed identity, error mapping, CORS
    claims/domain/       the claim aggregate and its lifecycle — the core of the system
    claims/application/  one transaction per command, and the clock
    claims/persistence/  repository and claim-reference allocation
    claims/api/          REST controllers and payloads
    claims/messaging/    outbox drainer, Kafka publisher, topic declaration
    shared/events/       the published event contract - the only thing both sides share
    workload/            the read model: projector, projection, manager dashboard
  src/main/resources/db/migration/   Flyway schema
docs/        architecture plan and ADRs
scripts/     smoke test
```
