# ADR 0002 — REST for commands, Kafka for projections, outbox for publishing

**Status:** accepted · 2026-12-01

## Context

The brief names both REST/HTTP and Kafka and asks which should be used for what, and
for that decision to be defensible. Claims processing is long-running: a claim can sit
with a claimant for days. The temptation is to reach for the broker everywhere because
it is the more interesting technology.

## Decision

### Synchronous REST for anything a human waits on

Submitting a claim, fetching a claim, listing claims, the officer queue, taking
ownership, requesting and providing information, settling, rejecting.

The test is: **does the caller need an authoritative answer to proceed?** If a command
were fire-and-forget, the UI would have to poll to discover whether its own command was
even accepted — a worse system, not a more modern one. Specifically:

- claim submission must return the claim reference and reject invalid input immediately;
- taking ownership of a claim is contended, and the officer must learn whether they won it;
- a settle or reject is a decision, and must be accepted or refused, never "maybe".

### Kafka for reactions, fan-out and projections

One topic, `claims.events`, **keyed by claim id** so ordering is guaranteed per claim
while different claims process in parallel. Event types are the values of
`ClaimEventType`, which makes them a published contract rather than an internal detail.

Consumers:

1. the workload and exposure projector — officer queues, ageing and SLA buckets,
   outstanding liability by market and product line;
2. the notification dispatcher — information requests and decisions.

The test is: **is this a reaction rather than part of the user's critical path?** These
must not be able to fail the user's command, they fan out to independent consumers, and
replaying the topic rebuilds every projection from scratch. That replay property is the
actual payoff.

### Transactional outbox for publishing

The event row is written in the **same transaction** as the state change; a background
drainer publishes it to Kafka. `Claim` already records an event for every change as a
side effect of behaviour, so the outbox is a persistence concern rather than something
callers have to remember.

## Consequences

- A claim's state and its history can never disagree, even if the broker is down. The
  relational write model remains the system of record; Kafka is a transport.
- Delivery is **at-least-once**, so consumers must be idempotent — projections are
  applied by event id.
- Read models are eventually consistent. The UI therefore updates optimistically from
  the command's own response (served from the write model, strongly consistent) and
  refreshes dashboards separately. The rule: *never let a stale dashboard look like a
  lost command.*
- Dual infrastructure locally (Postgres and a Kafka API), handled by Compose.

## Alternatives considered

**Kafka as the transport for commands too.** Rejected: see above — the caller loses the
ability to learn that its command was rejected.

**No broker; project synchronously in the same transaction.** Simpler, and genuinely
defensible at this size. Rejected because the brief asks for Kafka and because the
read side is the one boundary that is real today: it has different consistency needs
and different scaling characteristics from claim mutation.

**Event sourcing as the system of record.** Rejected for this time budget. Events are
recorded and published, but the relational model is authoritative. Claiming event
sourcing here would be claiming something not built.

**Publishing after commit without an outbox.** Rejected: a crash between commit and
publish silently loses an event, and the projections drift with nothing to detect it.
The outbox is roughly forty lines and removes the failure mode entirely.
