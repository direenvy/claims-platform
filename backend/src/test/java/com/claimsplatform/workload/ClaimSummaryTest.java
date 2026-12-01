package com.claimsplatform.workload;

import static org.assertj.core.api.Assertions.assertThat;

import com.claimsplatform.shared.events.ClaimEventMessage;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests for the projection rules.
 *
 * <p>These matter more than they look. The outbox delivers at-least-once, so the
 * question "what happens when this message arrives twice" is not hypothetical, it is
 * routine. The guarantee the rest of the design leans on is that applying a message
 * twice is indistinguishable from applying it once, and that guarantee lives entirely in
 * this class and its sequence guard.
 *
 * <p>No broker and no database: the projection is a pure function of a message and the
 * current row, which is exactly why it can be proved this cheaply.
 */
class ClaimSummaryTest {

    private static final UUID CLAIM_ID = UUID.randomUUID();
    private static final Instant REPORTED_AT = Instant.parse("2026-11-20T08:00:00Z");

    @Test
    @DisplayName("a submission event starts a complete row")
    void submissionStartsRow() {
        ClaimEventMessage submitted = message(1, "CLAIM_SUBMITTED", null, "SUBMITTED",
                "a.claimant@example.com", "CLAIMANT", new BigDecimal("5000.00"), true);

        ClaimSummary summary = apply(ClaimSummary.startFrom(submitted), submitted);

        assertThat(summary.claimId()).isEqualTo(CLAIM_ID);
        assertThat(summary.reference()).isEqualTo("CLM-MY-2026-000001");
        assertThat(summary.market()).isEqualTo("MY");
        assertThat(summary.currency()).isEqualTo("MYR");
        assertThat(summary.productLine()).isEqualTo("MOTOR");
        assertThat(summary.status()).isEqualTo("SUBMITTED");
        assertThat(summary.isOpen()).isTrue();
        assertThat(summary.reserveAmount()).isEqualByComparingTo("5000.00");
        assertThat(summary.assignedOfficerId()).isNull();
        assertThat(summary.settlementAmount()).isNull();
        assertThat(summary.reportedAt()).isEqualTo(REPORTED_AT);
        assertThat(summary.lastSequenceNo()).isEqualTo(1);
    }

    @Test
    @DisplayName("applying the same event twice changes nothing the second time")
    void redeliveryIsIdempotent() {
        ClaimEventMessage submitted = message(1, "CLAIM_SUBMITTED", null, "SUBMITTED",
                "a.claimant@example.com", "CLAIMANT", new BigDecimal("5000.00"), true);
        ClaimEventMessage assigned = message(2, "CLAIM_ASSIGNED", "SUBMITTED", "ASSIGNED",
                "officer-7", "OFFICER", null, true);

        ClaimSummary summary = apply(ClaimSummary.startFrom(submitted), submitted);
        apply(summary, assigned);

        String statusAfterFirstPass = summary.status();
        String officerAfterFirstPass = summary.assignedOfficerId();
        BigDecimal reserveAfterFirstPass = summary.reserveAmount();
        int sequenceAfterFirstPass = summary.lastSequenceNo();

        // The broker redelivers both. This is the normal case, not the edge case.
        apply(summary, submitted);
        apply(summary, assigned);

        assertThat(summary.status()).isEqualTo(statusAfterFirstPass);
        assertThat(summary.assignedOfficerId()).isEqualTo(officerAfterFirstPass);
        assertThat(summary.reserveAmount()).isEqualByComparingTo(reserveAfterFirstPass);
        assertThat(summary.lastSequenceNo()).isEqualTo(sequenceAfterFirstPass);
    }

    @Test
    @DisplayName("an event already applied is refused")
    void alreadyAppliedIsRefused() {
        ClaimEventMessage submitted = message(1, "CLAIM_SUBMITTED", null, "SUBMITTED",
                "a.claimant@example.com", "CLAIMANT", new BigDecimal("5000.00"), true);
        ClaimSummary summary = apply(ClaimSummary.startFrom(submitted), submitted);

        assertThat(summary.accepts(submitted)).isFalse();
    }

    @Test
    @DisplayName("an event that arrives after a later one is refused, not applied backwards")
    void staleEventIsRefused() {
        ClaimEventMessage submitted = message(1, "CLAIM_SUBMITTED", null, "SUBMITTED",
                "a.claimant@example.com", "CLAIMANT", new BigDecimal("5000.00"), true);
        ClaimEventMessage settled = message(5, "CLAIM_SETTLED", "ASSESSED", "SETTLED",
                "officer-7", "OFFICER", new BigDecimal("7250.50"), false);
        ClaimEventMessage assessed = message(4, "CLAIM_ASSESSED", "ASSIGNED", "ASSESSED",
                "officer-7", "OFFICER", new BigDecimal("7500.00"), true);

        ClaimSummary summary = apply(ClaimSummary.startFrom(submitted), submitted);
        apply(summary, settled);

        // Sequence 4 turning up after sequence 5 must not reopen a settled claim.
        assertThat(summary.accepts(assessed)).isFalse();
        apply(summary, assessed);

        assertThat(summary.status()).isEqualTo("SETTLED");
        assertThat(summary.isOpen()).isFalse();
        assertThat(summary.lastSequenceNo()).isEqualTo(5);
    }

