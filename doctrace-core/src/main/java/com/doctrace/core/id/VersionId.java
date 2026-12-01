package com.doctrace.core.id;

import java.util.UUID;

/** Identifier of one published file of a document; a new edition gets a new version. */
public record VersionId(UUID value) {

    public VersionId {
        Uuids.require(value, "versionId");
    }

    public static VersionId random() {
        return new VersionId(UUID.randomUUID());
    }

    public static VersionId parse(String text) {
        return new VersionId(Uuids.parse(text, "versionId"));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
