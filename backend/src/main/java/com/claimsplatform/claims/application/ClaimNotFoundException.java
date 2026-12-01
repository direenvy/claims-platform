package com.claimsplatform.claims.application;

import com.claimsplatform.claims.domain.ClaimReference;

/**
 * Thrown when a claim does not exist — or, for a claimant, when it exists but is not
 * theirs. Both answer "not found" on purpose: telling an unauthorised caller that a
 * reference is real leaks the existence of other people's claims.
 */
public class ClaimNotFoundException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ClaimNotFoundException(ClaimReference reference) {
        super("no claim found with reference " + reference.value());
    }
}
