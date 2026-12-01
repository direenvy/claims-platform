package com.claimsplatform.claims.domain;

import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.ActorType;
import com.claimsplatform.shared.Money;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * One thing that happened to a claim.
 *
 * <p>This single append-only record does four jobs, which is why it is worth getting
 * right:
 * <ol>
 *   <li>the audit trail — who changed what, when, and why;</li>
 *   <li>the claimant's progress timeline, so "track your claim" is a query rather than
 *       a guess;</li>
 *   <li>the source of the Kafka messages that build the workload and exposure read
 *       models;</li>
 *   <li>the <b>transactional outbox</b> itself — {@code publishedAt} is null until the
 *       message has been handed to Kafka.</li>
 * </ol>
 *
 * <p>That fourth job is a deliberate choice. The obvious design is a separate outbox
 * table, but this log already has to be written in the same transaction as the state
 * change, so making it the outbox removes a duplicated write and the question of what
 * to do when one succeeds and the other does not. The cost is a column of publishing
 * state on an audit table, and a partial index to keep the drainer's query cheap.
 *
 * <p>Nothing outside the aggregate constructs one: events are created by {@link Claim}
 * as a side effect of behaviour, so there is no way to change a claim without leaving a
 * trace.
 */
@Entity
@Table(name = "claim_event")
public class ClaimEvent {

    @Id
    private UUID id;

    /**
     * Read-only view of the owning claim's id. The foreign key is written through the
     * aggregate's collection mapping; this field exists so the outbox drainer can read
     * the Kafka message key without loading the whole claim.
     */
    @Column(name = "claim_id", insertable = false, updatable = false)
    private UUID claimId;

    /** Monotonic per claim. Guarantees a deterministic timeline even for same-instant events. */
    @Column(name = "sequence_no", nullable = false)
    private int sequenceNo;

    @Enumerated(EnumType.STRING)
    @Column(name = "type", nullable = false, length = 32)
    private ClaimEventType type;

    @Enumerated(EnumType.STRING)
    @Column(name = "from_status", length = 20)
    private ClaimStatus fromStatus;

    @Enumerated(EnumType.STRING)
    @Column(name = "to_status", nullable = false, length = 20)
    private ClaimStatus toStatus;

    @Column(name = "actor_id", nullable = false, length = 64)
    private String actorId;

    @Enumerated(EnumType.STRING)
    @Column(name = "actor_type", nullable = false, length = 16)
    private ActorType actorType;

    @Column(name = "occurred_at", nullable = false)
    private Instant occurredAt;

    @Column(name = "detail")
    private String detail;

    @Column(name = "amount", precision = 15, scale = 2)
    private BigDecimal amount;

    @Column(name = "published_at")
    private Instant publishedAt;

    protected ClaimEvent() {
        // for JPA
    }

    ClaimEvent(int sequenceNo,
               ClaimEventType type,
               ClaimStatus fromStatus,
               ClaimStatus toStatus,
               Actor actor,
               Instant occurredAt,
               String detail,
               BigDecimal amount) {
        this.id = UUID.randomUUID();
        this.sequenceNo = sequenceNo;
        this.type = type;
        this.fromStatus = fromStatus;
        this.toStatus = toStatus;
        this.actorId = actor.id();
        this.actorType = actor.type();
        this.occurredAt = occurredAt;
        this.detail = detail;
        this.amount = Money.normalise(amount);
    }

    /** Called by the outbox drainer once the message has been accepted by the broker. */
    public void markPublished(Instant at) {
        this.publishedAt = at;
    }

    public UUID id() {
        return id;
    }

    public UUID claimId() {
        return claimId;
    }

    public int sequenceNo() {
        return sequenceNo;
    }

    public ClaimEventType type() {
        return type;
    }

    /** Null for the submission event, which has no previous status. */
    public ClaimStatus fromStatus() {
        return fromStatus;
    }

    public ClaimStatus toStatus() {
        return toStatus;
    }

    public String actorId() {
        return actorId;
    }

    public ActorType actorType() {
        return actorType;
    }

    public Instant occurredAt() {
        return occurredAt;
    }

    /** Free text for the timeline: the officer's note, the question asked, the reason given. */
    public String detail() {
        return detail;
    }

    /** The money implied by the event, where it has any: reserve, or settlement. */
    public BigDecimal amount() {
        return amount;
    }

    public Instant publishedAt() {
        return publishedAt;
    }

    public boolean isPublished() {
        return publishedAt != null;
    }

    /** True when the event moved the claim between states, as opposed to only changing data. */
    public boolean isStatusChange() {
        return toStatus != null && toStatus != fromStatus;
    }

    @Override
    public String toString() {
        return "%s[%s -> %s by %s at %s]".formatted(type, fromStatus, toStatus, actorId, occurredAt);
    }
}
