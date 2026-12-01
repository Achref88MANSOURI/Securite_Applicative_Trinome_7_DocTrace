package com.doctrace.api.auth;

import jakarta.annotation.security.DenyAll;
import jakarta.annotation.security.PermitAll;
import jakarta.annotation.security.RolesAllowed;
import java.lang.reflect.AnnotatedElement;
import java.lang.reflect.Method;
import java.util.Arrays;
import java.util.Objects;
import java.util.function.Predicate;

/** Pure annotation evaluator. Runtime enforcement is independent of RESTEasy policy switches. */
public final class RestAuthorizationRules {
    public enum Result { ALLOW, UNAUTHENTICATED, FORBIDDEN }
    private RestAuthorizationRules() { }

    public static Result evaluate(Method method, Class<?> resourceType,
                                  boolean authenticated, Predicate<String> hasRole) {
        Objects.requireNonNull(hasRole, "hasRole");
        if (method == null || resourceType == null) return Result.FORBIDDEN;
        if (policyCount(resourceType) > 1 || policyCount(method) > 1) return Result.FORBIDDEN;
        if (resourceType.isAnnotationPresent(DenyAll.class)) return Result.FORBIDDEN;
        // Method policy takes precedence over inherited class policy, except class DenyAll.
        AnnotatedElement effective = policyCount(method) == 1 ? method : resourceType;
        if (effective.isAnnotationPresent(DenyAll.class)) return Result.FORBIDDEN;
        if (effective.isAnnotationPresent(PermitAll.class)) return Result.ALLOW;
        RolesAllowed allowed = effective.getAnnotation(RolesAllowed.class);
        if (allowed == null || allowed.value().length == 0) return Result.FORBIDDEN;
        if (!authenticated) return Result.UNAUTHENTICATED;
        return Arrays.stream(allowed.value()).anyMatch(role -> role != null && !role.isBlank() && hasRole.test(role))
                ? Result.ALLOW : Result.FORBIDDEN;
    }

    public static int policyCount(AnnotatedElement element) {
        return (element.isAnnotationPresent(DenyAll.class) ? 1 : 0)
                + (element.isAnnotationPresent(PermitAll.class) ? 1 : 0)
                + (element.isAnnotationPresent(RolesAllowed.class) ? 1 : 0);
    }
}
