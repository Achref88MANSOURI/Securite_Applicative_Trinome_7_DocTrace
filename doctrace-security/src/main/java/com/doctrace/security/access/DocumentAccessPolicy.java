package com.doctrace.security.access;

import java.time.Clock;
import java.util.Objects;

/**
 * Deny-by-default document authorization with publisher ownership, role, classification,
 * account status and per-reader grant expiration/revocation.
 * DO NOT construct Actor or DocumentAcl from client-supplied fields: use authoritative data.
 */
public final class DocumentAccessPolicy {
    private final Clock clock;
    public DocumentAccessPolicy() { this(Clock.systemUTC()); }
    public DocumentAccessPolicy(Clock clock) { this.clock = Objects.requireNonNull(clock, "clock"); }

    public boolean allowed(Actor actor, DocumentAcl acl, DocumentAction action) {
        if (actor == null || acl == null || action == null || !actor.active() || !acl.active()) return false;
        if (actor.clearanceLevel() < acl.classificationLevel()) return false;
        boolean publisherOwner = actor.has(Role.PUBLISHER) && acl.ownerSubject().equals(actor.subject());
        return switch (action) {
            case MANAGE_ACL, PUBLISH_VERSION -> publisherOwner;
            case READ_COPY, ISSUE_COPY -> {
                if (publisherOwner) yield true;
                DocumentGrant grant = acl.readerGrants().get(actor.subject());
                yield actor.has(Role.READER) && grant != null && grant.permits(action, clock.instant());
            }
        };
    }
}
