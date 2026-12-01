# Design Decisions

Short answers to the questions the brief asks, in point form. Longer reasoning lives in
[docs/architecture-plan.md](docs/architecture-plan.md) and [docs/adr/](docs/adr).

Honest status first, so nothing below is read as a claim about finished work:

- **Built and verified:** domain model, lifecycle state machine, persistence, REST API,
  Kafka outbox and publishing, read-model projector, manager dashboard.
- **Not built:** the Angular frontend, the officer queue view, ageing/SLA buckets.
- Where an answer describes something unbuilt, it says so.

---

## 1. What are the core entities? How do they relate?

**Claim** — the aggregate root, and the only thing with behaviour.

- Holds the claimant's details, the incident, the current status, the assigned officer,
  the reserve and the settlement.
- Every change goes through a method on it (`assign`, `assess`, `settle`...). No setters.
- Owns everything below it. Nothing else may modify them.

**ClaimEvent** — one thing that happened to a claim. Append-only.

- Does four jobs: audit trail, the claimant's progress timeline, the source of Kafka
  messages, and the outbox itself.
- Numbered per claim (`sequenceNo`), which later turns out to be what makes the read
  model idempotent for free.

**InformationRequest** — a question an officer asked the claimant, and the answer.

- Separate from the claim because it has its own lifecycle: asked, due, answered.

**Value objects** (no identity of their own): `ClaimReference`, `Claimant`, `Money`,
`Market`, `ProductLine`, `Actor`.

**ClaimSummary** — the read model. One row per claim, built only from events.

- Deliberately **no foreign key** to the claim table, so the read side could move to its
  own database.

**How they relate:** one Claim has many ClaimEvents and many InformationRequests. A
ClaimSummary mirrors a Claim but is derived, never authoritative.

**What is deliberately *not* an entity:** Policy and Customer. Both belong to systems
that already exist in a real insurer. The claim holds a policy number and does not
pretend to own policy data.

---

## 2. One service or more than one?

**One deployable: a modular monolith with enforced seams.**

Why one:

- The team is one person and the clock is hours. Distributed systems cost network
  failure handling, deployment choreography and debugging across logs — all paid up
  front, before any feature works.
- Separate services for a domain this size would be the harder thing to defend, not the
  more impressive one.

Why *seams* anyway:

- Modules are `shared`, `claims`, `workload` (read side), with `intake` and
  `notifications` planned.
- The read side already talks to the write side **only through events**. It never queries
  claim tables.
- So extracting `workload` into its own service is a deployment change, not a rewrite —
  the boundary is already real, not aspirational.

**What would drive splitting it later:** a part needing to scale differently (dashboards
read far more than claims are written), or a different team owning it.

---

## 3. What is synchronous? What is event-driven?

**REST — anything a user waits for an answer to:**

- Report an incident → the claimant needs their reference number now.
- Take ownership of a claim → two officers may race; the loser must be told.
- Assess, settle, reject → a decision must be accepted or refused, not queued.
- Any read of a single claim.

Rule: if the caller cannot act without the outcome, it is synchronous.

**Kafka — facts that have already happened, sent to things that react:**

- Read-model projection (officer queue, manager dashboard).
- Workload and exposure figures.
- Notifications (planned, not built).

Rule: if the work is a *consequence* and the user does not wait for it, it is an event.

**Why not Kafka in the request path:** it would add latency and a new failure mode in
exchange for nothing. A broker included only because the brief mentions it reads worse
than no broker at all.

**Consequence worth stating:** the app starts and works with the broker down. Claims can
be reported and assessed; events queue in the outbox and publish when it returns.

---

## 4. What is the frontend/backend contract, and who defines it?

**The backend defines it.** The frontend is a consumer.

- One definition of what a claim is and what may be done to it, enforced where the rules
  actually live.
- A frontend-defined contract would mean business rules drifting into TypeScript.

The mechanism that makes this more than a slogan:

- Every claim response carries **`allowedActions`**, computed from the server's state
  machine.
- The UI renders the buttons the API says are available — it does **not** re-implement
  the lifecycle.
- A refused transition returns **409** *and lists the actions that would have been
  legal*, so a client that raced can recover without guessing.

