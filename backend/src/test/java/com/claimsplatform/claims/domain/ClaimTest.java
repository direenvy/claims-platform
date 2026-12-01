package com.claimsplatform.claims.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.ProductLine;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Behaviour tests for the aggregate.
 *
 * <p>Time is injected rather than read from the system clock, so none of these tests
 * depend on when they run.
 */
class ClaimTest {

    private static final Instant NOW = Instant.parse("2026-12-01T09:00:00Z");
    private static final Actor CLAIMANT = Actor.claimant("claimant-1");
    private static final Actor OFFICER = Actor.officer("officer-7");

    private static Claim submitted() {
        return Claim.submit(ClaimReference.of(Market.MY, 2026, 123), motorIncident(), CLAIMANT, NOW);
    }

    private static NewClaim motorIncident() {
        return new NewClaim(
                Market.MY,
                ProductLine.MOTOR,
                "POL-00099",
                new Claimant("A. Claimant", "claimant@example.com", "+60123456789"),
                NOW.minus(Duration.ofDays(2)),
                "Rear-ended at a junction",
                "Kuala Lumpur");
    }

    private static Claim assigned() {
        Claim claim = submitted();
        claim.assignTo("officer-7", OFFICER, NOW.plusSeconds(60));
        return claim;
    }

    private static Claim assessed() {
        Claim claim = assigned();
        claim.assess(new BigDecimal("7500"), "Repairer quote accepted", OFFICER, NOW.plusSeconds(120));
        return claim;
    }

    // --- submission ----------------------------------------------------------

    @Test
    @DisplayName("a submitted claim is open, unassigned, and already carries an opening reserve")
    void submitEstablishesTheClaim() {
        Claim claim = submitted();

        assertThat(claim.id()).isNotNull();
        assertThat(claim.reference().value()).isEqualTo("CLM-MY-2026-000123");
        assertThat(claim.status()).isEqualTo(ClaimStatus.SUBMITTED);
        assertThat(claim.isOpen()).isTrue();
        assertThat(claim.assignedOfficerId()).isNull();
        assertThat(claim.reportedAt()).isEqualTo(NOW);
        assertThat(claim.currencyCode()).isEqualTo("MYR");
        assertThat(claim.reserveAmount())
                .as("exposure should be a real number from the moment of submission")
                .isEqualByComparingTo(ReservePolicy.openingReserve(ProductLine.MOTOR));
    }

    @Test
    @DisplayName("submission records the first timeline event, including the opening reserve")
    void submitRecordsAnEvent() {
        Claim claim = submitted();

        assertThat(claim.events()).hasSize(1);
        ClaimEvent event = claim.events().get(0);
        assertThat(event.type()).isEqualTo(ClaimEventType.CLAIM_SUBMITTED);
        assertThat(event.fromStatus()).isNull();
        assertThat(event.toStatus()).isEqualTo(ClaimStatus.SUBMITTED);
        assertThat(event.actorId()).isEqualTo("claimant-1");
        assertThat(event.occurredAt()).isEqualTo(NOW);
        assertThat(event.amount()).isEqualByComparingTo("5000.00");
        assertThat(event.isStatusChange()).isTrue();
    }

    @Test
    void anIncidentCannotBeReportedBeforeItHappens() {
        NewClaim future = new NewClaim(
                Market.SG,
                ProductLine.PROPERTY,
                "POL-1",
                new Claimant("B. Claimant", "b@example.com", null),
                NOW.plus(Duration.ofDays(1)),
                "Storm damage",
                "Singapore");

        assertThatIllegalArgumentException()
                .isThrownBy(() -> Claim.submit(ClaimReference.of(Market.SG, 2026, 1), future, CLAIMANT, NOW))
                .withMessageContaining("future");
    }

    // --- assignment ----------------------------------------------------------

    @Test
    void assignmentTakesOwnershipAndIsRecorded() {
        Claim claim = assigned();

        assertThat(claim.status()).isEqualTo(ClaimStatus.ASSIGNED);
        assertThat(claim.assignedOfficerId()).isEqualTo("officer-7");
        assertThat(claim.updatedAt()).isEqualTo(NOW.plusSeconds(60));

        ClaimEvent event = lastEvent(claim);
        assertThat(event.type()).isEqualTo(ClaimEventType.CLAIM_ASSIGNED);
        assertThat(event.fromStatus()).isEqualTo(ClaimStatus.SUBMITTED);
        assertThat(event.toStatus()).isEqualTo(ClaimStatus.ASSIGNED);
    }

    // --- the information loop ------------------------------------------------

