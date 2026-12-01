package com.claimsplatform.claims.persistence;

import com.claimsplatform.claims.domain.ClaimReference;
import com.claimsplatform.shared.Market;
import jakarta.persistence.EntityManager;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.stereotype.Component;

/**
 * Hands out the next human-facing claim reference.
 *
 * <p>The sequence comes from the database rather than from a counter in the
 * application, because two application instances — or two threads in one — must not be
 * able to mint the same reference. {@code nextval} is atomic and does not participate
 * in the surrounding transaction, so a rolled-back submission burns a number rather
 * than reusing one. Gaps in a reference series are harmless; duplicates are not.
 */
@Component
public class ClaimReferenceAllocator {

    private final EntityManager entityManager;

    public ClaimReferenceAllocator(EntityManager entityManager) {
        this.entityManager = entityManager;
    }

    public ClaimReference next(Market market, Instant at) {
        Number sequence = (Number) entityManager
                .createNativeQuery("select nextval('claim_reference_seq')")
                .getSingleResult();
        int year = at.atZone(ZoneOffset.UTC).getYear();
        return ClaimReference.of(market, year, sequence.longValue());
    }
}
