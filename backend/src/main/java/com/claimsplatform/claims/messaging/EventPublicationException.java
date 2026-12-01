package com.claimsplatform.claims.messaging;

import com.claimsplatform.shared.events.ClaimEventMessage;

/**
 * Thrown when the broker did not accept an event.
 *
 * <p>Not an error anybody needs to handle beyond the drainer: the outbox row stays
 * unpublished and the next poll tries again. It exists so that "the broker is down" is
 * distinguishable in logs from a bug in the drainer.
 */
public class EventPublicationException extends RuntimeException {

    public EventPublicationException(ClaimEventMessage message, Throwable cause) {
        super("could not publish event %s (claim %s, sequence %d)"
                .formatted(message.eventId(), message.claimId(), message.sequenceNo()), cause);
    }
}
