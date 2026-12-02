# Claims Platform — Scoping & Architecture Plan

Status: **signed off and built** — see §11 for what landed and what was cut
Assessment: graduate take-home, full-stack developer
Time budget: 3h target, 5h hard cap (actual: ~4h45m, see README)

This document is the plan I intend to build to, and the record of the decisions I
expect to defend in the walkthrough. It is deliberately explicit about what is
**not** being built and why — the cut list is part of the deliverable.

---

## 1. Problem, restated

Three user groups, one fragmented process:

| Who | Needs | Today |
|---|---|---|
| Claimant | report an incident, see where their claim is, answer follow-up questions, get a decision | phone/email, zero visibility |
| Claims officer | pick up work, assess it, progress to settlement or rejection | shared inboxes, spreadsheets |
| Manager | real-time view of outstanding claims and liability exposure | nothing |

The hard part is not CRUD. It is that **claims processing is long-running and
asynchronous**, and both tiers have to be honest about that: the claimant must
never be shown something that implies synchronous resolution, and the officer must
never be shown a queue so stale that it causes double-handling.

That observation drives most of what follows.

---

## 2. Domain model

Core entities and relations:

- **Claim** — the aggregate root and the only transactional boundary.
  `ClaimId`, `ClaimReference` (human-readable, e.g. `CLM-MY-2026-000123`),
  `Market` (one of six), `ProductLine` (Motor | Property), `PolicyNumber`,
  claimant contact details, `IncidentDate`, `ReportedAt`, description, location,
  `Status`, `AssignedOfficerId` (nullable), `ReserveAmount`, `SettlementAmount`,
  `DecisionReason`, `RowVersion` for optimistic concurrency.
- **ClaimEvent** — append-only log of every transition: what changed, who did it,
  when, why. This is the audit trail *and* the claimant's progress timeline *and*
  the input to the read models. One cheap table, three jobs.
- **InformationRequest** — officer asks the claimant for something; `Open` until
  fulfilled, carries the prompt, the response and a due date. This is what makes
  the back-and-forth modellable rather than buried in free text.
- **User** — `Claimant | Officer | Manager`, plus market. Minimal by design (§8).
- **Policy** — *external*. Modelled as an interface with an in-memory fake, because
  in reality it lives in another system and pretending otherwise hides a real seam.

Liability exposure is deliberately **not** an entity. It is derived from reserves
on open claims, projected from events (§4), so it is always reconstructable and
never a number someone has to remember to update.

### Claim lifecycle

A single explicit state machine, enforced in the domain layer — not by the UI, and
not by whichever endpoint happens to be called:

```
Submitted ──assign──▶ Assigned ──request-info──▶ InfoRequested
                         │  ▲                          │
                         │  └────────provide-info──────┘
                         │
                         ├──assess──▶ Assessed ──settle──▶ Settled   (terminal)
                         │                       └─reject──▶ Rejected (terminal)
                         └───────────withdraw───────────▶ Withdrawn   (terminal)
```

Illegal transitions throw. The allowed-transition table is the single most
test-worthy thing in the codebase, so it gets real unit tests (§7).

---

## 3. Service boundaries: one service or several?

**Decision: a modular monolith — one deployable, with enforced internal module
boundaries — plus a read side fed asynchronously.**

Modules: `Claims` (domain + write side) · `Intake` (claimant-facing) · `Workload`
(officer queue + manager read models) · `Notifications`. Rules: separate projects,
no cross-module entity references, and the only cross-module coupling permitted is
a published domain event.

Why, and the trade-off I am accepting:

- Splitting into microservices before the domain model is proven buys distributed
  transactions, cross-service debugging and a slow local dev loop, and pays for
  none of it at this scale.
- But the seams are **named and enforced**, so extraction later is mechanical
  rather than archaeological.
- The one boundary that is genuinely real today is the **read side**: officer
  queues and manager dashboards have different consistency requirements (eventual
  is fine) and a different read/write ratio from claim mutation. So it already
  sits behind an event boundary and could be lifted into its own service without
  touching the write path. That is where I would split first, and I can say why.

What would change my answer: separate teams owning intake vs assessment, or
per-market regulatory isolation. Both are organisational facts, not technical
ones — which is rather the point.

---

## 4. Synchronous vs event-driven

Both are required by the brief; using each where it does not belong is the trap.

**REST/HTTP — anything a human waits on and needs an authoritative answer to:**

