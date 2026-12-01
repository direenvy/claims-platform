package com.claimsplatform.claims.api;

import com.claimsplatform.claims.domain.Claimant;
import com.claimsplatform.claims.domain.NewClaim;
import com.claimsplatform.shared.Market;
import com.claimsplatform.shared.ProductLine;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Future;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

/**
 * Inbound request payloads, grouped in one file because they are a single vocabulary
 * and a dozen three-line files would obscure rather than organise them.
 *
 * <p>Bean Validation handles shape — required, length, format — so the domain never
 * sees obvious rubbish and the caller gets a 400 with field-level detail. The domain
 * still validates everything itself: these annotations are a courtesy to the caller,
 * not the enforcement.
 */
public final class ClaimRequests {

    private ClaimRequests() {
    }

    public record SubmitClaim(
            @NotNull Market market,
            @NotNull ProductLine productLine,
            @NotBlank @Size(max = 64) String policyNumber,
            @NotBlank @Size(max = 200) String claimantName,
            @NotBlank @Email @Size(max = 320) String claimantEmail,
            @Size(max = 40) String claimantPhone,
            @NotNull @PastOrPresent Instant incidentAt,
            @NotBlank @Size(max = 4000) String incidentDescription,
            @Size(max = 200) String incidentLocation) {

        public NewClaim toNewClaim() {
            return new NewClaim(
                    market,
                    productLine,
                    policyNumber,
                    new Claimant(claimantName, claimantEmail, claimantPhone),
                    incidentAt,
                    incidentDescription,
                    incidentLocation);
        }
    }

    public record RequestInformation(
            @NotBlank @Size(max = 1000) String prompt,
            @Future Instant dueAt) {
    }

    public record ProvideInformation(
            @NotBlank @Size(max = 4000) String response) {
    }

    /** A null reserve means "leave the existing estimate alone". */
    public record RecordAssessment(
            @DecimalMin("0.00") BigDecimal reserveAmount,
            @Size(max = 2000) String notes) {
    }

    public record Settle(
            @NotNull @DecimalMin(value = "0.00", inclusive = false) BigDecimal amount,
            @Size(max = 2000) String notes) {
    }

    public record Reject(
            @NotBlank @Size(max = 2000) String reason) {
    }

    public record ReviseReserve(
            @NotNull @DecimalMin("0.00") BigDecimal amount,
            @Size(max = 2000) String reason) {
    }

    public record Withdraw(
            @Size(max = 2000) String reason) {
    }
}
