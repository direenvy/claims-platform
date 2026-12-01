package com.claimsplatform.claims.domain;

/**
 * The states a claim can occupy.
 *
 * <p>Kept deliberately small. Every state here is one a user can act on or needs to
 * see; none of them exist only to satisfy the diagram.
 */
public enum ClaimStatus {

    /** Reported by the claimant, not yet picked up by an officer. */
    SUBMITTED,

    /** Owned by a named officer and in assessment. */
    ASSIGNED,

    /** Waiting on the claimant: the ball is in their court, not ours. */
    INFO_REQUESTED,

    /** Assessment complete, awaiting a settle or reject decision. */
    ASSESSED,

    SETTLED(true),
    REJECTED(true),
    WITHDRAWN(true);

    private final boolean terminal;

    ClaimStatus() {
        this(false);
    }

    ClaimStatus(boolean terminal) {
        this.terminal = terminal;
    }

    /** Terminal claims are closed: no further action, and no longer carried as exposure. */
    public boolean isTerminal() {
        return terminal;
    }

    /** Open claims are the ones that count toward workload and outstanding liability. */
    public boolean isOpen() {
        return !terminal;
    }
}
