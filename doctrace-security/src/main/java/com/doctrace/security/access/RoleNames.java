package com.doctrace.security.access;

/** One shared definition for Keycloak realm roles and Jakarta REST annotations. */
public final class RoleNames {
    public static final String ADMIN = "ADMIN";
    public static final String PUBLISHER = "PUBLISHER";
    public static final String READER = "READER";
    public static final String AUDITOR = "AUDITOR";
    public static final java.util.List<String> ALL = java.util.List.of(ADMIN, PUBLISHER, READER, AUDITOR);
    private RoleNames() { }
}
