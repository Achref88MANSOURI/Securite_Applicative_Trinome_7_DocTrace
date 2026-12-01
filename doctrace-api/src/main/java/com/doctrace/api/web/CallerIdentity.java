package com.doctrace.api.web;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.UserId;
import jakarta.ws.rs.core.SecurityContext;
import java.security.Principal;

/**
 * The only way the REST layer learns who is calling: the principal the container put in
 * the {@link SecurityContext} after verifying the token. Headers, query parameters and
 * bodies are never used for identity (SR-04).
 */
public final class CallerIdentity {

    private CallerIdentity() {
    }

    public static UserId require(SecurityContext context) {
        Principal principal;
        try {
            principal = context == null ? null : context.getUserPrincipal();
        } catch (RuntimeException e) {
            // No security context could be found for this request: it is not authenticated.
            throw new NotAuthenticatedException();
        }
        if (principal == null || principal.getName() == null) {
            throw new NotAuthenticatedException();
        }
        try {
            return new UserId(principal.getName());
        } catch (InvalidInputException e) {
            throw new NotAuthenticatedException();
        }
    }
}
