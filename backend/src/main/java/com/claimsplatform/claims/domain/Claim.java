package com.claimsplatform.claims.domain;

import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.Money;
import com.claimsplatform.shared.ProductLine;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Convert;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * A claim: the aggregate root, and the only transactional boundary in the system.
 *
 * <p>Design decisions worth defending:
 *
 * <ul>
 *   <li><b>Behaviour, not setters.</b> There is no {@code setStatus}. A claim changes
 *       only by being asked to do something a user can actually do, so an invalid
 *       claim is unrepresentable rather than merely unlikely.</li>
 *   <li><b>Every change records an event.</b> The event list is built as a side effect
 *       of behaviour, which is what makes the audit trail, the claimant's timeline and
 *       the Kafka outbox all fall out of one mechanism instead of three.</li>
 *   <li><b>No lifecycle rules here.</b> They live in {@link ClaimLifecycle}. This class
 *       enforces the rules the table cannot express — money, required reasons, and
 *       data consistency — and delegates the rest.</li>
 *   <li><b>Time is a parameter.</b> Nothing calls {@code Instant.now()}: the caller
 *       supplies it. That keeps the aggregate deterministic under test and puts the
 *       clock in one place (the service layer) where it can be controlled.</li>
 *   <li><b>Optimistic locking, not pessimistic.</b> {@code @Version} means two officers
 *       acting on the same claim cannot both win: the second commit fails rather than
 *       silently overwriting the first. Contention here is rare, so a lock held across
 *       a user's think-time would be the wrong trade.</li>
 * </ul>
 *
 * <p><b>Trade-off taken knowingly:</b> this is an anaemic-free domain object that is
 * also the JPA entity. The purer alternative — a persistence model plus a mapping
 * layer — keeps the domain ignorant of the database at the cost of a third set of
 * classes and the mapping to go with them. At this time budget the annotations win;
 * the concessions are visible (mutable fields, protected no-arg constructor) rather
 * than pretended away.
 */
@Entity
@Table(name = "claim")
public class Claim {

    @Id
    private UUID id;

    @Convert(converter = ClaimReferenceConverter.class)
    @Column(name = "reference", nullable = false, unique = true, length = 32)
    private ClaimReference reference;

    @Enumerated(EnumType.STRING)
    @Column(name = "market", nullable = false, length = 2)
    private Market market;

    @Enumerated(EnumType.STRING)
    @Column(name = "product_line", nullable = false, length = 16)
    private ProductLine productLine;

    @Column(name = "policy_number", nullable = false, length = 64)
    private String policyNumber;

    // The claimant is a value object in the model but three columns in the database.
    // A record cannot be a classic JPA embeddable, and flattening is cheaper than
    // introducing a mutable embeddable class purely to satisfy the mapper.
    @Column(name = "claimant_name", nullable = false, length = 200)
    private String claimantName;

    @Column(name = "claimant_email", nullable = false, length = 320)
    private String claimantEmail;

    @Column(name = "claimant_phone", length = 40)
    private String claimantPhone;

    @Column(name = "incident_at", nullable = false)
    private Instant incidentAt;

    @Column(name = "incident_description", nullable = false)
    private String incidentDescription;

    @Column(name = "incident_location", length = 200)
    private String incidentLocation;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ClaimStatus status;

    @Column(name = "assigned_officer_id", length = 64)
    private String assignedOfficerId;

    @Column(name = "reserve_amount", nullable = false, precision = 15, scale = 2)
    private BigDecimal reserveAmount;

    @Column(name = "settlement_amount", precision = 15, scale = 2)
    private BigDecimal settlementAmount;

    @Column(name = "decision_reason")
    private String decisionReason;

    @Column(name = "reported_at", nullable = false)
    private Instant reportedAt;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;

