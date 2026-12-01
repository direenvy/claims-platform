package com.claimsplatform.workload;

import java.math.BigDecimal;

/**
 * Outstanding liability for one market: the manager's headline number.
 *
 * <p>Per market, and deliberately never totalled across markets. Each market reserves in
 * its own currency and this build has no FX, so a single grand total would be a number
 * produced by adding Malaysian ringgit to Australian dollars. Leaving the breakdown
 * un-summed presents that gap honestly instead of hiding it inside a headline figure.
 *
 * <p>A top-level record rather than a nested one so the JPQL constructor expression that
 * builds it needs no opinion about how nested class names are resolved.
 */
public record MarketExposure(
        String market,
        String currency,
        Long openClaims,
        BigDecimal outstandingReserve) {
}
