package com.doctrace.core.id;

import java.util.UUID;

/** Unique identifier of one issued copy (SR-13). Generated server-side from a CSPRNG. */
public record DistributionId(UUID value) {

    public DistributionId {
        Uuids.require(value, "distributionId");
    }

    /** {@link UUID#randomUUID()} uses SecureRandom, so identifiers cannot be guessed. */
    public static DistributionId random() {
        return new DistributionId(UUID.randomUUID());
    }

    public static DistributionId parse(String text) {
        return new DistributionId(Uuids.parse(text, "distributionId"));
    }

    @Override
    public String toString() {
        return value.toString();
    }
}
