package com.doctrace.security.session;

import java.util.Locale;
import java.util.Set;

/** Pure CSRF enforcement policy for session-cookie authenticated browser requests. */
public final class CsrfGuard {
    public enum Decision { ALLOW, UNAUTHENTICATED, FORBIDDEN }
    private static final Set<String> SAFE = Set.of("GET", "HEAD", "OPTIONS");
    private static final Set<String> ACCEPTED_SITES = Set.of("same-origin", "same-site", "none");
    private CsrfGuard() { }

    public static Decision check(String method, boolean authenticated, String expected,
                                 String provided, String fetchSite) {
        if (method == null) return Decision.FORBIDDEN;
        if (SAFE.contains(method.toUpperCase(Locale.ROOT))) return Decision.ALLOW;
        if (!authenticated) return Decision.UNAUTHENTICATED;
        if (fetchSite != null && !ACCEPTED_SITES.contains(fetchSite)) return Decision.FORBIDDEN;
        return CsrfTokens.matches(expected, provided) ? Decision.ALLOW : Decision.FORBIDDEN;
    }
}
