package com.claimsplatform.claims.domain;

import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.ProductLine;
import java.time.Instant;

/**
 * What a claimant tells us when they report an incident.
 *
 * <p>A command object rather than a ten-argument factory method. It also gives the
 * API layer something to map onto directly, so the aggregate never has to know what
 * an HTTP request looks like.
 */
public record NewClaim(
        Market market,
        ProductLine productLine,
        String policyNumber,
        Claimant claimant,
        Instant incidentAt,
        String incidentDescription,
        String incidentLocation) {

    public NewClaim {
        if (market == null) {
            throw new IllegalArgumentException("market is required");
        }
        if (productLine == null) {
            throw new IllegalArgumentException("product line is required");
        }
        if (policyNumber == null || policyNumber.isBlank()) {
            throw new IllegalArgumentException("policy number is required");
        }
        if (claimant == null) {
            throw new IllegalArgumentException("claimant details are required");
        }
        if (incidentAt == null) {
            throw new IllegalArgumentException("incident date is required");
        }
        if (incidentDescription == null || incidentDescription.isBlank()) {
            throw new IllegalArgumentException("incident description is required");
        }
        policyNumber = policyNumber.trim();
        incidentDescription = incidentDescription.trim();
        incidentLocation = incidentLocation == null ? null : incidentLocation.trim();
    }
}