| Operation | Why synchronous |
|---|---|
| `POST /claims` | claimant needs the claim reference *now*; validation must be immediate |
| `GET /claims/{ref}` | claimant tracking |
| `GET /claims/mine` | claimant's claim list |
| `GET /officer/queue` | officer needs the current pool |
| `POST /claims/{id}/assign` | contended — the officer must learn whether they *won* the claim |
| `POST /claims/{id}/info-request`, `…/info-response` | needs validation feedback |
| `POST /claims/{id}/settle`, `…/reject` | a decision; must be accepted or rejected, never "maybe" |

If a command were fire-and-forget, the UI would have to poll to discover whether
its own command was even accepted. That is a worse system, not a more modern one.

**Kafka — reactions, fan-out and projections.** Single topic `claims.events`,
**keyed by ClaimId** so per-claim ordering is guaranteed while different claims
process in parallel. Events: `ClaimSubmitted`, `ClaimAssigned`,
`ClaimStatusChanged`, `ReserveChanged`, `InformationRequested`,
`InformationProvided`, `ClaimSettled`, `ClaimRejected`.

Consumers:

1. **Workload/exposure projector** → officer queue counts, ageing/SLA buckets,
   outstanding liability by market and product line.
2. **Notification dispatcher** → "we need more information", "a decision has been
   issued". Logs intent; actual delivery is cut (§8).

Why these are events: they are not on the user's critical path, they must not be
able to fail the user's command, they fan out to multiple independent consumers,
and replaying the topic rebuilds every projection from scratch. That last property
is the actual payoff, and it is why I am not using Kafka as an RPC transport.

**Publishing: transactional outbox.** The event row is written in the *same
transaction* as the state change; a background drainer publishes it to Kafka.
Roughly forty lines, and it buys the thing that matters: a claim's state and its
history can never disagree, even if the broker is down. Delivery is at-least-once,
so consumers are idempotent (projected by event id).

---

## 5. Contract between frontend and backend

**The backend owns the contract, expressed as OpenAPI generated from the API
surface; the Angular client is generated from that spec at build time.**

Rationale: the contract belongs to whoever owns the invariants. Generating the
client turns contract drift into a build failure rather than a runtime surprise,
and deletes a whole category of hand-written DTO bugs. The generated spec is the
artifact both sides review.

Considered and rejected: spec-first/design-first. It is the better answer for
parallel multi-team work and the wrong answer for a solo sprint — the setup cost
buys coordination I do not need.

### Handling async across the tiers

- Commands respond from the **write model** (strongly consistent), so the UI can
  update optimistically from the command's own response. Dashboards and queues
  refresh separately off the **projection** (eventually consistent). The rule:
  *never let a stale dashboard look like a lost command.*
- Status is a first-class field rendered as a timeline, so the claimant sees
  progress rather than a spinner and a promise.
- **Idempotency key** on claim submission, so a retried POST does not create a
  duplicate claim.
- **Optimistic concurrency** (version / `If-Match`) on transitions, so two officers
  cannot both settle the same claim.
- Live updates: polling on an interval plus refresh-on-command for this build. SSE
  is the right end state and is a documented next step, not a pretend one.

---

## 6. What an officer and a manager actually need

