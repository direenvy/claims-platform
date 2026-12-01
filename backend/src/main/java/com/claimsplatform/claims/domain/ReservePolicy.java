package com.claimsplatform.claims.domain;

import com.claimsplatform.shared.Money;
import com.claimsplatform.shared.ProductLine;
import java.math.BigDecimal;
import java.util.Map;

/**
 * The opening reserve a claim is booked at before anyone has looked at it.
 *
 * <p>Two flat numbers by product line. In a real insurer this is an actuarial table
 * or a rules engine fed by peril, sum insured and market, and it is emphatically not
 * a constant in a Java file. It is here for one reason: outstanding liability should
 * be a real number from the moment a claim is reported, not zero until an officer
 * gets round to assessing it. A dashboard that under-reports exposure is worse than
 * one that reports a rough estimate.
 *
 * <p>Amounts are in the claim's market currency and are not converted.
 */
public final class ReservePolicy {

    private static final Map<ProductLine, BigDecimal> OPENING_RESERVE = Map.of(
            ProductLine.MOTOR, new BigDecimal("5000.00"),
            ProductLine.PROPERTY, new BigDecimal("25000.00"));

    private ReservePolicy() {
    }

    public static BigDecimal openingReserve(ProductLine productLine) {
        BigDecimal reserve = OPENING_RESERVE.get(productLine);
        if (reserve == null) {
            throw new IllegalArgumentException("no opening reserve configured for " + productLine);
        }
        return Money.normalise(reserve);
    }
}
