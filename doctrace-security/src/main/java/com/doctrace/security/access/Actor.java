package com.doctrace.security.access;

import java.util.Objects;
import java.util.Set;

/** Trusted user snapshot from validated OIDC identity AND authoritative account records. */
public record Actor(String subject, Set<Role> roles, boolean active, int clearanceLevel) {
    public Actor {
        if (subject == null || subject.isBlank()) throw new IllegalArgumentException("subject required");
        Objects.requireNonNull(roles, "roles");
        roles = Set.copyOf(roles);
        if (clearanceLevel < 0) throw new IllegalArgumentException("clearanceLevel must be nonnegative");
    }

    public boolean has(Role role) { return roles.contains(role); }
}
