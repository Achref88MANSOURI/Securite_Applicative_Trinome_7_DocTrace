package com.doctrace.document.watermark;

import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.UserId;
import java.time.Instant;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.ThreadLocalRandom;

/** Marking requests for tests. Tags here are random test values, not real HMACs. */
final class Requests {

    static final Instant ISSUED = Instant.parse("2026-11-28T10:15:30Z");
    static final List<MarkPosition> THREE = List.of(
            new MarkPosition(0.1, 0.8), new MarkPosition(0.6, 0.5), new MarkPosition(0.3, 0.2));

    private Requests() {
    }

    static MarkingRequest forRecipient(String recipient) {
        return forRecipient(recipient, THREE);
    }

    static MarkingRequest forRecipient(String recipient, List<MarkPosition> positions) {
        byte[] tag = new byte[16];
        ThreadLocalRandom.current().nextBytes(tag);
        return new MarkingRequest(DistributionId.random(), new UserId(recipient), ISSUED,
                HexFormat.of().formatHex(tag), positions);
    }
}
