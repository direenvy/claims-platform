package com.claimsplatform.shared.events;

/**
 * Topic names, in one place because both the producer and the consumer need them and a
 * typo in a topic name is a silent failure: the producer writes happily to a topic
 * nobody reads.
 */
public final class ClaimTopics {

    /**
     * Every state change to a claim, keyed by claim id.
     *
     * <p>One topic rather than one per event type. Keying by claim id puts a claim's
     * whole history in a single partition, which is what makes per-claim ordering a
     * property of the transport instead of something every consumer has to re-establish.
     * Splitting by type would scatter one claim's events across partitions and lose
     * exactly that.
     */
    public static final String CLAIM_EVENTS = "claims.events";

    private ClaimTopics() {
    }
}
