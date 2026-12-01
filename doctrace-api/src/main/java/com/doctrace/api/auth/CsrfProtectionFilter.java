package com.doctrace.api.auth;

import com.doctrace.security.session.CsrfGuard;
import jakarta.annotation.Priority;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Priorities;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.container.ContainerRequestFilter;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.ext.Provider;

/** Session-cookie API CSRF filter: fails closed on every unsafe method. */
@Provider
@Priority(Priorities.AUTHORIZATION + 1)
public class CsrfProtectionFilter implements ContainerRequestFilter {
    public static final String CSRF_HEADER = "X-DocTrace-CSRF";
    public static final String SESSION_ATTRIBUTE = "doctrace.csrf";
    @Context HttpServletRequest servletRequest;

    @Override
    public void filter(ContainerRequestContext context) {
        var security = context.getSecurityContext();
        boolean authenticated = security != null && security.getUserPrincipal() != null;
        HttpSession session = servletRequest == null ? null : servletRequest.getSession(false);
        Object stored = session == null ? null : session.getAttribute(SESSION_ATTRIBUTE);
        String expected = stored instanceof String token ? token : null;
        CsrfGuard.Decision decision = CsrfGuard.check(
                context.getMethod(), authenticated, expected, context.getHeaderString(CSRF_HEADER),
                context.getHeaderString("Sec-Fetch-Site"));
        switch (decision) {
            case ALLOW -> { }
            case UNAUTHENTICATED -> context.abortWith(ProblemResponses.unauthenticated());
            case FORBIDDEN -> context.abortWith(ProblemResponses.forbidden());
        }
    }
}
