package com.doctrace.core.model;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.UserId;
import java.util.EnumSet;
import java.util.Set;

/**
 * A user's account as stored by DocTrace. The token only proves who the user is;
 * roles, clearance and the active flag are always read from here (spec 5.7).
 */
public record Account(UserId userId, Set<Role> roles, ConfidentialityLevel clearance, boolean active) {

    public Account {
        if (userId == null || roles == null || clearance == null) {
            throw new InvalidInputException("userId, roles and clearance are required");
        }
        roles = roles.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(roles));
    }

    public boolean hasRole(Role role) {
        return roles.contains(role);
    }
}
