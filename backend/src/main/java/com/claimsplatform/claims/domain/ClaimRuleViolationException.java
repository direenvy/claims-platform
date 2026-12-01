package com.claimsplatform.claims.domain;

/**
 * Thrown when an action is legal for the claim's state but breaks a business rule
 * (for example assessing a claim while information is still outstanding).
 *
 * <p>Separate from {@link IllegalClaimTransitionException} so the API can tell the
 * caller which kind of "no" they received, and so the tests can assert on it.
 */
public class ClaimRuleViolationException extends IllegalStateException {

    private static final long serialVersionUID = 1L;

    public ClaimRuleViolationException(String message) {
        super(message);
    }
}
