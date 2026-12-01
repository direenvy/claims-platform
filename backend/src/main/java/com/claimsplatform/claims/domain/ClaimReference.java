package com.claimsplatform.claims.domain;

import com.claimsplatform.shared.Market;
import java.util.regex.Pattern;

/**
 * The reference a claimant quotes on the phone: {@code CLM-MY-2026-000123}.
 *
 * <p>Separate from the claim's UUID primary key on purpose. The UUID is for the
 * system, the reference is for humans, and conflating the two is how you end up
 * either exposing database keys or putting business meaning in them.
 *
 * <p>The sequence is allocated by the database, not here, so that two concurrent
 * submissions in the same market cannot be handed the same reference.
 */
public record ClaimReference(String value) {

    private static final Pattern FORMAT = Pattern.compile("CLM-[A-Z]{2}-\\d{4}-\\d{6}");

    public ClaimReference {
        if (value == null || !FORMAT.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    "claim reference must look like CLM-MY-2026-000123, but was: " + value);
        }
    }

    public static ClaimReference of(Market market, int year, long sequence) {
        if (market == null) {
            throw new IllegalArgumentException("market is required");
        }
        if (sequence < 1 || sequence > 999_999) {
            throw new IllegalArgumentException("sequence out of range: " + sequence);
        }
        return new ClaimReference("CLM-%s-%d-%06d".formatted(market, year, sequence));
    }

    @Override
    public String toString() {
        return value;
    }
}
