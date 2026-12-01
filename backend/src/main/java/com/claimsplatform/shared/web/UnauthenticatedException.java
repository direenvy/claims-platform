package com.claimsplatform.shared.web;

/**
 * No caller identity could be established.
 *
 * <p>Identity is stubbed in this build — it comes from request headers rather than a
 * verified token — but the failure mode is modelled properly so that dropping in real
 * authentication changes the resolver and nothing else.
 */
public class UnauthenticatedException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public UnauthenticatedException(String message) {
        super(message);
    }
}