    @Test
    @DisplayName("requesting information parks the claim with the claimant")
    void requestingInformationParksTheClaim() {
        Claim claim = assigned();
        Instant at = NOW.plusSeconds(120);

        InformationRequest request = claim.requestInformation(
                "Please send the police report", at.plus(Duration.ofDays(7)), OFFICER, at);

        assertThat(claim.status()).isEqualTo(ClaimStatus.INFO_REQUESTED);
        assertThat(claim.isAwaitingClaimant()).isTrue();
        assertThat(request.isOpen()).isTrue();
        assertThat(claim.openInformationRequest()).containsSame(request);
        assertThat(lastEvent(claim).type()).isEqualTo(ClaimEventType.INFORMATION_REQUESTED);
    }

    @Test
    @DisplayName("answering closes the request and hands the claim back to the officer")
    void providingInformationReturnsTheClaim() {
        Claim claim = assigned();
        Instant requestedAt = NOW.plusSeconds(120);
        claim.requestInformation("Please send the police report", null, OFFICER, requestedAt);
        Instant answeredAt = requestedAt.plus(Duration.ofDays(1));

        claim.provideInformation("Report attached", CLAIMANT, answeredAt);

        assertThat(claim.status()).isEqualTo(ClaimStatus.ASSIGNED);
        assertThat(claim.isAwaitingClaimant()).isFalse();
        assertThat(claim.openInformationRequest()).isEmpty();
        InformationRequest request = claim.informationRequests().get(0);
        assertThat(request.isOpen()).isFalse();
        assertThat(request.response()).isEqualTo("Report attached");
        assertThat(request.respondedAt()).isEqualTo(answeredAt);
    }

    @Test
    @DisplayName("a claim waiting on the claimant cannot be assessed")
    void cannotAssessWhileAwaitingTheClaimant() {
        Claim claim = assigned();
        claim.requestInformation("Please send the police report", null, OFFICER, NOW.plusSeconds(120));

        assertThatExceptionOfType(IllegalClaimTransitionException.class)
                .isThrownBy(() -> claim.assess(null, "trying anyway", OFFICER, NOW.plusSeconds(180)));
        assertThat(claim.status()).isEqualTo(ClaimStatus.INFO_REQUESTED);
    }

    @Test
    void informationCannotBeSuppliedWhenNoneWasAskedFor() {
        Claim claim = assigned();

        assertThatExceptionOfType(ClaimRuleViolationException.class)
                .isThrownBy(() -> claim.provideInformation("unsolicited", CLAIMANT, NOW.plusSeconds(120)));
    }