**Not done:** an OpenAPI document and a generated client. Planned, cut for time. Without
it the contract is enforced by the server but not machine-checked at the frontend build,
which is a real gap.

---

## 5. How is the async nature handled across both tiers?

**Backend — transactional outbox:**

- A state change and its event are written **in the same database transaction**.
- A timer publishes unpublished events to Kafka, then marks them published.
- `for update skip locked`, so two instances publish different rows rather than the same
  ones.
- Delivery is **at-least-once** by design. Making the send and the mark atomic would need
  transactions spanning Postgres and Kafka.

**The cheap trick that pays for it:**

- Each claim's events are already numbered.
- The projection stores the last sequence number it applied and ignores anything at or
  below it.
- One integer column, and duplicate delivery stops being a problem anywhere else — no
  dedup store, no processed-message table.
- Keying the topic by claim id keeps a claim's history in one partition, so ordering is a
  property of the transport.

**Frontend (designed, not built):**

- Reads are eventually consistent, so the dashboard response carries **`asOf`** — the
  staleness is visible rather than implied.
- A claim detail view reads the write model directly, so a user never sees their own
  action fail to appear.
- Polling, not websockets: a claim is not a chat.

---

## 6. What does a claims officer need to see?

Built — `GET /api/manager/dashboard` (open to officers and managers):

- **Open claims**, and how many are **unassigned** — the pool to pick from.
- **Pipeline by status** — where the backlog actually sits. A large `INFO_REQUESTED`
  figure means it is waiting on *claimants*, not on staff, which is a different problem
  with a different fix.
- **Workload per officer** — claim count **and** reserve under management. Deliberately
  both: twenty small motor claims and two large property claims are not the same
  workload, and a queue balanced on count alone hands one officer all the hard ones.

Not built, and would come next:

- A filterable, sortable queue view (by market, product line, age).
- **Ageing and SLA buckets** — how long claims have sat, and which are about to breach.
  This is the biggest gap for an officer; it is a read-model query, not new architecture.
- Reassignment between officers (needs a team model).

---

## 7. What does the system need to know about liability exposure?

**Outstanding reserve on open claims**, which is what the insurer currently expects to
pay out and has not yet.

- Each claim carries a **reserve**, set on submission and revised at assessment.
- Exposure = sum of reserves where the claim is still open.
- **Grouped per market, never summed across markets.** Each market reserves in its own
  currency and this build has no FX, so a grand total would mean adding ringgit to
  Australian dollars. Leaving it un-summed shows the gap instead of hiding it in a
  headline number.
- Closed claims keep their reserve figure rather than having it zeroed — "what did we
  reserve against this at the end" is worth being able to answer. They leave the exposure
  number via the query, not by discarding data.
- `claimOpen` is **published by the write side**, not inferred by consumers. If each
  consumer kept its own copy of "which statuses are terminal", the day a new terminal
  status is added every copy is wrong and exposure is silently overstated.

Not built: historical exposure over time, reserve-vs-settlement accuracy, incurred-but-not-reported.

---

## 8. What I prioritised, and why

Order built: **plan → domain → persistence → REST → events and read model.**

- The brief says start with the backend and that a well-built backend beats a rushed
  attempt at both tiers. So the frontend was the planned casualty from the start, not an
  accident.
- The domain went first because it needs no infrastructure — it was finished and tested
  while Docker was still refusing to start.
- The lifecycle state machine got the most care. It is the one place business rules live,
  and everything else defers to it.

What was cut, with reasons, in [docs/architecture-plan.md](docs/architecture-plan.md) §8 —
the largest: real authentication, document upload, payment disbursement, multi-currency,
dead-letter topology, and the frontend.

**Two bugs worth knowing about**, both found by running the system rather than reading it,
and both written up in [AI-JOURNAL.md](AI-JOURNAL.md):

- A lazy-loading fault that made a retried submission return HTTP 500 (entry 19a).
- A Spring self-invocation that meant `@Transactional` never applied, so the outbox
  republished every event every second — while the idempotent consumer kept the read
  model perfectly correct and hid it completely (entry 23).
