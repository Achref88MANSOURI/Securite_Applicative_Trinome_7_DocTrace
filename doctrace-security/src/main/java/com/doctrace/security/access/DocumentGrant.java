package com.doctrace.security.access;

import java.time.Instant;
import java.util.Objects;
import java.util.Set;

/** An individual, revocable and time-bounded grant persisted by the document service. */
public record DocumentGrant(Set<DocumentAction> actions, Instant expiresAt) {
    public DocumentGrant {
        Objects.requireNonNull(actions, "actions");
        actions = Set.copyOf(actions);
        if (actions.isEmpty()) throw new IllegalArgumentException("actions must not be empty");
        if (actions.stream().anyMatch(a -> a == DocumentAction.MANAGE_ACL || a == DocumentAction.PUBLISH_VERSION)) {
            throw new IllegalArgumentException("publisher owner operations must not be delegated by reader grants");
        }
    }
    public boolean permits(DocumentAction action, Instant now) {
        return actions.contains(action) && (expiresAt == null || expiresAt.isAfter(now));
    }
}
