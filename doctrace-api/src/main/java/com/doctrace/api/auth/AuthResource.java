package com.doctrace.api.auth;

import com.doctrace.security.access.RoleNames;
import com.doctrace.security.session.CsrfTokens;
import jakarta.annotation.security.RolesAllowed;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import jakarta.ws.rs.core.SecurityContext;
import java.net.URI;
import java.util.Map;

/** OIDC browser interaction is handled by Elytron in WildFly, not by custom token parsing. */
@Path("/auth")
@Produces(MediaType.APPLICATION_JSON)
public class AuthResource {
    @Context SecurityContext security;
    @Context HttpServletRequest servletRequest;

    /** Browser top-level navigation; a Servlet OIDC challenge happens before this method. */
    @GET @Path("/login")
    @RolesAllowed({RoleNames.ADMIN, RoleNames.PUBLISHER, RoleNames.READER, RoleNames.AUDITOR})
    public Response login() {
        return noStore(Response.seeOther(URI.create("/"))).build();
    }

    @GET @Path("/me")
    @RolesAllowed({RoleNames.ADMIN, RoleNames.PUBLISHER, RoleNames.READER, RoleNames.AUDITOR})
    public Response me() {
        var principal = security == null ? null : security.getUserPrincipal();
        if (principal == null) return ProblemResponses.unauthenticated();
        var roles = RoleNames.ALL.stream().filter(security::isUserInRole).toList();
        return noStore(Response.ok(Map.of("subject", principal.getName(), "roles", roles))).build();
    }

    /** Issues/returns a session-bound synchronizer token; never store it in browser persistence. */
    @GET @Path("/csrf")
    @RolesAllowed({RoleNames.ADMIN, RoleNames.PUBLISHER, RoleNames.READER, RoleNames.AUDITOR})
    public Response csrf() {
        if (security == null || security.getUserPrincipal() == null) return ProblemResponses.unauthenticated();
        HttpSession session = servletRequest.getSession(true);
        String token;
        synchronized (session) {
            Object stored = session.getAttribute(CsrfProtectionFilter.SESSION_ATTRIBUTE);
            token = stored instanceof String current ? current : CsrfTokens.generate();
            session.setAttribute(CsrfProtectionFilter.SESSION_ATTRIBUTE, token);
        }
        return noStore(Response.ok(Map.of("csrfToken", token))).build();
    }

    /**
     * CSRF-protected logout intent. The browser MUST top-level navigate to logoutUrl.
     * Do not invalidate the session here: Elytron needs its OIDC session for RP-initiated logout.
     * The '/oidc/logout' endpoint is handled by Elytron's configured logout-path, not JAX-RS.
     */
    @POST @Path("/logout")
    @RolesAllowed({RoleNames.ADMIN, RoleNames.PUBLISHER, RoleNames.READER, RoleNames.AUDITOR})
    public Response logout() {
        return noStore(Response.ok(Map.of("logoutUrl", "/api/oidc/logout"))).build();
    }

    private static Response.ResponseBuilder noStore(Response.ResponseBuilder builder) {
        return builder.header("Cache-Control", "no-store, private")
                .header("Pragma", "no-cache")
                .header("Vary", "Cookie")
                .header("X-Content-Type-Options", "nosniff");
    }
}
