package com.claimsplatform.claims.domain;

import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * The claim state machine, as one table.
 *
 * <p>This is the most important class in the codebase: it is the only place that
 * knows which actions are legal when. The UI asks it what buttons to show, the API
 * asks it whether to accept a command, and the tests assert against the table
 * directly. Nothing else is allowed to encode lifecycle rules.
 *
 * <pre>
 * SUBMITTED ──assign──&gt; ASSIGNED ──request-info──&gt; INFO_REQUESTED
 *                          |  ^                          |
 *                          |  +────────provide-info──────+
 *                          |
 *                          +──assess──&gt; ASSESSED ──settle──&gt; SETTLED
 *                                           |     ──reject──&gt; REJECTED
 *                                           +──request-info──&gt; INFO_REQUESTED
 * </pre>
 *
 * <p>Two deliberate rules worth defending:
 * <ul>
 *   <li>A decision (settle or reject) is only reachable from {@code ASSESSED}. An
 *       insurer should not be able to pay or refuse a claim nobody assessed.</li>
 *   <li>{@code WITHDRAW} is available from every open state, because a claimant can
 *       change their mind at any point before closure.</li>
 * </ul>
 *
 * <p>Not modelled: reassignment between officers, and outright rejection at triage.
 * Both are real, both are cut for time, and both are additions to this table rather
 * than changes to anything else — which is the point of keeping it in one place.
 */
public final class ClaimLifecycle {

    private static final Map<ClaimStatus, Map<ClaimAction, ClaimStatus>> TRANSITIONS = buildTransitions();

    private ClaimLifecycle() {
    }

    private static Map<ClaimStatus, Map<ClaimAction, ClaimStatus>> buildTransitions() {
        Map<ClaimStatus, Map<ClaimAction, ClaimStatus>> table = new EnumMap<>(ClaimStatus.class);
        for (ClaimStatus status : ClaimStatus.values()) {
            table.put(status, new EnumMap<>(ClaimAction.class));
        }

        table.get(ClaimStatus.SUBMITTED).put(ClaimAction.ASSIGN, ClaimStatus.ASSIGNED);
        table.get(ClaimStatus.SUBMITTED).put(ClaimAction.WITHDRAW, ClaimStatus.WITHDRAWN);

        table.get(ClaimStatus.ASSIGNED).put(ClaimAction.REQUEST_INFORMATION, ClaimStatus.INFO_REQUESTED);
        table.get(ClaimStatus.ASSIGNED).put(ClaimAction.ASSESS, ClaimStatus.ASSESSED);
        table.get(ClaimStatus.ASSIGNED).put(ClaimAction.WITHDRAW, ClaimStatus.WITHDRAWN);

        table.get(ClaimStatus.INFO_REQUESTED).put(ClaimAction.PROVIDE_INFORMATION, ClaimStatus.ASSIGNED);
        table.get(ClaimStatus.INFO_REQUESTED).put(ClaimAction.WITHDRAW, ClaimStatus.WITHDRAWN);

        table.get(ClaimStatus.ASSESSED).put(ClaimAction.SETTLE, ClaimStatus.SETTLED);
        table.get(ClaimStatus.ASSESSED).put(ClaimAction.REJECT, ClaimStatus.REJECTED);
        table.get(ClaimStatus.ASSESSED).put(ClaimAction.REQUEST_INFORMATION, ClaimStatus.INFO_REQUESTED);
        table.get(ClaimStatus.ASSESSED).put(ClaimAction.WITHDRAW, ClaimStatus.WITHDRAWN);

        Map<ClaimStatus, Map<ClaimAction, ClaimStatus>> unmodifiable = new EnumMap<>(ClaimStatus.class);
        table.forEach((status, actions) -> unmodifiable.put(status, Collections.unmodifiableMap(actions)));
        return Collections.unmodifiableMap(unmodifiable);
    }

    public static boolean isAllowed(ClaimStatus from, ClaimAction action) {
        return TRANSITIONS.get(require(from)).containsKey(require(action));
    }

    /**
     * @return the status the claim moves to
     * @throws IllegalClaimTransitionException if the action is not legal from {@code from}
     */
    public static ClaimStatus next(ClaimStatus from, ClaimAction action) {
        ClaimStatus to = TRANSITIONS.get(require(from)).get(require(action));
        if (to == null) {
            throw new IllegalClaimTransitionException(from, action);
        }
        return to;
    }

    /** What a user can do to a claim in this state. Drives the officer UI's available actions. */
    public static Set<ClaimAction> allowedActions(ClaimStatus from) {
        return Collections.unmodifiableSet(TRANSITIONS.get(require(from)).keySet());
    }

    private static ClaimStatus require(ClaimStatus status) {
        if (status == null) {
            throw new IllegalArgumentException("status is required");
        }
        return status;
    }

    private static ClaimAction require(ClaimAction action) {
        if (action == null) {
            throw new IllegalArgumentException("action is required");
        }
        return action;
    }
}
