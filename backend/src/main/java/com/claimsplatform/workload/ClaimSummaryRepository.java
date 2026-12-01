package com.claimsplatform.workload;

import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

/**
 * The read model's repository. Aggregates only - no claim is ever mutated through here.
 */
public interface ClaimSummaryRepository extends JpaRepository<ClaimSummary, UUID> {

    /**
     * Outstanding liability, grouped by market.
     *
     * <p>Grouped in the database. The alternative - load every open claim and sum in
     * Java - transfers the whole book over the wire to produce six numbers, and gets
     * worse in proportion to how successful the business is.
     */
    @Query("""
            select new com.claimsplatform.workload.MarketExposure(
                       s.market, s.currency, count(s), sum(s.reserveAmount))
            from ClaimSummary s
            where s.open = true
            group by s.market, s.currency
            order by s.market
            """)
    List<MarketExposure> exposureByMarket();

    @Query("""
            select new com.claimsplatform.workload.StatusCount(
                       s.status, count(s))
            from ClaimSummary s
            where s.open = true
            group by s.status
            order by s.status
            """)
    List<StatusCount> openCountsByStatus();

    @Query("""
            select new com.claimsplatform.workload.OfficerWorkload(
                       s.assignedOfficerId, count(s), sum(s.reserveAmount))
            from ClaimSummary s
            where s.open = true and s.assignedOfficerId is not null
            group by s.assignedOfficerId
            order by count(s) desc
            """)
    List<OfficerWorkload> workloadByOfficer();

    /**
     * Claims nobody has picked up.
     *
     * <p>The number a manager actually reacts to: exposure says how much is at stake,
     * this says how much of it has nobody looking at it.
     */
    @Query("select count(s) from ClaimSummary s where s.open = true and s.assignedOfficerId is null")
    long countOpenUnassigned();

    @Query("select count(s) from ClaimSummary s where s.open = true")
    long countOpen();
}
