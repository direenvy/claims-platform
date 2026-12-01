package com.claimsplatform.claims.api;

import com.claimsplatform.claims.domain.Claim;
import com.claimsplatform.claims.domain.ClaimAction;
import com.claimsplatform.claims.domain.ClaimEvent;
import com.claimsplatform.claims.domain.ClaimEventType;
import com.claimsplatform.claims.domain.ClaimStatus;
import com.claimsplatform.claims.domain.InformationRequest;
import com.claimsplatform.shared.ActorType;
import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.ProductLine;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Set;

/**
 * Outbound payloads, and the mapping from the aggregate to them.
 *
 * <p>Two things here are deliberate rather than incidental:
 *
 * <ul>
 *   <li><b>{@code allowedActions} is sent to the client.</b> The frontend renders the
 *       buttons it is told it may render, rather than re-implementing the state machine
 *       in TypeScript. There is exactly one definition of what can be done to a claim,
 *       and it is on the server.</li>
 *   <li><b>{@code version} is sent to the client.</b> It is what a future {@code If-Match}
 *       header will carry, so two officers acting on one claim is detectable at the API
 *       boundary and not only in the database.</li>
 * </ul>
 *
 * <p>No internal UUID is exposed. The claim reference is the public identifier.
 */
public final class ClaimResponses {

    private ClaimResponses() {
    }

    public record Summary(
            String reference,
            Market market,
            ProductLine productLine,
            ClaimStatus status,
            String currency,
            BigDecimal reserveAmount,
            Instant reportedAt,
            Instant updatedAt,
            boolean awaitingClaimant,
            String assignedOfficerId) {
    }

    public record Detail(
            String reference,
            Market market,
            ProductLine productLine,
            String policyNumber,
            ClaimStatus status,
            Set<ClaimAction> allowedActions,
            String currency,
            BigDecimal reserveAmount,
            BigDecimal settlementAmount,
            String decisionReason,
            ClaimantView claimant,
            Instant incidentAt,
            String incidentDescription,
            String incidentLocation,
            Instant reportedAt,
            Instant updatedAt,
            String assignedOfficerId,
            boolean awaitingClaimant,
            InformationRequestView openInformationRequest,
            List<TimelineEntry> timeline,
            long version) {
    }

    public record ClaimantView(String fullName, String email, String phone) {
    }

    public record InformationRequestView(
            String prompt,
            Instant requestedAt,
            Instant dueAt,
            String response,
            Instant respondedAt,
            boolean open) {
    }

    public record TimelineEntry(
            int sequence,
            ClaimEventType type,
            ClaimStatus fromStatus,
            ClaimStatus toStatus,
            String actorId,
            ActorType actorType,
            Instant occurredAt,
            String detail,
            BigDecimal amount) {
    }

    public static Summary summary(Claim claim) {
        return new Summary(
                claim.reference().value(),
                claim.market(),
                claim.productLine(),
                claim.status(),
                claim.currencyCode(),
                claim.reserveAmount(),
                claim.reportedAt(),
                claim.updatedAt(),
                claim.isAwaitingClaimant(),
                claim.assignedOfficerId());
    }

    public static Detail detail(Claim claim) {
        return new Detail(
                claim.reference().value(),
                claim.market(),
                claim.productLine(),
                claim.policyNumber(),
                claim.status(),
                claim.allowedActions(),
                claim.currencyCode(),
                claim.reserveAmount(),
                claim.settlementAmount(),
                claim.decisionReason(),
                new ClaimantView(
                        claim.claimant().fullName(),
                        claim.claimant().email(),
                        claim.claimant().phone()),
                claim.incidentAt(),
                claim.incidentDescription(),
                claim.incidentLocation(),
                claim.reportedAt(),
                claim.updatedAt(),
                claim.assignedOfficerId(),
                claim.isAwaitingClaimant(),
                claim.openInformationRequest().map(ClaimResponses::informationRequest).orElse(null),
                claim.events().stream().map(ClaimResponses::timelineEntry).toList(),
                claim.version());
    }

    private static InformationRequestView informationRequest(InformationRequest request) {
        return new InformationRequestView(
                request.prompt(),
                request.requestedAt(),
                request.dueAt(),
                request.response(),
                request.respondedAt(),
                request.isOpen());
    }

    private static TimelineEntry timelineEntry(ClaimEvent event) {
        return new TimelineEntry(
                event.sequenceNo(),
                event.type(),
                event.fromStatus(),
                event.toStatus(),
                event.actorId(),
                event.actorType(),
                event.occurredAt(),
                event.detail(),
                event.amount());
    }
}