**Officer queue** — unassigned pool filtered by market and product line, showing:
claim reference, product line, market, reported date, **age against SLA**, reserve
amount, and whether information is outstanding (i.e. whose turn it is — ours or the
claimant's). Default ordering: SLA-breach risk, then value, then age. Plus "my
claims" with the same fields and the next action.

**Manager** — open claims per officer, ageing distribution, throughput
(settled/rejected per period), average cycle time, and **outstanding liability
exposure**: the sum of current reserves across all non-closed claims, broken down
by market, product line and status, alongside settled-to-date.

Reserve is set at triage from a per-product-line default and is revisable by the
officer; every revision is a `ReserveChanged` event. Exposure is therefore derived,
auditable and reconstructable — which is the property an insurer's finance function
actually needs from this number.

---

## 7. Build order

Sequenced so that stopping at *any* point leaves something coherent and demoable.

1. Repo scaffold, `docker compose` (API + Postgres + Redpanda), journal and ADR skeletons.
2. Domain: entities, state machine, **unit tests on the transition rules**, persistence, migrations.
3. REST endpoints per §4, OpenAPI exposed.
4. Outbox + publisher + projector consumer; dashboard endpoints served off the projection.
5. Angular: claimant submit form, claim tracker timeline, officer queue + claim detail with actions.
6. Manager dashboard; README and walkthrough notes.

Tests are concentrated on the state machine and the projector — the invariants, and
the thing that is hard to eyeball. I am not chasing coverage, and I will say so.

### Time budget

| Window | Work |
|---|---|
| 0:00–0:20 | scaffold, compose, docs skeleton |
| 0:20–1:20 | domain + state machine + tests + persistence |
| 1:20–2:00 | REST + OpenAPI |
| 2:00–2:40 | outbox, Kafka, projector, dashboard endpoints |
| 2:40–3:20 | Angular: submit, tracker, officer queue |
| 3:20–3:50 | manager dashboard, README, tidy |
| → 5:00 | reserve for integration pain |

Per the brief, the backend gets the majority of the time: a well-built backend with
a partial frontend is the explicitly better outcome, so the frontend is where I cut
if the clock goes against me.

---

## 8. Explicitly not building

Each of these is a decision, not an oversight.

- **Real authentication/authorisation** — role and user come from a stubbed header
  with a UI switcher. First thing I would fix; it plugs in as JWT plus per-market
  claims-based authorisation at the API boundary.
- **Document upload and storage** — metadata only. A real implementation needs
  object storage, malware scanning and a retention policy; a fake one is misleading.
- **Payments and settlement disbursement**, reinsurance, recovery/subrogation,
  fraud scoring.
- **Multi-currency** — exposure reported in a single currency. Across six markets,
  FX and per-market reserving rules are a genuine problem; I am naming it rather
  than solving it badly.
- **Notification delivery** — the consumer logs intent; no email/SMS provider.
- **Policy system integration** — interface plus in-memory fake.
- **Event sourcing as the system of record** — events are published and audited,
  but the relational write model is the source of truth. Straight about that rather
  than claiming event sourcing I have not built.
- **Resilience depth** — simple retry and log; no dead-letter topology, no circuit
  breakers. Named as a gap.
- i18n, deep accessibility, responsive polish, CI pipeline.

---

## 9. Process and deliverables

- `git init` from the first step; commits after each coherent slice so the history
  shows the real development order (domain → API → events → projections → UI), not
  a single dump. Solo sprint runs on `main`; a team flow would be short-lived
  branches and PRs, and I will say that rather than fake it.
- `AI-JOURNAL.md` at the root, appended **as I go**: what I asked, what I accepted,
  what I challenged, what I overrode, and why. Honest, not retrofitted — the panel
  probes this.
- Short ADRs in `docs/adr/`: modular monolith, REST vs Kafka, contract ownership.
- `README.md`: one-command local start, how to switch personas, what is stubbed.
- **No public hosting. No Chubb branding, proprietary material or real data.**
  Neutral styling and synthetic seed data throughout.

---

## 10. Decisions taken

1. **Backend: Java 17 + Spring Boot 4.2, built with a committed Maven wrapper.**
   Decided. Chosen over .NET on the only ground that matters here — which stack
   stands up to line-by-line questioning in the walkthrough.
   See [ADR 0004](adr/0004-java-spring-boot.md).
2. **Store and broker: PostgreSQL (Flyway-managed) + Redpanda** for the Kafka API,
   because it starts in seconds locally. Proceeding on this; say the word for SQL
   Server or stock Kafka instead.
3. **If the clock bites, the officer queue is the frontend that survives**, over the
   claimant tracker — the workload reasoning is the harder half of the brief.
   Proceeding on this.

## 11. Progress against §7

| Step | State |
|---|---|
| 1. Repo, scaffold, docs skeleton | done |
| 2. Domain, lifecycle, unit tests | done — 30 tests, needing no database or broker |
| 2b. Persistence and migrations | done — JPA, Flyway, `ddl-auto: validate` passing against live Postgres |
| 3. REST (claimant + officer commands) | done — full lifecycle verified end to end |
| 3b. OpenAPI document and generated client | not started |
| 4. Outbox drainer, Kafka, projector | done - verified against Redpanda: 35/35 events published, exactly one message per event |
| 4b. Manager dashboard | done - exposure, pipeline and officer workload, served off the projection |
| 4c. Officer queue view, ageing and SLA buckets | cut for time - see §8 |
| 5–6. Angular | not started |

One refinement to §4 since it was written: there is **no separate outbox table**. The
claim event log carries a `published_at` column and serves as the outbox, which removes
a duplicated write. See [ADR 0002](adr/0002-rest-for-commands-kafka-for-projections.md).
