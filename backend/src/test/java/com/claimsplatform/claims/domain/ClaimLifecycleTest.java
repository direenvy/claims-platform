package com.claimsplatform.claims.domain;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatExceptionOfType;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.util.Set;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

/**
 * Tests the state machine as a set of properties rather than by restating the
 * transition table. Re-asserting the table line by line would only prove the table
 * equals itself; these tests assert the rules the table is supposed to encode, so
 * they still fail if someone adds a transition that breaks one.
 */
class ClaimLifecycleTest {

    @Test
    @DisplayName("a closed claim cannot be acted on at all")
    void terminalStatusesAllowNothing() {
        for (ClaimStatus status : ClaimStatus.values()) {
            if (status.isTerminal()) {
                assertThat(ClaimLifecycle.allowedActions(status))
                        .as("actions allowed from terminal status %s", status)
                        .isEmpty();
            }
        }
    }

    @Test
    @DisplayName("every open claim can be withdrawn: a claimant can always change their mind")
    void everyOpenStatusAllowsWithdrawal() {
        for (ClaimStatus status : ClaimStatus.values()) {
            if (status.isOpen()) {
                assertThat(ClaimLifecycle.isAllowed(status, ClaimAction.WITHDRAW))
                        .as("withdrawal from %s", status)
                        .isTrue();
                assertThat(ClaimLifecycle.next(status, ClaimAction.WITHDRAW))
                        .isEqualTo(ClaimStatus.WITHDRAWN);
            }
        }
    }

    @Test
    @DisplayName("a decision is only reachable from ASSESSED: nothing is paid or refused unassessed")
    void decisionsRequireAnAssessment() {
        for (ClaimStatus status : ClaimStatus.values()) {
            boolean expected = status == ClaimStatus.ASSESSED;
            assertThat(ClaimLifecycle.isAllowed(status, ClaimAction.SETTLE))
                    .as("settle from %s", status)
                    .isEqualTo(expected);
            assertThat(ClaimLifecycle.isAllowed(status, ClaimAction.REJECT))
                    .as("reject from %s", status)
                    .isEqualTo(expected);
        }
    }

    @Test
    @DisplayName("no transition leads back out of a closed claim")
    void noTransitionEscapesATerminalStatus() {
        for (ClaimStatus status : ClaimStatus.values()) {
            for (ClaimAction action : ClaimLifecycle.allowedActions(status)) {
                ClaimStatus destination = ClaimLifecycle.next(status, action);
                assertThat(status.isTerminal())
                        .as("%s is terminal yet allows %s", status, action)
                        .isFalse();
                assertThat(destination).isNotNull();
            }
        }
    }

    @Test
    @DisplayName("the happy path runs submitted -> assigned -> assessed -> settled")
    void happyPath() {
        ClaimStatus status = ClaimStatus.SUBMITTED;
        status = ClaimLifecycle.next(status, ClaimAction.ASSIGN);
        assertThat(status).isEqualTo(ClaimStatus.ASSIGNED);
        status = ClaimLifecycle.next(status, ClaimAction.ASSESS);
        assertThat(status).isEqualTo(ClaimStatus.ASSESSED);
        status = ClaimLifecycle.next(status, ClaimAction.SETTLE);
        assertThat(status).isEqualTo(ClaimStatus.SETTLED);
        assertThat(status.isTerminal()).isTrue();
    }

    @Test
    @DisplayName("asking the claimant a question and getting an answer returns the claim to the officer")
    void informationLoopReturnsToAssigned() {
        ClaimStatus status = ClaimLifecycle.next(ClaimStatus.ASSIGNED, ClaimAction.REQUEST_INFORMATION);
        assertThat(status).isEqualTo(ClaimStatus.INFO_REQUESTED);
        assertThat(ClaimLifecycle.next(status, ClaimAction.PROVIDE_INFORMATION))
                .isEqualTo(ClaimStatus.ASSIGNED);
    }

    @Test
    @DisplayName("an assessor can go back to the claimant for more information")
    void assessedCanReopenForInformation() {
        assertThat(ClaimLifecycle.next(ClaimStatus.ASSESSED, ClaimAction.REQUEST_INFORMATION))
                .isEqualTo(ClaimStatus.INFO_REQUESTED);
    }

    @Test
    @DisplayName("an illegal transition reports what was attempted")
    void illegalTransitionCarriesContext() {
        assertThatExceptionOfType(IllegalClaimTransitionException.class)
                .isThrownBy(() -> ClaimLifecycle.next(ClaimStatus.SUBMITTED, ClaimAction.SETTLE))
                .satisfies(ex -> {
                    assertThat(ex.from()).isEqualTo(ClaimStatus.SUBMITTED);
                    assertThat(ex.action()).isEqualTo(ClaimAction.SETTLE);
                })
                .withMessageContaining("SETTLE")
                .withMessageContaining("SUBMITTED");
    }

    @Test
    @DisplayName("the allowed-action set cannot be modified by callers")
    void allowedActionsAreUnmodifiable() {
        Set<ClaimAction> actions = ClaimLifecycle.allowedActions(ClaimStatus.ASSIGNED);
        assertThat(actions).contains(ClaimAction.ASSESS);
        assertThatExceptionOfType(UnsupportedOperationException.class)
                .isThrownBy(() -> actions.add(ClaimAction.SETTLE));
    }

    @Test
    void nullArgumentsAreRejected() {
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClaimLifecycle.next(null, ClaimAction.ASSIGN));
        assertThatIllegalArgumentException()
                .isThrownBy(() -> ClaimLifecycle.next(ClaimStatus.SUBMITTED, null));
    }
}
