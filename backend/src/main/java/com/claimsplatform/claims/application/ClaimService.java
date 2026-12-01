package com.claimsplatform.claims.application;

import com.claimsplatform.claims.domain.Claim;
import com.claimsplatform.claims.domain.ClaimReference;
import com.claimsplatform.claims.domain.NewClaim;
import com.claimsplatform.claims.persistence.ClaimReferenceAllocator;
import com.claimsplatform.claims.persistence.ClaimRepository;
import com.claimsplatform.shared.Actor;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The application layer: one transaction per command, and nothing else.
 *
 * <p>Every method here follows the same shape — load the aggregate, ask it to do
 * something, let the transaction commit. The business rules are in {@link Claim} and
 * {@code ClaimLifecycle}; this class deliberately contains no {@code if} statement
 * about claim state. If a rule ever appears in this file, it is in the wrong place.
 *
 * <p>Two responsibilities genuinely do belong here:
 * <ul>
 *   <li><b>The clock.</b> The aggregate takes time as a parameter, so somebody has to
 *       supply it. Injecting {@link Clock} keeps that decision in one place and
 *       testable.</li>
 *   <li><b>Idempotency.</b> A retried submission must not create a second claim. The
 *       unique index backs this up for the concurrent case.</li>
 * </ul>
 *
 * <p>Events written by the aggregate are persisted by the same transaction as the state
 * change, which is what makes the event log usable as an outbox. No publishing happens
 * here: a command must not fail because a broker is unavailable.
 */
@Service
public class ClaimService {

    private final ClaimRepository claims;
    private final ClaimReferenceAllocator references;
    private final Clock clock;

    public ClaimService(ClaimRepository claims, ClaimReferenceAllocator references, Clock clock) {
        this.claims = claims;
        this.references = references;
        this.clock = clock;
    }

    @Transactional
    public Claim submit(NewClaim details, String idempotencyKey, Actor actor) {
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            Optional<Claim> alreadySubmitted = claims.findByIdempotencyKey(idempotencyKey);
            if (alreadySubmitted.isPresent()) {
                return initialised(alreadySubmitted.get());
            }
        }
        Instant now = clock.instant();
        ClaimReference reference = references.next(details.market(), now);
        Claim claim = Claim.submit(reference, details, actor, now, blankToNull(idempotencyKey));
        return claims.save(claim);
    }

    @Transactional
    public Claim assign(ClaimReference reference, String officerId, Actor actor) {
        Claim claim = require(reference);
        claim.assignTo(officerId, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim requestInformation(ClaimReference reference, String prompt, Instant dueAt, Actor actor) {
        Claim claim = require(reference);
        claim.requestInformation(prompt, dueAt, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim provideInformation(ClaimReference reference, String response, Actor actor) {
        Claim claim = requireReportedBy(reference, actor);
        claim.provideInformation(response, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim assess(ClaimReference reference, BigDecimal revisedReserve, String notes, Actor actor) {
        Claim claim = require(reference);
        claim.assess(revisedReserve, notes, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim settle(ClaimReference reference, BigDecimal amount, String notes, Actor actor) {
        Claim claim = require(reference);
        claim.settle(amount, notes, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim reject(ClaimReference reference, String reason, Actor actor) {
        Claim claim = require(reference);
        claim.reject(reason, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim withdraw(ClaimReference reference, String reason, Actor actor) {
        Claim claim = requireReportedBy(reference, actor);
        claim.withdraw(reason, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional
    public Claim reviseReserve(ClaimReference reference, BigDecimal amount, String reason, Actor actor) {
        Claim claim = require(reference);
        claim.reviseReserve(amount, reason, actor, clock.instant());
        return claims.save(claim);
    }

    @Transactional(readOnly = true)
    public Claim findForStaff(ClaimReference reference) {
        return require(reference);
    }

    /**
     * A claimant may only read their own claim. Returns "not found" rather than
     * "forbidden" for someone else's, so the API does not confirm that a reference
     * exists to a caller with no right to know.
     */
    @Transactional(readOnly = true)
    public Claim findForClaimant(ClaimReference reference, Actor actor) {
        return requireReportedBy(reference, actor);
    }

    @Transactional(readOnly = true)
    public List<Claim> findReportedBy(Actor actor) {
        return claims.findByClaimantEmailIgnoreCaseOrderByReportedAtDesc(actor.id());
    }

    private Claim require(ClaimReference reference) {
        return initialised(claims.findByReference(reference)
                .orElseThrow(() -> new ClaimNotFoundException(reference)));
    }

    /**
     * Forces the aggregate's collections to load before it leaves the transaction.
     *
     * <p>{@code open-in-view} is off — a request should not hold a database session open
     * while it serialises JSON — so an aggregate has to leave this layer complete rather
     * than half-loaded. The collections are touched rather than fetch-joined because
     * fetching two bag collections in one query is the {@code MultipleBagFetchException}
     * trap, and two small queries beat a cartesian product regardless.
     *
     * <p><b>Every path out of this class must go through here.</b> An earlier version put
     * this inside the load-by-reference helper only, which missed the idempotent-replay
     * branch of {@link #submit} — that returned a claim loaded by its idempotency key
     * with uninitialised collections, and serialising it threw
     * {@code LazyInitializationException}. Found by running it, not by reading it.
     *
     * <p>The cleaner long-term answer is to map to the response type inside the
     * transaction, so the aggregate never escapes at all and this helper disappears.
     */
    private Claim initialised(Claim claim) {
        claim.events().size();
        claim.informationRequests().size();
        return claim;
    }

    private Claim requireReportedBy(ClaimReference reference, Actor actor) {
        Claim claim = require(reference);
        if (!claim.isReportedBy(actor.id())) {
            throw new ClaimNotFoundException(reference);
        }
        return claim;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value;
    }
}
