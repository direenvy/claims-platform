# ADR 0003 — The backend owns the API contract

**Status:** accepted · 2026-12-01

## Context

The brief asks what the contract between frontend and backend is, and who defines it.
Both tiers are built by one person here, which makes it tempting to leave the contract
implicit — and that is exactly how DTO drift becomes a runtime bug instead of a build
failure.

## Decision

The backend owns the contract. It is expressed as an OpenAPI document generated from
the API surface, and the Angular client is generated from that document at build time.

## Consequences

- The contract belongs to the side that owns the invariants, which is where it should
  sit: the lifecycle rules are in the domain, so the shape of what the API will accept
  is a consequence of the domain rather than a negotiation.
- Contract drift becomes a compile error in the frontend rather than a 400 in
  production.
- Hand-written frontend interfaces — and the whole category of bugs where they quietly
  disagree with the server — are gone.
- The generated document is the artifact to review and hand to anyone integrating.
- Cost: a generation step in the frontend build, and the discipline of regenerating
  after API changes.

## Alternatives considered

**Spec-first / design-first.** Write the OpenAPI document by hand, generate both server
stubs and client. Better when independent teams must work in parallel against an
agreed interface, and the right answer at team scale. Rejected here: the setup cost
buys coordination a solo sprint does not need.

**Hand-written TypeScript interfaces mirroring the DTOs.** Fastest to start, and the
drift is invisible until something breaks in front of a user. Rejected.

**GraphQL.** The read side has genuinely varied query shapes (queue filters, dashboard
aggregates), which is the case where GraphQL earns its place. Rejected for this build:
it adds a second contract style alongside the REST the brief asks for, and the
aggregates wanted here are few and known.
