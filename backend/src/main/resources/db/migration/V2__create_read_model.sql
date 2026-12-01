-- The read model behind the officer queue and the manager dashboard.
--
-- Fed only by the claim event topic. There is deliberately NO foreign key to the claim
-- table: a projection that references the write model cannot be moved to its own
-- database, and the whole reason the read side sits behind an event boundary is that it
-- should be able to leave (see docs/adr/0002). The claim id here is a correlation id,
-- not a relational reference.
--
-- Nothing in this table is a source of truth. If it is ever wrong the recovery is to
-- replay the topic, not to patch a row.

create table claim_summary (
    claim_id            uuid           primary key,
    reference           varchar(32)    not null,
    market              varchar(2)     not null,
    currency            varchar(3)     not null,
    product_line        varchar(16)    not null,
    status              varchar(20)    not null,

    -- Published by the write side rather than derived from status here, so that adding a
    -- new terminal status does not silently overstate outstanding liability.
    is_open             boolean        not null,

    assigned_officer_id varchar(64),
    reserve_amount      numeric(15, 2) not null,
    settlement_amount   numeric(15, 2),
    reported_at         timestamptz    not null,
    last_event_at       timestamptz    not null,

    -- The last event applied to this row. This column is what makes the projector
    -- idempotent: the outbox delivers at-least-once, and a redelivered event carries a
    -- sequence number this row has already seen, so it is dropped. No separate
    -- processed-message table, and no need for exactly-once delivery.
    last_sequence_no    integer        not null
);

-- Both dashboard queries filter on open claims first, so the partial indexes carry the
-- predicate rather than making Postgres check it per row.
create index ix_claim_summary_exposure on claim_summary (market) where is_open;
create index ix_claim_summary_officer on claim_summary (assigned_officer_id) where is_open;
