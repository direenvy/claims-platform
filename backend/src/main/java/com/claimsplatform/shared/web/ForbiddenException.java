package com.claimsplatform.shared.web;

/** The caller is known but is not allowed to perform this action. */
public class ForbiddenException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public ForbiddenException(String message) {
        super(message);
    }
}