    @Test
    void aResponseDueDateMustBeInTheFuture() {
        Claim claim = assigned();
        Instant at = NOW.plusSeconds(120);

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claim.requestInformation("question", at.minusSeconds(1), OFFICER, at));
        assertThat(claim.status())
                .as("a rejected command must not leave the claim half-changed")
                .isEqualTo(ClaimStatus.ASSIGNED);
    }

    // --- decisions -----------------------------------------------------------

    @Test
    void assessmentRevisesTheReserve() {
        Claim claim = assessed();

        assertThat(claim.status()).isEqualTo(ClaimStatus.ASSESSED);
        assertThat(claim.reserveAmount()).isEqualByComparingTo("7500.00");
        ClaimEvent event = lastEvent(claim);
        assertThat(event.type()).isEqualTo(ClaimEventType.CLAIM_ASSESSED);
        assertThat(event.amount()).isEqualByComparingTo("7500.00");
    }

    @Test
    void settlementClosesTheClaim() {
        Claim claim = assessed();
        Instant at = NOW.plusSeconds(300);

        claim.settle(new BigDecimal("7250.50"), "Agreed with claimant", OFFICER, at);

        assertThat(claim.status()).isEqualTo(ClaimStatus.SETTLED);
        assertThat(claim.isOpen()).isFalse();
        assertThat(claim.settlementAmount()).isEqualByComparingTo("7250.50");
        assertThat(claim.allowedActions()).isEmpty();
        assertThat(lastEvent(claim).type()).isEqualTo(ClaimEventType.CLAIM_SETTLED);
    }

    @Test
    @DisplayName("a claim cannot be settled before it has been assessed, and the attempt changes nothing")
    void cannotSettleAnUnassessedClaim() {
        Claim claim = submitted();

        assertThatExceptionOfType(IllegalClaimTransitionException.class)
                .isThrownBy(() -> claim.settle(new BigDecimal("100"), null, OFFICER, NOW.plusSeconds(60)));

        assertThat(claim.status()).isEqualTo(ClaimStatus.SUBMITTED);
        assertThat(claim.settlementAmount()).isNull();
        assertThat(claim.events()).hasSize(1);
    }

    @Test
    void aSettlementMustBePositiveAndIsValidatedBeforeAnythingChanges() {
        Claim claim = assessed();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claim.settle(BigDecimal.ZERO, null, OFFICER, NOW.plusSeconds(300)));
        assertThat(claim.status()).isEqualTo(ClaimStatus.ASSESSED);
        assertThat(claim.settlementAmount()).isNull();
    }

    @Test
    void rejectionRequiresAReasonTheClaimantCanBeTold() {
        Claim claim = assessed();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claim.reject("   ", OFFICER, NOW.plusSeconds(300)));

        claim.reject("Damage predates the policy inception date", OFFICER, NOW.plusSeconds(300));
        assertThat(claim.status()).isEqualTo(ClaimStatus.REJECTED);
        assertThat(claim.decisionReason()).isEqualTo("Damage predates the policy inception date");
    }

    @Test
    void aClaimantCanWithdrawFromAnyOpenState() {
        Claim fromSubmitted = submitted();
        fromSubmitted.withdraw("No longer pursuing", CLAIMANT, NOW.plusSeconds(60));
        assertThat(fromSubmitted.status()).isEqualTo(ClaimStatus.WITHDRAWN);

        Claim fromAssessed = assessed();
        fromAssessed.withdraw(null, CLAIMANT, NOW.plusSeconds(300));
        assertThat(fromAssessed.status()).isEqualTo(ClaimStatus.WITHDRAWN);
        assertThat(fromAssessed.decisionReason()).isNull();
    }

    // --- reserve -------------------------------------------------------------

    @Test
    @DisplayName("revising the reserve changes exposure without moving the claim")
    void reserveRevisionDoesNotChangeStatus() {
        Claim claim = assigned();

        claim.reviseReserve(new BigDecimal("12000"), "Second quote received", OFFICER, NOW.plusSeconds(200));

        assertThat(claim.status()).isEqualTo(ClaimStatus.ASSIGNED);
        assertThat(claim.reserveAmount()).isEqualByComparingTo("12000.00");
        ClaimEvent event = lastEvent(claim);
        assertThat(event.type()).isEqualTo(ClaimEventType.RESERVE_CHANGED);
        assertThat(event.isStatusChange()).isFalse();
    }

    @Test
    void theReserveOnAClosedClaimIsHistoryAndCannotBeEdited() {
        Claim claim = assessed();
        claim.settle(new BigDecimal("7250"), null, OFFICER, NOW.plusSeconds(300));

        assertThatExceptionOfType(ClaimRuleViolationException.class)
                .isThrownBy(() -> claim.reviseReserve(BigDecimal.TEN, "too late", OFFICER, NOW.plusSeconds(400)))
                .withMessageContaining("closed");
    }

    @Test
    void aNegativeReserveIsRejected() {
        Claim claim = assigned();

        assertThatIllegalArgumentException()
                .isThrownBy(() -> claim.reviseReserve(new BigDecimal("-1"), null, OFFICER, NOW.plusSeconds(200)));
    }

    // --- the timeline --------------------------------------------------------

    @Test
    @DisplayName("the full journey leaves an ordered, complete audit trail")
    void theTimelineRecordsTheWholeJourney() {
        Claim claim = assigned();
        Instant at = NOW.plusSeconds(120);
        claim.requestInformation("Police report please", null, OFFICER, at);
        claim.provideInformation("Attached", CLAIMANT, at.plusSeconds(60));
        claim.assess(new BigDecimal("8000"), "Quote accepted", OFFICER, at.plusSeconds(120));
        claim.settle(new BigDecimal("8000"), "Paid in full", OFFICER, at.plusSeconds(180));

        assertThat(claim.events()).extracting(ClaimEvent::type).containsExactly(
                ClaimEventType.CLAIM_SUBMITTED,
                ClaimEventType.CLAIM_ASSIGNED,
                ClaimEventType.INFORMATION_REQUESTED,
                ClaimEventType.INFORMATION_PROVIDED,
                ClaimEventType.CLAIM_ASSESSED,
                ClaimEventType.CLAIM_SETTLED);

        assertThat(claim.events()).extracting(ClaimEvent::occurredAt).isSorted();

        List<ClaimEvent> statusChanges = claim.events().stream().filter(ClaimEvent::isStatusChange).toList();
        assertThat(statusChanges)
                .as("every status change must be traceable to an event")
                .hasSize(6);
    }

    @Test
    void theTimelineCannotBeTamperedWithFromOutside() {
        Claim claim = submitted();

        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> claim.events().clear());
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> claim.informationRequests().clear());
    }

    private static ClaimEvent lastEvent(Claim claim) {
        List<ClaimEvent> events = claim.events();
        return events.get(events.size() - 1);
    }
}
