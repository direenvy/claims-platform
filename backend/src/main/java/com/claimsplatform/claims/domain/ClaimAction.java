package com.claimsplatform.claims.domain;

/**
 * The actions that can move a claim between states.
 *
 * <p>Separating actions from states is what lets the API, the UI and the tests all
 * ask the same question ("what can be done to this claim now?") and get one answer
 * from {@link ClaimLifecycle} rather than three implementations of it.
 */
public enum ClaimAction {
    ASSIGN,
    REQUEST_INFORMATION,
    PROVIDE_INFORMATION,
    ASSESS,
    SETTLE,
    REJECT,
    WITHDRAW
}