    /**
     * Client-supplied de-duplication token for the submission. Not an HTTP concept
     * leaking in: a submission is a thing that happened once, and this records which
     * attempt it was, so a retried report does not become a second claim.
     */
    @Column(name = "idempotency_key", length = 100)
    private String idempotencyKey;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "claim_id", nullable = false)
    @OrderBy("sequenceNo ASC")
    private List<ClaimEvent> events = new ArrayList<>();

    @OneToMany(cascade = CascadeType.ALL, orphanRemoval = true, fetch = FetchType.LAZY)
    @JoinColumn(name = "claim_id", nullable = false)
    @OrderBy("requestedAt ASC")
    private List<InformationRequest> informationRequests = new ArrayList<>();

    protected Claim() {
        // for JPA
    }

    /**
     * Reports a new claim.
     *
     * <p>The reference is passed in rather than generated here because the sequence it
     * contains is allocated by the database — two concurrent submissions in the same
     * market must not be able to produce the same reference.
     */
    public static Claim submit(ClaimReference reference, NewClaim details, Actor actor, Instant at) {
        return submit(reference, details, actor, at, null);
    }

    public static Claim submit(ClaimReference reference,
                               NewClaim details,
                               Actor actor,
                               Instant at,
                               String idempotencyKey) {
        if (reference == null) {
            throw new IllegalArgumentException("claim reference is required");
        }
        if (details == null) {
            throw new IllegalArgumentException("claim details are required");
        }
        requireActorAndTime(actor, at);
        if (details.incidentAt().isAfter(at)) {
            throw new IllegalArgumentException("incident date cannot be in the future");
        }

        Claim claim = new Claim();
        claim.id = UUID.randomUUID();
        claim.reference = reference;
        claim.market = details.market();
        claim.productLine = details.productLine();
        claim.policyNumber = details.policyNumber();
        claim.claimantName = details.claimant().fullName();
        claim.claimantEmail = details.claimant().email();
        claim.claimantPhone = details.claimant().phone();
        claim.incidentAt = details.incidentAt();
        claim.incidentDescription = details.incidentDescription();
        claim.incidentLocation = details.incidentLocation();
        claim.status = ClaimStatus.SUBMITTED;
        claim.reserveAmount = ReservePolicy.openingReserve(details.productLine());
        claim.reportedAt = at;
        claim.updatedAt = at;
        claim.idempotencyKey = idempotencyKey;
        claim.record(ClaimEventType.CLAIM_SUBMITTED, null, ClaimStatus.SUBMITTED, actor, at,
                "claim reported by claimant", claim.reserveAmount);
        return claim;
    }

    /** An officer takes ownership of a claim from the unassigned pool. */
    public void assignTo(String officerId, Actor actor, Instant at) {
        if (officerId == null || officerId.isBlank()) {
            throw new IllegalArgumentException("officer id is required");
        }
        requireActorAndTime(actor, at);

        ClaimStatus from = applyTransition(ClaimAction.ASSIGN, at);
        this.assignedOfficerId = officerId;
        record(ClaimEventType.CLAIM_ASSIGNED, from, status, actor, at,
                "assigned to " + officerId, null);
    }

    /** Puts a question to the claimant. The claim stops counting against our SLA until they answer. */
    public InformationRequest requestInformation(String prompt, Instant dueAt, Actor actor, Instant at) {
        if (prompt == null || prompt.isBlank()) {
            throw new IllegalArgumentException("a question for the claimant is required");
        }
        requireActorAndTime(actor, at);
        if (dueAt != null && !dueAt.isAfter(at)) {
            throw new IllegalArgumentException("the response due date must be in the future");
        }

        ClaimStatus from = applyTransition(ClaimAction.REQUEST_INFORMATION, at);
        InformationRequest request = new InformationRequest(prompt.trim(), actor.id(), at, dueAt);
        informationRequests.add(request);
        record(ClaimEventType.INFORMATION_REQUESTED, from, status, actor, at, prompt.trim(), null);
        return request;
    }

    /** The claimant answers the outstanding question, and the claim comes back to the officer. */
    public void provideInformation(String response, Actor actor, Instant at) {
        if (response == null || response.isBlank()) {
            throw new IllegalArgumentException("a response is required");
        }
        requireActorAndTime(actor, at);

        // Status INFO_REQUESTED without an open request would be a bug in this class.
        // Fail loudly rather than silently accept information nobody asked for.
        InformationRequest open = openInformationRequest().orElseThrow(
                () -> new ClaimRuleViolationException("no information has been requested on this claim"));

        ClaimStatus from = applyTransition(ClaimAction.PROVIDE_INFORMATION, at);
        open.fulfil(response.trim(), at);
        record(ClaimEventType.INFORMATION_PROVIDED, from, status, actor, at, response.trim(), null);
    }

    /**
     * Records the officer's assessment, optionally revising the reserve.
     *
     * <p>No check for outstanding information is needed: a claim waiting on the
     * claimant is in {@code INFO_REQUESTED}, and the lifecycle table does not allow
     * {@code ASSESS} from there. The state machine is load-bearing, so this method
     * does not duplicate it.
     */
    public void assess(BigDecimal revisedReserve, String notes, Actor actor, Instant at) {
        requireActorAndTime(actor, at);
        BigDecimal reserve = revisedReserve == null
                ? this.reserveAmount
                : Money.requireNonNegative(revisedReserve, "reserve");

        ClaimStatus from = applyTransition(ClaimAction.ASSESS, at);
        this.reserveAmount = reserve;
        record(ClaimEventType.CLAIM_ASSESSED, from, status, actor, at, notes, reserve);
    }

    /** Approves the claim for payment. Disbursement itself is out of scope for this build. */
    public void settle(BigDecimal amount, String notes, Actor actor, Instant at) {
        BigDecimal settlement = Money.requirePositive(amount, "settlement amount");
        requireActorAndTime(actor, at);

        ClaimStatus from = applyTransition(ClaimAction.SETTLE, at);
        this.settlementAmount = settlement;
        this.decisionReason = notes;
        record(ClaimEventType.CLAIM_SETTLED, from, status, actor, at, notes, settlement);
    }

    /** Declines the claim. A reason is mandatory: the claimant has to be told why. */
    public void reject(String reason, Actor actor, Instant at) {
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("a rejection reason is required");
        }
        requireActorAndTime(actor, at);

        ClaimStatus from = applyTransition(ClaimAction.REJECT, at);
        this.decisionReason = reason.trim();
        record(ClaimEventType.CLAIM_REJECTED, from, status, actor, at, reason.trim(), null);
    }

    /** The claimant withdraws their claim. Available from any open state. */
    public void withdraw(String reason, Actor actor, Instant at) {
        requireActorAndTime(actor, at);

        ClaimStatus from = applyTransition(ClaimAction.WITHDRAW, at);
        this.decisionReason = reason == null || reason.isBlank() ? null : reason.trim();
        record(ClaimEventType.CLAIM_WITHDRAWN, from, status, actor, at, this.decisionReason, null);
    }

    /**
     * Revises the estimated liability without moving the claim's state.
     *
     * <p>Not part of the lifecycle table because it changes no status, so the terminal
     * check has to live here: the reserve on a closed claim is history, and history
     * does not get edited.
     */
    public void reviseReserve(BigDecimal amount, String reason, Actor actor, Instant at) {
        BigDecimal reserve = Money.requireNonNegative(amount, "reserve");
        requireActorAndTime(actor, at);
        if (status.isTerminal()) {
            throw new ClaimRuleViolationException("cannot revise the reserve on a closed claim");
        }

        this.reserveAmount = reserve;
        this.updatedAt = at;
        record(ClaimEventType.RESERVE_CHANGED, status, status, actor, at, reason, reserve);
    }

    // --- queries -------------------------------------------------------------

    public UUID id() {
        return id;
    }

    public ClaimReference reference() {
        return reference;
    }

    public Market market() {
        return market;
    }

    public ProductLine productLine() {
        return productLine;
    }

    public String policyNumber() {
        return policyNumber;
    }

    public Claimant claimant() {
        return new Claimant(claimantName, claimantEmail, claimantPhone);
    }

    public Instant incidentAt() {
        return incidentAt;
    }

    public String incidentDescription() {
        return incidentDescription;
    }

    public String incidentLocation() {
        return incidentLocation;
    }

    public ClaimStatus status() {
        return status;
    }

    public String assignedOfficerId() {
        return assignedOfficerId;
    }

    /** The money currently held against this claim; the input to outstanding exposure. */
    public BigDecimal reserveAmount() {
        return reserveAmount;
    }

    public BigDecimal settlementAmount() {
        return settlementAmount;
    }

    public String decisionReason() {
        return decisionReason;
    }

    public Instant reportedAt() {
        return reportedAt;
    }

    public Instant updatedAt() {
        return updatedAt;
    }

    public String currencyCode() {
        return market.currencyCode();
    }

    public long version() {
        return version;
    }

    /** What this claim can have done to it right now. The officer UI renders exactly this. */
    public Set<ClaimAction> allowedActions() {
        return ClaimLifecycle.allowedActions(status);
    }

    /** The claimant's timeline, oldest first. */
    public List<ClaimEvent> events() {
        return Collections.unmodifiableList(events);
    }

    public List<InformationRequest> informationRequests() {
        return Collections.unmodifiableList(informationRequests);
    }

    public Optional<InformationRequest> openInformationRequest() {
        return informationRequests.stream().filter(InformationRequest::isOpen).findFirst();
    }

    /** True when the claim is sitting with the claimant rather than with us. */
    public boolean isAwaitingClaimant() {
        return status == ClaimStatus.INFO_REQUESTED;
    }

    /** Open claims are the ones that appear in workload and count toward exposure. */
    public boolean isOpen() {
        return status.isOpen();
    }

    /** True when this claim was reported by the given claimant. Stands in for real authorisation. */
    public boolean isReportedBy(String claimantIdentifier) {
        return claimantIdentifier != null && claimantIdentifier.equalsIgnoreCase(claimantEmail);
    }

    // --- internals -----------------------------------------------------------

    private ClaimStatus applyTransition(ClaimAction action, Instant at) {
        ClaimStatus from = this.status;
        ClaimStatus to = ClaimLifecycle.next(from, action);
        this.status = to;
        this.updatedAt = at;
        return from;
    }

    private void record(ClaimEventType type,
                        ClaimStatus from,
                        ClaimStatus to,
                        Actor actor,
                        Instant at,
                        String detail,
                        BigDecimal amount) {
        events.add(new ClaimEvent(events.size() + 1, type, from, to, actor, at, detail, amount));
    }

    private static void requireActorAndTime(Actor actor, Instant at) {
        if (actor == null) {
            throw new IllegalArgumentException("actor is required");
        }
        if (at == null) {
            throw new IllegalArgumentException("timestamp is required");
        }
    }

    @Override
    public String toString() {
        return "Claim[%s %s %s]".formatted(reference, market, status);
    }
}
