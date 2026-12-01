package com.doctrace.api.auth;

import jakarta.annotation.Priority;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.ResourceInfo;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.SecurityContext;
import jakarta.ws.rs.ext.Provider;

/** Additional deny-by-default protection after container OIDC authentication. */
@Provider
@Priority(Priorities.AUTHORIZATION)
public class ExplicitRestAuthorizationFilter implements ContainerRequestFilter {
    @Context ResourceInfo resourceInfo;
    @Override
    public void filter(ContainerRequestContext request) {
        SecurityContext security = request.getSecurityContext();
        boolean authenticated = security != null && security.getUserPrincipal() != null;
        RestAuthorizationRules.Result result = RestAuthorizationRules.evaluate(
                resourceInfo == null ? null : resourceInfo.getResourceMethod(),
                resourceInfo == null ? null : resourceInfo.getResourceClass(),
                authenticated, role -> security != null && security.isUserInRole(role));
        switch (result) {
            case ALLOW -> { }
            case UNAUTHENTICATED -> request.abortWith(ProblemResponses.unauthenticated());
            case FORBIDDEN -> request.abortWith(ProblemResponses.forbidden());
        }
    }
}
