package com.claimsplatform.claims.domain;

/**
 * The person reporting the claim.
 *
 * <p>Held on the claim rather than as a separate party entity. A real policy
 * administration system owns customer identity; duplicating it here would be
 * inventing a master-data problem this build does not need to solve.
 */
public record Claimant(String fullName, String email, String phone) {

    public Claimant {
        if (fullName == null || fullName.isBlank()) {
            throw new IllegalArgumentException("claimant name is required");
        }
        if (email == null || email.isBlank()) {
            throw new IllegalArgumentException("claimant email is required");
        }
        fullName = fullName.trim();
        email = email.trim();
        phone = phone == null ? null : phone.trim();
    }
}
