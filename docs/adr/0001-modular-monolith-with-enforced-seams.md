# ADR 0001 — A modular monolith with enforced seams, not microservices

**Status:** accepted · 2026-12-01

## Context

The platform serves three audiences (claimants, claims officers, managers) across six
markets. The brief asks explicitly whether the backend is one service or more than one,
and what drives that decision.

The domain model is not yet proven. This is the first cut of the claim lifecycle, and
the boundaries between intake, assessment and reporting are hypotheses rather than
observations.

## Decision

One deployable Spring Boot service, internally divided into modules with enforced
boundaries:

| Module | Responsibility |
|---|---|
| `shared` | cross-cutting value types (market, product line, actor, money) |
| `claims` | the claim aggregate, its lifecycle, and the write side |
| `intake` | the claimant-facing surface |
| `workload` | officer queue and manager read models |
| `notifications` | outbound claimant communication |

The rules: no cross-module entity references, and the only permitted cross-module
coupling is a published domain event.

The read side (`workload`) is additionally separated by an **event** boundary rather
than a method call, so it can be extracted into its own service without touching the
write path.

## Consequences

- One `docker compose up`, one deployable, one transaction manager. Local development
  and debugging stay cheap, which matters more than architectural fashion at this size.
- Claim state changes are a single ACID transaction. No distributed transaction, no
  saga, no compensating actions for the core write path.
- Module boundaries are enforced by convention plus review, not by the compiler. A
  multi-module Maven build would enforce them at compile time; that is the natural next
  step and is mechanical precisely because the package boundaries already hold.
- Extraction of `workload` into its own service requires no change to the write side,
  because it already consumes events rather than calling in.

## Alternatives considered

**Microservices per bounded context (intake / assessment / reporting).** Rejected. It
buys distributed transactions, cross-service debugging, N deployables and a slower
local loop, and pays for none of it at this scale. Splitting on unproven seams means
the expensive-to-move boundaries land in the wrong places.

**A single undifferentiated application.** Rejected. It is the same amount of work
today and leaves no seam to extract along later. Naming the modules costs nothing now
and is the whole difference between a monolith and a mess.

## What would change this decision

Separate teams owning intake versus assessment, or per-market regulatory isolation
requiring independent deployment. Both are organisational facts, not technical ones —
which is the honest answer to "why not microservices".
