package com.doctrace.security.session;

import org.junit.jupiter.api.Test;
import static com.doctrace.security.session.CsrfGuard.Decision.*;
import static org.junit.jupiter.api.Assertions.*;

class CsrfGuardTest {
    private final String token = CsrfTokens.generate();
    @Test void safeMethodsDoNotRequireCsrf() {
        assertEquals(ALLOW, CsrfGuard.check("GET", false, null, null, null));
        assertEquals(ALLOW, CsrfGuard.check("OPTIONS", false, null, null, "cross-site"));
    }
    @Test void unauthenticatedMutationIsRejected() {
        assertEquals(UNAUTHENTICATED, CsrfGuard.check("POST", false, token, token, "same-origin"));
    }
    @Test void missingWrongAndCrossSiteTokenAreRejected() {
        assertEquals(FORBIDDEN, CsrfGuard.check("POST", true, token, null, "same-origin"));
        assertEquals(FORBIDDEN, CsrfGuard.check("DELETE", true, token, "wrong", "same-origin"));
        assertEquals(FORBIDDEN, CsrfGuard.check("POST", true, token, token, "cross-site"));
        assertEquals(FORBIDDEN, CsrfGuard.check(null, true, token, token, "same-origin"));
    }
    @Test void validSessionTokenAllowsMutation() {
        assertEquals(ALLOW, CsrfGuard.check("POST", true, token, token, "same-origin"));
        assertEquals(ALLOW, CsrfGuard.check("PATCH", true, token, token, "same-site"));
    }
}
