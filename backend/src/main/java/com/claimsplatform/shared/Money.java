package com.claimsplatform.shared;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * Money handling rules in one place: {@code BigDecimal}, fixed scale, never
 * {@code double}.
 *
 * <p>There is no currency on the amount itself. A claim's currency comes from its
 * {@link Market}, and amounts are only ever aggregated within a market, so an
 * amount cannot be added to one in another currency by accident. That is the
 * cheapest honest way to live without FX support (see {@code docs/architecture-plan.md}, §8).
 */
public final class Money {

    public static final int SCALE = 2;

    private Money() {
    }

    /** Normalises to the storage scale so equality and sums behave predictably. */
    public static BigDecimal normalise(BigDecimal amount) {
        return amount == null ? null : amount.setScale(SCALE, RoundingMode.HALF_UP);
    }

    public static BigDecimal requirePositive(BigDecimal amount, String what) {
        if (amount == null || amount.signum() <= 0) {
            throw new IllegalArgumentException(what + " must be a positive amount");
        }
        return normalise(amount);
    }

    public static BigDecimal requireNonNegative(BigDecimal amount, String what) {
        if (amount == null || amount.signum() < 0) {
            throw new IllegalArgumentException(what + " cannot be negative");
        }
        return normalise(amount);
    }
}
