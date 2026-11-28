package com.doctrace.core.id;

import java.util.UUID;

/** Identifier of a published document. Knowing it grants no access (SR-04). */
public record DocumentId(UUID value) {

    public DocumentId {
        Uuids.require(value, "documentId");
    }

    public static DocumentId random() {
        return new DocumentId(UUID.randomUUID());
    }

    public static DocumentId parse(String text) {
        return new DocumentId(Uuids.parse(text, "documentId"));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
