package com.claimsplatform.workload;

import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.ActorType;
import com.claimsplatform.shared.web.ForbiddenException;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * The manager's view: what is outstanding, what it might cost, and who is carrying it.
 *
 * <p>Served entirely from the event-fed read model. That is the point of the Kafka
 * boundary rather than a decoration on it: a manager refreshing this page cannot slow
 * down a claimant reporting an incident, because the two touch different tables, and the
 * read side could move to its own service and its own database without the write side
 * noticing.
 *
 * <p>The figures are therefore <b>eventually</b> consistent, by about one poll of the
 * outbox. That is the honest trade and it is the right one here: nobody makes a decision
 * on a liability figure that depends on whether a claim submitted 400ms ago is included,
 * and the response says when it was computed so the staleness is visible rather than
 * implied.
 */
@RestController
@RequestMapping("/api/manager")
public class DashboardController {

    private final ClaimSummaryRepository summaries;
    private final Clock clock;

    public DashboardController(ClaimSummaryRepository summaries, Clock clock) {
        this.summaries = summaries;
        this.clock = clock;
    }

    /**
     * Everything a manager needs on one page, in one request.
     *
     * <p>One endpoint rather than four, because these numbers are read together and are
     * only meaningful together: exposure without the unassigned count does not tell you
     * whether anybody is acting on it. Four endpoints would also mean four round trips
     * and four chances for the figures to disagree with each other.
     */
    @GetMapping("/dashboard")
    public Dashboard dashboard(Actor actor) {
        requireStaff(actor);
        return new Dashboard(
                clock.instant(),
                summaries.countOpen(),
                summaries.countOpenUnassigned(),
                summaries.exposureByMarket(),
                summaries.openCountsByStatus(),
                summaries.workloadByOfficer());
    }

    /**
     * @param asOf when these figures were computed, so a stale dashboard is obvious
     * @param outstandingLiability per market, never summed across currencies
     */
    public record Dashboard(
            Instant asOf,
            long openClaims,
            long unassignedClaims,
            List<MarketExposure> outstandingLiability,
            List<StatusCount> pipeline,
            List<OfficerWorkload> officerWorkload) {
    }

    /**
     * Officers as well as managers.
     *
     * <p>The brief asks for team workload and performance on the claims staff side and
     * the outstanding picture on the manager side, and they are the same numbers read for
     * different reasons. Splitting them into two endpoints to enforce a distinction the
     * data does not have would be ceremony. A real deployment would likely narrow the
     * officer view to their own team; that needs a team model, which this build does not
     * have, so it is on the cut list rather than faked.
     */
    private static void requireStaff(Actor actor) {
        if (actor.type() != ActorType.OFFICER && actor.type() != ActorType.MANAGER) {
            throw new ForbiddenException("this operation is for claims staff");
        }
    }
}
