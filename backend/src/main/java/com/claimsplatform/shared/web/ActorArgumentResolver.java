package com.claimsplatform.shared.web;

import com.claimsplatform.shared.Actor;
import com.claimsplatform.shared.ActorType;
import java.util.Locale;
import org.springframework.core.MethodParameter;
import org.springframework.web.bind.support.WebDataBinderFactory;
import org.springframework.web.context.request.NativeWebRequest;
import org.springframework.web.method.support.HandlerMethodArgumentResolver;
import org.springframework.web.method.support.ModelAndViewContainer;

/**
 * Supplies the calling {@link Actor} to any controller method that asks for one.
 *
 * <p><b>This is the stub.</b> Identity comes from two request headers rather than a
 * verified credential, which means anyone can claim to be anyone — unacceptable in
 * production and entirely adequate for demonstrating the rest of the system.
 *
 * <p>It is isolated here on purpose. Every controller and service takes an {@code Actor}
 * and never touches a header, so replacing this with JWT validation plus per-market
 * authorisation is a change to one class. That is the whole reason for the indirection:
 * the alternative — reading headers in each controller — would spread the stub across
 * the codebase and make the real implementation a rewrite.
 *
 * <p>See docs/architecture-plan.md §8 for what a real implementation needs.
 */
public class ActorArgumentResolver implements HandlerMethodArgumentResolver {

    static final String USER_HEADER = "X-User-Id";
    static final String ROLE_HEADER = "X-User-Role";

    @Override
    public boolean supportsParameter(MethodParameter parameter) {
        return Actor.class.equals(parameter.getParameterType());
    }

    @Override
    public Object resolveArgument(MethodParameter parameter,
                                  ModelAndViewContainer mavContainer,
                                  NativeWebRequest webRequest,
                                  WebDataBinderFactory binderFactory) {
        String id = webRequest.getHeader(USER_HEADER);
        if (id == null || id.isBlank()) {
            throw new UnauthenticatedException(
                    "%s header is required (authentication is stubbed in this build)".formatted(USER_HEADER));
        }

        String role = webRequest.getHeader(ROLE_HEADER);
        if (role == null || role.isBlank()) {
            throw new UnauthenticatedException("%s header is required".formatted(ROLE_HEADER));
        }

        try {
            return new Actor(id.trim(), ActorType.valueOf(role.trim().toUpperCase(Locale.ROOT)));
        } catch (IllegalArgumentException ex) {
            throw new UnauthenticatedException("unknown %s: %s".formatted(ROLE_HEADER, role));
        }
    }
}
