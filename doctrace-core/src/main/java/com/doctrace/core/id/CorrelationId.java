package com.doctrace.core.id;

import java.util.UUID;

/** Links every audit event produced by one request (SR-15). */
public record CorrelationId(UUID value) {

    public CorrelationId {
        Uuids.require(value, "correlationId");
    }

    public static CorrelationId random() {
        return new CorrelationId(UUID.randomUUID());
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
