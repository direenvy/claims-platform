package com.claimsplatform.workload;

import com.claimsplatform.shared.events.ClaimEventMessage;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One row per claim in the read model: everything the officer queue and the manager
 * dashboards need, and nothing else.
 *
 * <p>Built entirely from events. Nothing in this package reads the claim tables, which
 * is the property that makes the read side extractable into its own service later
 * without touching the write side (see docs/adr/0001 and 0002). It is also why reporting
 * load cannot slow down claim submission: a manager refreshing an exposure figure hits
 * this table, not the aggregate.
 *
 * <p>This is a projection, not a record of truth. If it is ever wrong the fix is to
 * rebuild it from the topic, not to patch a row, which is why nothing here is editable
 * through an API.
 */
@Entity
@Table(name = "claim_summary")
public class ClaimSummary {

    @Id
    @Column(name = "claim_id")
    private UUID claimId;

    @Column(name = "reference", nullable = false, length = 32)
    private String reference;

    @Column(name = "market", nullable = false, length = 2)
    private String market;

    @Column(name = "currency", nullable = false, length = 3)
    private String currency;

    @Column(name = "product_line", nullable = false, length = 16)
    private String productLine;

    @Column(name = "status", nullable = false, length = 20)
    private String status;

    /**
     * Whether the claim still counts toward workload and exposure.
     *
     * <p>Taken from the event rather than derived from {@link #status} here: the write
     * side owns what "open" means, and a second opinion in this package would be a
     * second thing to keep in step.
     */
    @Column(name = "is_open", nullable = false)
    private boolean open;

    @Column(name = "assigned_officer_id", length = 64)
    private String assignedOfficerId;

    @Column(name = "reserve_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal reserveAmount = BigDecimal.ZERO;

    @Column(name = "settlement_amount", precision = 15, scale = 2)
    private BigDecimal settlementAmount;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt;

    @Column(name = "last_event_at", nullable = false)
    private Instant lastEventAt;

    /**
     * The sequence number of the last event applied to this row.
     *
     * <p>This single column is what makes the projector idempotent, and it is the reason
     * at-least-once delivery from the outbox is not a problem to be solved anywhere
     * else. The write side already numbers a claim's events monotonically, so a
     * redelivered message carries a number this row has already seen and is dropped.
     * No deduplication store, no processed-message table, no exactly-once transport.
     */
    @Column(name = "last_sequence_no", nullable = false)
    private int lastSequenceNo;

    protected ClaimSummary() {
        // for JPA
    }

    /**
     * Starts a row from any event for a claim, not only its submission.
     *
     * <p>Every message carries the claim's immutable attributes precisely so that this
     * works. A projector rebuilt from a topic whose earliest messages have aged out, or
     * one that joins a partition part-way through, still produces a complete row rather
     * than waiting for a submission event that is never coming.
     */
    static ClaimSummary startFrom(ClaimEventMessage message) {
        ClaimSummary summary = new ClaimSummary();
        summary.claimId = message.claimId();
        summary.reference = message.reference();
        summary.market = message.market();
        summary.currency = message.currency();
        summary.productLine = message.productLine();
        summary.reportedAt = message.reportedAt();
        summary.status = message.toStatus();
        summary.open = message.claimOpen();
        summary.lastEventAt = message.occurredAt();
        summary.lastSequenceNo = 0;
        return summary;
    }

    /**
     * True when this message carries something this row has not already applied.
     *
     * <p>Strictly greater than, so a redelivery is dropped and so is a message that
     * arrives after a later one for the same claim. The latter should not happen -
     * keying by claim id puts a claim's events in one partition and Kafka preserves
     * order within a partition - but a guard that only holds while an assumption holds
     * is not a guard.
     */
    boolean accepts(ClaimEventMessage message) {
        return message.sequenceNo() > lastSequenceNo;
    }

    /**
     * Applies one event.
     *
     * <p>Status and openness come from every event, because every event carries the
     * claim's state after it happened. The money and the owner change only on the events
     * that change them.
     *
     * <p>The switch is over strings rather than an enum because the wire contract is
     * strings, which costs the compiler's exhaustiveness check and buys forward
     * compatibility: an event type this build has never heard of updates the status and
     * is otherwise ignored, instead of crashing the projector in a redelivery loop. For
     * a read model that is the right trade - a newer producer should not be able to take
     * the dashboards down.
     */
    void apply(ClaimEventMessage message) {
        this.status = message.toStatus();
        this.open = message.claimOpen();

        switch (message.type()) {
            case "CLAIM_ASSIGNED" -> this.assignedOfficerId = message.actorId();
            case "CLAIM_SUBMITTED", "CLAIM_ASSESSED", "RESERVE_CHANGED" -> {
                if (message.amount() != null) {
                    this.reserveAmount = message.amount();
                }
            }
            case "CLAIM_SETTLED" -> this.settlementAmount = message.amount();
            default -> {
                // Intentionally nothing. See the note on forward compatibility above.
            }
        }

        this.lastEventAt = message.occurredAt();
        this.lastSequenceNo = message.sequenceNo();
    }

    public UUID claimId() {
        return claimId;
    }

    public String reference() {
        return reference;
    }

    public String market() {
        return market;
    }

    public String currency() {
        return currency;
    }

    public String productLine() {
        return productLine;
    }

    public String status() {
        return status;
    }

    public boolean isOpen() {
        return open;
    }

    public String assignedOfficerId() {
        return assignedOfficerId;
    }

    /**
     * What the insurer currently expects this claim to cost.
     *
     * <p>Retained after the claim closes rather than zeroed, because "what did we
     * reserve against this at the end" is a question worth being able to answer. Closed
     * claims are excluded from exposure by the query, not by discarding the figure.
     */
    public BigDecimal reserveAmount() {
        return reserveAmount;
    }

    public BigDecimal settlementAmount() {
        return settlementAmount;
    }

    public Instant reportedAt() {
        return reportedAt;
    }

    public Instant lastEventAt() {
        return lastEventAt;
    }

    public int lastSequenceNo() {
        return lastSequenceNo;
    }
}
