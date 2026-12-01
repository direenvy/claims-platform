package com.claimsplatform.workload;

import java.math.BigDecimal;

/**
 * One officer's current load.
 *
 * <p>Claim count and reserve under management, because they answer different questions.
 * Twenty small motor claims and two large property claims are not the same workload, and
 * a queue balanced on count alone will quietly hand one officer all the hard ones.
 */
public record OfficerWorkload(
        String officerId,
        Long openClaims,
        BigDecimal reserveUnderManagement) {
}
