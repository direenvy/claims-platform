package com.claimsplatform.claims.persistence;

import com.claimsplatform.claims.domain.ClaimReference;
import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.ProductLine;
import java.time.Instant;
import java.util.UUID;

/**
 * The claim attributes the outbox attaches to a published event.
 *
 * <p>Every field here is immutable after submission, which is the only reason it is
 * safe to attach them at publication time rather than at event time — see
 * {@code ClaimEventMessage} for why the mutable half must come from the event instead.
 *
 * <p>Loaded as a constructor expression rather than by fetching the aggregate: the
 * drainer runs on a timer and has no business paying for a claim's whole event
 * collection to read five columns off it.
 */
public record ClaimContextRow(
        UUID claimId,
        ClaimReference reference,
        Market market,
        ProductLine productLine,
        Instant reportedAt) {
}
