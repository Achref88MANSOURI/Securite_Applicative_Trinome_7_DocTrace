package com.doctrace.api.auth;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import org.junit.jupiter.api.Test;
import java.lang.reflect.Method;
import static com.doctrace.api.auth.RestAuthorizationRules.Result.*;
import static org.junit.jupiter.api.Assertions.*;

class RestAuthorizationRulesTest {
    static class Unmarked { public void action() { } }
    static class Endpoint {
        @PermitAll public void health() { }
        @RolesAllowed("READER") public void read() { }
        @DenyAll public void disabled() { }
    }
    @RolesAllowed("ADMIN")
    static class RestrictedClass { public void any() { } }
    @DenyAll
    static class DeniedClass { @PermitAll public void override() { } }
    static class Conflicting {
        @RolesAllowed("ADMIN") @PermitAll public void both() { }
    }
    private static RestAuthorizationRules.Result evaluate(Class<?> type, String name,
                                                            boolean loggedIn, String role) throws Exception {
        Method method = type.getDeclaredMethod(name);
        return RestAuthorizationRules.evaluate(method, type, loggedIn, role::equals);
    }
    @Test void publicEndpointAllowedToAnonymous() throws Exception {
        assertEquals(ALLOW, evaluate(Endpoint.class, "health", false, ""));
    }
    @Test void missingAnnotationFailsClosed() throws Exception {
        assertEquals(FORBIDDEN, evaluate(Unmarked.class, "action", true, "ADMIN"));
    }
    @Test void protectedEndpointNeedsIdentityAndRole() throws Exception {
        assertEquals(UNAUTHENTICATED, evaluate(Endpoint.class, "read", false, "READER"));
        assertEquals(FORBIDDEN, evaluate(Endpoint.class, "read", true, "PUBLISHER"));
        assertEquals(ALLOW, evaluate(Endpoint.class, "read", true, "READER"));
    }
    @Test void explicitDenyAlwaysWins() throws Exception {
        assertEquals(FORBIDDEN, evaluate(Endpoint.class, "disabled", true, "ADMIN"));
        assertEquals(FORBIDDEN, evaluate(DeniedClass.class, "override", true, "ADMIN"));
    }
    @Test void classLevelRoleIsSupported() throws Exception {
        assertEquals(ALLOW, evaluate(RestrictedClass.class, "any", true, "ADMIN"));
        assertEquals(FORBIDDEN, evaluate(RestrictedClass.class, "any", true, "READER"));
    }
    @Test void contradictoryAnnotationsFailClosed() throws Exception {
        assertEquals(FORBIDDEN, evaluate(Conflicting.class, "both", true, "ADMIN"));
    }
}
