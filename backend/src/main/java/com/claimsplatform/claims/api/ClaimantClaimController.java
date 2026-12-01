package com.claimsplatform.claims.api;

import com.claimsplatform.claims.application.ClaimService;
import com.claimsplatform.claims.domain.Claim;
import com.claimsplatform.claims.domain.ClaimReference;
import com.claimsplatform.shared.Actor;
import jakarta.validation.Valid;
import java.net.URI;
import java.util.List;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The claimant's surface: report an incident, track it, answer questions, withdraw.
 *
 * <p>Every operation is synchronous REST because the claimant is waiting for an answer
 * — most importantly on submission, where they need the claim reference before they
 * close the tab (see docs/adr/0002).
 *
 * <p>Scoping is enforced in the service, not here: a claimant can only ever load a
 * claim they reported.
 */
@RestController
@RequestMapping("/api/claims")
public class ClaimantClaimController {

    private final ClaimService claims;

    public ClaimantClaimController(ClaimService claims) {
        this.claims = claims;
    }

    /**
     * Reports a new claim.
     *
     * <p>Honours an optional {@code Idempotency-Key}: a client that retries after a
     * timeout gets the original claim back rather than creating a duplicate. Without
     * it, a flaky connection turns one accident into two claims.
     */
    @PostMapping
    public ResponseEntity<ClaimResponses.Detail> submit(
            @Valid @RequestBody ClaimRequests.SubmitClaim request,
            @RequestHeader(value = "Idempotency-Key", required = false) String idempotencyKey,
            Actor actor) {

        Claim claim = claims.submit(request.toNewClaim(), idempotencyKey, actor);
        return ResponseEntity
                .created(URI.create("/api/claims/" + claim.reference().value()))
                .body(ClaimResponses.detail(claim));
    }

    /** The claimant's own claims, most recent first. */
    @GetMapping("/mine")
    public List<ClaimResponses.Summary> mine(Actor actor) {
        return claims.findReportedBy(actor).stream().map(ClaimResponses::summary).toList();
    }

    /** Track a claim: status, timeline, and any outstanding question. */
    @GetMapping("/{reference}")
    public ClaimResponses.Detail track(@PathVariable String reference, Actor actor) {
        return ClaimResponses.detail(claims.findForClaimant(new ClaimReference(reference), actor));
    }

    /** Answer the outstanding question, handing the claim back to the officer. */
    @PostMapping("/{reference}/information")
    public ClaimResponses.Detail provideInformation(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.ProvideInformation request,
            Actor actor) {

        return ClaimResponses.detail(
                claims.provideInformation(new ClaimReference(reference), request.response(), actor));
    }

    @PostMapping("/{reference}/withdrawal")
    public ClaimResponses.Detail withdraw(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.Withdraw request,
            Actor actor) {

        return ClaimResponses.detail(
                claims.withdraw(new ClaimReference(reference), request.reason(), actor));
    }
}
