package com.claimsplatform.claims.persistence;

import com.claimsplatform.claims.domain.Claim;
import com.claimsplatform.claims.domain.ClaimReference;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * The write-side repository for claims.
 *
 * <p>Queries here are the ones that serve a command or a single claim's detail. The
 * officer queue and the manager dashboards are deliberately <i>not</i> here: those are
 * read-model queries fed by events, and serving them from the write model would couple
 * reporting load to claim mutation (see docs/adr/0002).
 */
public interface ClaimRepository extends JpaRepository<Claim, UUID> {

    Optional<Claim> findByReference(ClaimReference reference);

    /** Used to make a retried submission return the original claim rather than create a second one. */
    Optional<Claim> findByIdempotencyKey(String idempotencyKey);

    List<Claim> findByClaimantEmailIgnoreCaseOrderByReportedAtDesc(String claimantEmail);

    /**
     * The immutable attributes the outbox attaches to published events.
     *
     * <p>A constructor expression, so the drainer reads five columns instead of
     * hydrating aggregates and their collections on every poll. This is the one read
     * the write side performs on behalf of the messaging layer, and it is confined to
     * attributes that cannot change — see {@link ClaimContextRow}.
     */
    @Query("""
            select new com.claimsplatform.claims.persistence.ClaimContextRow(
                       c.id, c.reference, c.market, c.productLine, c.reportedAt)
            from Claim c
            where c.id in :ids
            """)
    List<ClaimContextRow> findContextByIds(@Param("ids") Collection<UUID> ids);
}
