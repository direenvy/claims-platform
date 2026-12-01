package com.claimsplatform.shared.web;

import java.util.List;

/**
 * The single error shape the API returns.
 *
 * <p>{@code code} is a stable machine-readable token the frontend can branch on;
 * {@code message} is for a human; {@code details} carries field errors or, for a
 * rejected state transition, the actions that <i>would</i> have been legal — which is
 * considerably more useful to a client than "409".
 */
public record ApiError(String code, String message, List<String> details) {

    public static ApiError of(String code, String message) {
        return new ApiError(code, message, List.of());
    }

    public static ApiError of(String code, String message, List<String> details) {
        return new ApiError(code, message, details);
    }
}
