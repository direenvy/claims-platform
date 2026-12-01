package com.claimsplatform.claims.persistence;

import com.claimsplatform.claims.domain.ClaimEvent;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

/**
 * The outbox side of the event log: what still needs publishing, and marking it done.
 */
public interface ClaimEventRepository extends JpaRepository<ClaimEvent, UUID> {

    /**
     * Claims a batch of unpublished events for this instance and nobody else.
     *
     * <p>{@code for update skip locked} is the whole point. Without it, two application
     * instances polling the same table both read the same rows and both publish them,
     * so every consumer sees each event twice for no reason. With it, the second
     * instance steps over the locked rows and picks up different work, which makes the
     * drainer horizontally scalable rather than something that must be pinned to one
     * node or guarded by a leader election.
     *
     * <p>Ordered by {@code occurred_at} then {@code sequence_no}: oldest first overall,
     * and within one claim strictly in the order things happened, which is what the
     * consumer's ordering guarantee rests on.
     *
     * <p>Returns ids rather than rows because a native projection into a record needs a
     * result-set mapping to be maintained by hand; a single column of uuids cannot be
     * mapped wrongly. The entities are then loaded by id in the same transaction, so
     * they are still covered by the locks taken here.
     */
    @Query(value = """
            select e.id
            from claim_event e
            where e.published_at is null
            order by e.occurred_at, e.sequence_no
            limit :batchSize
            for update skip locked
            """, nativeQuery = true)
    List<UUID> lockUnpublishedBatch(@Param("batchSize") int batchSize);

    @Query("""
            select e from ClaimEvent e
            where e.id in :ids
            order by e.occurredAt, e.sequenceNo
            """)
    List<ClaimEvent> findAllByIdInOrdered(@Param("ids") Collection<UUID> ids);

    /**
     * Marks the batch published.
     *
     * <p>Deliberately a bulk update rather than a dirty-checked entity change: the
     * drainer has no other reason to keep these in the session, and one statement for
     * the batch is a better shape than one per event.
     */
    @Modifying
    @Query("update ClaimEvent e set e.publishedAt = :at where e.id in :ids")
    int markPublished(@Param("ids") Collection<UUID> ids, @Param("at") Instant at);

    /** Used by the smoke test and by {@code /actuator}-adjacent checks to show the backlog. */
    @Query("select count(e) from ClaimEvent e where e.publishedAt is null")
    long countUnpublished();
}
