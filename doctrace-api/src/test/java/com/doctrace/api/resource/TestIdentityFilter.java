package com.doctrace.api.resource;

import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.container.PreMatching;
import jakarta.ws.rs.core.SecurityContext;
import java.security.Principal;

/**
 * TEST ONLY: stands in for the container's authentication (decision 1: real tokens later).
 * It puts the user named in the X-Test-User header into the SecurityContext, which is what
 * the container does after verifying a token. Production code reads only the SecurityContext.
 */
@PreMatching
final class TestIdentityFilter implements ContainerRequestFilter {

    static final String HEADER = "X-Test-User";

    @Override
    public void filter(ContainerRequestContext request) {
        String user = request.getHeaderString(HEADER);
        if (user == null) {
            return;
        }
        Principal principal = () -> user;
        request.setSecurityContext(new SecurityContext() {
            @Override
            public Principal getUserPrincipal() {
                return principal;
            }

            @Override
            public boolean isUserInRole(String role) {
                return false;
            }

            @Override
            public boolean isSecure() {
                return true;
            }

            @Override
            public String getAuthenticationScheme() {
                return "Bearer";
            }
        });
    }
}
