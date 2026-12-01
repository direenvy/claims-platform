package com.claimsplatform.shared.events;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * The published form of a claim event: the contract carried on
 * {@link ClaimTopics#CLAIM_EVENTS}.
 *
 * <p>This is deliberately <b>not</b> the {@code ClaimEvent} entity. A consumer that
 * deserialises the producer's entity is coupled to the producer's storage, so a column
 * rename becomes a multi-service deploy. This record is the contract, it lives in
 * {@code shared} so neither side depends on the other, and it changes only when the
 * contract is meant to change.
 *
 * <p>Four decisions worth defending:
 *
 * <ol>
 *   <li><b>Statuses, types and markets travel as strings.</b> Publishing the producer's
 *       enums would let a consumer bind to them, and then renaming an enum constant
 *       breaks a deploy somewhere else. The wire format is strings; each side maps at
 *       its own edge. {@code currency} is resolved by the producer for the same reason —
 *       a consumer should not need the {@code Market} enum to know what the number means.
 *   <li><b>The message is self-contained.</b> A consumer never calls back into the write
 *       side to find out what happened. That is the whole point of publishing an event:
 *       a read model that queries the write model is not decoupled from it, it is just
 *       coupled over HTTP instead of in process.
 *   <li><b>Mutable state comes from the event; only immutable attributes are attached.</b>
 *       {@code toStatus}, {@code amount} and {@code actorId} are facts about this event
 *       and are true forever. {@code reference}, {@code market}, {@code productLine} and
 *       {@code reportedAt} never change after submission, so attaching them is safe at
 *       any publication time. Attaching the claim's <i>current</i> reserve or officer
 *       would not be: the drainer runs after the fact, so a message for event 3 could
 *       carry state as at event 5, and a projection built on that is only accidentally
 *       correct. Keeping the mutable half strictly event-sourced avoids that whole class
 *       of bug.
 *   <li><b>{@code schemaVersion} is on every message.</b> It costs four bytes and it is
 *       the difference between a consumer that can reject what it does not understand
 *       and one that silently misreads it.
 *   <li><b>{@code claimOpen} is published rather than inferred.</b> Whether a claim is
 *       still open is the write side's judgement, and it is the one thing every read
 *       model needs: workload counts open claims, exposure sums open reserves. If
 *       consumers inferred it from the status string they would each hold a copy of the
 *       lifecycle's notion of terminal, and the day a new terminal status is added every
 *       one of those copies is wrong and the exposure figure is quietly overstated.
 *       Publishing the answer means a new status is a change in one place.
 * </ol>
 *
 * <p>Deliberately absent: the claimant's name, email and phone, and the event's
 * free-text {@code detail}, which holds officer notes and the claimant's own words. The
 * read models do not need any of it, and a Kafka topic is retained, replicated and
 * replayed into places that are harder to audit than a database. Publishing the minimum
 * is cheaper than justifying the maximum.
 */
public record ClaimEventMessage(
        int schemaVersion,
        UUID eventId,
        UUID claimId,
        int sequenceNo,
        String type,
        String fromStatus,
        String toStatus,
        String actorId,
        String actorType,
        Instant occurredAt,
        BigDecimal amount,
        boolean claimOpen,
        String reference,
        String market,
        String currency,
        String productLine,
        Instant reportedAt) {

    /** Bump when the shape changes incompatibly; consumers refuse what they do not know. */
    public static final int CURRENT_SCHEMA_VERSION = 1;

    /**
     * The Kafka message key. Claim id rather than reference: the reference is a
     * human-facing format that could be reworked (it is already noted as having a
     * 999,999 ceiling), and re-keying a topic is not a refactor.
     */
    public String partitionKey() {
        return claimId.toString();
    }
}
