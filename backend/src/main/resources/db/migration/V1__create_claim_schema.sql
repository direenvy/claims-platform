-- Initial claim schema.
--
-- Flyway owns the schema; Hibernate is configured with ddl-auto=validate, so a
-- mapping that disagrees with this file fails at startup rather than at 3am.

create table claim (
    id                   uuid           primary key,
    reference            varchar(32)    not null,
    market               varchar(2)     not null,
    product_line         varchar(16)    not null,
    policy_number        varchar(64)    not null,
    claimant_name        varchar(200)   not null,
    claimant_email       varchar(320)   not null,
    claimant_phone       varchar(40),
    incident_at          timestamptz    not null,
    incident_description text           not null,
    incident_location    varchar(200),
    status               varchar(20)    not null,
    assigned_officer_id  varchar(64),
    reserve_amount       numeric(15, 2) not null,
    settlement_amount    numeric(15, 2),
    decision_reason      text,
    reported_at          timestamptz    not null,
    updated_at           timestamptz    not null,
    idempotency_key      varchar(100),
    version              bigint         not null,
    constraint ux_claim_reference unique (reference)
);

-- A retried submission must not become a second claim. Enforced here as well as in
-- the service, because a uniqueness rule that only exists in application code is a
-- race waiting to happen.
create unique index ux_claim_idempotency_key on claim (idempotency_key)
    where idempotency_key is not null;

-- The officer queue filters on status plus market and product line.
create index ix_claim_queue on claim (status, market, product_line);

-- "My claims", for both officers and claimants.
create index ix_claim_officer on claim (assigned_officer_id) where assigned_officer_id is not null;
create index ix_claim_claimant on claim (lower(claimant_email));

-- The claim's history. Append-only, and it doubles as the Kafka outbox: see
-- docs/adr/0002 for why there is no separate outbox table.
create table claim_event (
    id           uuid           primary key,
    claim_id     uuid           not null references claim (id) on delete cascade,
    sequence_no  integer        not null,
    type         varchar(32)    not null,
    from_status  varchar(20),
    to_status    varchar(20)    not null,
    actor_id     varchar(64)    not null,
    actor_type   varchar(16)    not null,
    occurred_at  timestamptz    not null,
    detail       text,
    amount       numeric(15, 2),
    published_at timestamptz,
    constraint ux_claim_event_sequence unique (claim_id, sequence_no)
);

-- The outbox drainer asks "what is unpublished" on a loop. A partial index keeps that
-- query proportional to the backlog rather than to the whole history.
create index ix_claim_event_unpublished on claim_event (occurred_at) where published_at is null;

create table information_request (
    id                      uuid        primary key,
    claim_id                uuid        not null references claim (id) on delete cascade,
    prompt                  text        not null,
    requested_by_officer_id varchar(64) not null,
    requested_at            timestamptz not null,
    due_at                  timestamptz,
    response                text,
    responded_at            timestamptz
);

create index ix_information_request_claim on information_request (claim_id);

-- Claim references are human-facing (CLM-MY-2026-000123). The sequence is allocated by
-- the database so two concurrent submissions cannot collide.
--
-- Known limitation: one global sequence, and the format carries six digits, so this
-- supports 999,999 claims before the format has to change. A production system would
-- key the sequence per market and year. Deliberately not solved here.
create sequence claim_reference_seq start with 1 increment by 1;
