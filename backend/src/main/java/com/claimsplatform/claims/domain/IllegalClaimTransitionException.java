package com.claimsplatform.claims.domain;

/**
 * Thrown when an action is not legal for the claim's current state.
 *
 * <p>Distinct from {@link ClaimRuleViolationException}: this one means "not at this
 * point in the lifecycle", which the API maps to 409 Conflict.
 */
public class IllegalClaimTransitionException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    private final ClaimStatus from;
    private final ClaimAction action;

    public IllegalClaimTransitionException(ClaimStatus from, ClaimAction action) {
        super("cannot %s a claim in status %s".formatted(action, from));
        this.from = from;
        this.action = action;
    }

    public ClaimStatus from() {
        return from;
    }

    public ClaimAction action() {
        return action;
    }
}
