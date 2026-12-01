package com.claimsplatform.shared.web;

import com.claimsplatform.claims.application.ClaimNotFoundException;
import com.claimsplatform.claims.domain.ClaimAction;
import com.claimsplatform.claims.domain.ClaimLifecycle;
import com.claimsplatform.claims.domain.ClaimRuleViolationException;
import com.claimsplatform.claims.domain.IllegalClaimTransitionException;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Translates domain and infrastructure failures into HTTP, in one place.
 *
 * <p>The mapping is the interesting part, and it is deliberate:
 *
 * <ul>
 *   <li><b>409 for an illegal transition</b>, not 400. The request was well-formed; it
 *       is the claim's current state that makes it impossible. The response also lists
 *       the actions that <i>are</i> available, so a client that raced can recover
 *       without guessing.</li>
 *   <li><b>409 for an optimistic-lock failure.</b> Two officers acted on one claim and
 *       the second lost. The client should reload and decide, which is exactly what a
 *       conflict means.</li>
 *   <li><b>404, never 403, for someone else's claim.</b> Distinguishing them would
 *       confirm that a reference exists to a caller with no right to know.</li>
 *   <li><b>400 for a domain {@code IllegalArgumentException}.</b> The aggregate
 *       validates independently of Bean Validation, so a rule only the domain knows
 *       still produces a sensible status rather than a 500.</li>
 * </ul>
 */
@RestControllerAdvice
public class ApiExceptionHandler {

    @ExceptionHandler(ClaimNotFoundException.class)
    public ResponseEntity<ApiError> notFound(ClaimNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ApiError.of("CLAIM_NOT_FOUND", ex.getMessage()));
    }

    @ExceptionHandler(IllegalClaimTransitionException.class)
    public ResponseEntity<ApiError> illegalTransition(IllegalClaimTransitionException ex) {
        List<String> allowed = ClaimLifecycle.allowedActions(ex.from()).stream()
                .map(ClaimAction::name)
                .toList();
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("ILLEGAL_TRANSITION", ex.getMessage(),
                        allowed.isEmpty() ? List.of("this claim is closed") : allowed));
    }

    @ExceptionHandler(ClaimRuleViolationException.class)
    public ResponseEntity<ApiError> ruleViolation(ClaimRuleViolationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("RULE_VIOLATION", ex.getMessage()));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ApiError> concurrentModification(OptimisticLockingFailureException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("CONCURRENT_MODIFICATION",
                        "this claim was changed by someone else; reload it and try again"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ApiError> integrityViolation(DataIntegrityViolationException ex) {
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ApiError.of("CONFLICT", "the request conflicts with existing data"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> invalidBody(MethodArgumentNotValidException ex) {
        List<String> fieldErrors = ex.getBindingResult().getFieldErrors().stream()
                .map(error -> "%s: %s".formatted(error.getField(), error.getDefaultMessage()))
                .sorted()
                .toList();
        return ResponseEntity.badRequest()
                .body(ApiError.of("VALIDATION_FAILED", "the request body is not valid", fieldErrors));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ApiError> invalidArgument(IllegalArgumentException ex) {
        return ResponseEntity.badRequest()
                .body(ApiError.of("INVALID_REQUEST", ex.getMessage()));
    }

    @ExceptionHandler(UnauthenticatedException.class)
    public ResponseEntity<ApiError> unauthenticated(UnauthenticatedException ex) {
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ApiError.of("UNAUTHENTICATED", ex.getMessage()));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ApiError> forbidden(ForbiddenException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ApiError.of("FORBIDDEN", ex.getMessage()));
    }
}