    @Test
    @DisplayName("assignment records the officer who took it, from the event's actor")
    void assignmentRecordsOfficer() {
        ClaimSummary summary = submittedClaim();

        apply(summary, message(2, "CLAIM_ASSIGNED", "SUBMITTED", "ASSIGNED",
                "officer-7", "OFFICER", null, true));

        assertThat(summary.assignedOfficerId()).isEqualTo("officer-7");
        assertThat(summary.status()).isEqualTo("ASSIGNED");
        assertThat(summary.isOpen()).isTrue();
    }

    @Test
    @DisplayName("assessment revises the reserve")
    void assessmentRevisesReserve() {
        ClaimSummary summary = submittedClaim();

        apply(summary, message(2, "CLAIM_ASSESSED", "ASSIGNED", "ASSESSED",
                "officer-7", "OFFICER", new BigDecimal("7500.00"), true));

        assertThat(summary.reserveAmount()).isEqualByComparingTo("7500.00");
    }

    @Test
    @DisplayName("settlement closes the claim and keeps the reserve figure it closed at")
    void settlementClosesTheClaim() {
        ClaimSummary summary = submittedClaim();
        apply(summary, message(2, "CLAIM_ASSESSED", "ASSIGNED", "ASSESSED",
                "officer-7", "OFFICER", new BigDecimal("7500.00"), true));

        apply(summary, message(3, "CLAIM_SETTLED", "ASSESSED", "SETTLED",
                "officer-7", "OFFICER", new BigDecimal("7250.50"), false));

        assertThat(summary.status()).isEqualTo("SETTLED");
        assertThat(summary.isOpen()).isFalse();
        assertThat(summary.settlementAmount()).isEqualByComparingTo("7250.50");
        // Retained deliberately: "what did we reserve against this at the end" is a
        // question worth answering. Closed claims leave the exposure figure via the
        // query, not by discarding data.
        assertThat(summary.reserveAmount()).isEqualByComparingTo("7500.00");
    }

    @Test
    @DisplayName("withdrawal closes the claim without a settlement")
    void withdrawalClosesTheClaim() {
        ClaimSummary summary = submittedClaim();

        apply(summary, message(2, "CLAIM_WITHDRAWN", "SUBMITTED", "WITHDRAWN",
                "a.claimant@example.com", "CLAIMANT", null, false));

        assertThat(summary.status()).isEqualTo("WITHDRAWN");
        assertThat(summary.isOpen()).isFalse();
        assertThat(summary.settlementAmount()).isNull();
    }

    @Test
    @DisplayName("an event type this build has never heard of updates status and is otherwise ignored")
    void unknownEventTypeDoesNotBreakTheProjection() {
        ClaimSummary summary = submittedClaim();

        // A newer producer publishing something this build predates. The read model must
        // degrade, not fall over: throwing here would stall the partition and take the
        // dashboards down because somebody deployed the write side first.
        apply(summary, message(2, "CLAIM_REOPENED_BY_OMBUDSMAN", "SETTLED", "ASSIGNED",
                "officer-9", "OFFICER", new BigDecimal("999.00"), true));

        assertThat(summary.status()).isEqualTo("ASSIGNED");
        assertThat(summary.isOpen()).isTrue();
        assertThat(summary.lastSequenceNo()).isEqualTo(2);
        // The amount was not interpreted, because this build does not know what it means.
        assertThat(summary.reserveAmount()).isEqualByComparingTo("5000.00");
    }

    @Test
    @DisplayName("a row can be started from any event, not only a submission")
    void rowCanStartMidStream() {
        // A projector that joins a partition part-way through, or replays a topic whose
        // earliest messages have aged out, must still produce a complete row. That is why
        // the immutable claim attributes ride on every message.
        ClaimEventMessage assessed = message(4, "CLAIM_ASSESSED", "ASSIGNED", "ASSESSED",
                "officer-7", "OFFICER", new BigDecimal("7500.00"), true);

        ClaimSummary summary = apply(ClaimSummary.startFrom(assessed), assessed);

        assertThat(summary.reference()).isEqualTo("CLM-MY-2026-000001");
        assertThat(summary.market()).isEqualTo("MY");
        assertThat(summary.reportedAt()).isEqualTo(REPORTED_AT);
        assertThat(summary.status()).isEqualTo("ASSESSED");
        assertThat(summary.reserveAmount()).isEqualByComparingTo("7500.00");
        assertThat(summary.lastSequenceNo()).isEqualTo(4);
    }

    private ClaimSummary submittedClaim() {
        ClaimEventMessage submitted = message(1, "CLAIM_SUBMITTED", null, "SUBMITTED",
                "a.claimant@example.com", "CLAIMANT", new BigDecimal("5000.00"), true);
        return apply(ClaimSummary.startFrom(submitted), submitted);
    }

    /** Applies only if the row accepts it, which is what the projector does. */
    private ClaimSummary apply(ClaimSummary summary, ClaimEventMessage message) {
        if (summary.accepts(message)) {
            summary.apply(message);
        }
        return summary;
    }

    private ClaimEventMessage message(int sequenceNo,
                                      String type,
                                      String fromStatus,
                                      String toStatus,
                                      String actorId,
                                      String actorType,
                                      BigDecimal amount,
                                      boolean claimOpen) {
        return new ClaimEventMessage(
                ClaimEventMessage.CURRENT_SCHEMA_VERSION,
                UUID.randomUUID(),
                CLAIM_ID,
                sequenceNo,
                type,
                fromStatus,
                toStatus,
                actorId,
                actorType,
                REPORTED_AT.plusSeconds(60L * sequenceNo),
                amount,
                claimOpen,
                "CLM-MY-2026-000001",
                "MY",
                "MYR",
                "MOTOR",
                REPORTED_AT);
    }
}
