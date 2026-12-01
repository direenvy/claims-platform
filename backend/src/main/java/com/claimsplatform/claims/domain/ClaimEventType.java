package com.claimsplatform.claims.domain;

/**
 * The event types written to a claim's history.
 *
 * <p>These names are also the Kafka message types published from the outbox, so they
 * are part of a contract other modules consume. Renaming one is a breaking change,
 * which is why they describe what happened in the business rather than which method
 * was called.
 */
public enum ClaimEventType {
    CLAIM_SUBMITTED,
    CLAIM_ASSIGNED,
    INFORMATION_REQUESTED,
    INFORMATION_PROVIDED,
    CLAIM_ASSESSED,
    RESERVE_CHANGED,
    CLAIM_SETTLED,
    CLAIM_REJECTED,
    CLAIM_WITHDRAWN
}
