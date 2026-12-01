package com.claimsplatform.claims.api;

import com.claimsplatform.claims.application.ClaimService;
import com.claimsplatform.claims.domain.ClaimReference;
import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.ActorType;
import com.claimsplatform.shared.web.ForbiddenException;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The claims officer's surface: take ownership, ask the claimant for information,
 * assess, and decide.
 *
 * <p>All synchronous, for the same reason as the claimant's: taking ownership of a
 * claim is contended and the officer must learn whether they won it, and a settle or
 * reject is a decision that must be accepted or refused rather than queued.
 *
 * <p>The officer queue and the manager dashboards are not here. They are read-model
 * endpoints served from the event-fed projection, which is the next slice.
 */
@RestController
@RequestMapping("/api/officer/claims")
public class OfficerClaimController {

    private final ClaimService claims;

    public OfficerClaimController(ClaimService claims) {
        this.claims = claims;
    }

    /** The full claim, including the claimant's details and the whole timeline. */
    @GetMapping("/{reference}")
    public ClaimResponses.Detail get(@PathVariable String reference, Actor actor) {
        requireStaff(actor);
        return ClaimResponses.detail(claims.findForStaff(new ClaimReference(reference)));
    }

    /**
     * Takes ownership of a claim from the unassigned pool.
     *
     * <p>An officer assigns to themselves — the identity comes from the request, not the
     * body, so one officer cannot quietly dump work on another. Two officers racing for
     * the same claim is resolved by the aggregate: the second gets a 409 rather than
     * silently stealing it.
     */
    @PostMapping("/{reference}/assignment")
    public ClaimResponses.Detail takeOwnership(@PathVariable String reference, Actor actor) {
        requireStaff(actor);
        return ClaimResponses.detail(
                claims.assign(new ClaimReference(reference), actor.id(), actor));
    }

    @PostMapping("/{reference}/information-requests")
    public ClaimResponses.Detail requestInformation(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.RequestInformation request,
            Actor actor) {

        requireStaff(actor);
        return ClaimResponses.detail(claims.requestInformation(
                new ClaimReference(reference), request.prompt(), request.dueAt(), actor));
    }

    @PostMapping("/{reference}/assessment")
    public ClaimResponses.Detail assess(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.RecordAssessment request,
            Actor actor) {

        requireStaff(actor);
        return ClaimResponses.detail(claims.assess(
                new ClaimReference(reference), request.reserveAmount(), request.notes(), actor));
    }

    @PostMapping("/{reference}/settlement")
    public ClaimResponses.Detail settle(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.Settle request,
            Actor actor) {

        requireStaff(actor);
        return ClaimResponses.detail(claims.settle(
                new ClaimReference(reference), request.amount(), request.notes(), actor));
    }

    @PostMapping("/{reference}/rejection")
    public ClaimResponses.Detail reject(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.Reject request,
            Actor actor) {

        requireStaff(actor);
        return ClaimResponses.detail(claims.reject(
                new ClaimReference(reference), request.reason(), actor));
    }

    /** Revises outstanding liability without moving the claim's state. */
    @PostMapping("/{reference}/reserve")
    public ClaimResponses.Detail reviseReserve(
            @PathVariable String reference,
            @Valid @RequestBody ClaimRequests.ReviseReserve request,
            Actor actor) {

        requireStaff(actor);
        return ClaimResponses.detail(claims.reviseReserve(
                new ClaimReference(reference), request.amount(), request.reason(), actor));
    }

    /**
     * Stands in for real authorisation.
     *
     * <p>A role check in a controller is not where authorisation belongs long term — it
     * belongs in a filter driven by verified token claims, scoped per market. It is here
     * so the boundary is visible and enforced rather than merely intended.
     */
    private static void requireStaff(Actor actor) {
        if (actor.type() != ActorType.OFFICER && actor.type() != ActorType.MANAGER) {
            throw new ForbiddenException("this operation is for claims staff");
        }
    }
}
