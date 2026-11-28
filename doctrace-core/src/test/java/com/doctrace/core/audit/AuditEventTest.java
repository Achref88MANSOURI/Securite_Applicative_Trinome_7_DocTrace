package com.doctrace.core.audit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.CorrelationId;
import com.doctrace.core.id.UserId;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class AuditEventTest {

    private static final Instant NOW = Instant.parse("2026-11-28T10:00:00Z");

    private static AuditEvent withDetail(String detail) {
        return AuditEvent.of(NOW, AuditEventType.DISTRIBUTION, new UserId("reader-a"), UUID.randomUUID(),
                AuditOutcome.FAILURE, CorrelationId.random(), detail);
    }

    @Test
    void acceptsCodesAsDetail() {
        assertEquals("MARKING_FAILED", withDetail("MARKING_FAILED").detail());
        assertTrue(withDetail(null).detailIfAny().isEmpty());
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "lower", "Bearer eyJhbGciOi", "WITH SPACE", "A2345678901234567890123456789012345678901234567890123456789012345","1STARTS_WITH_DIGIT"})
    void rejectsFreeTextDetail(String detail) {
        assertThrows(InvalidInputException.class, () -> withDetail(detail));
    }

    @Test
    void systemEventsHaveNoActor() {
        AuditEvent e = AuditEvent.of(NOW, AuditEventType.INTEGRITY_ALERT, null, UUID.randomUUID(),
                AuditOutcome.FAILURE, CorrelationId.random(), null);

        assertTrue(e.actorIfAny().isEmpty());
    }

    @Test
    void requiresTheFieldsListedInSr15() {
        UUID object = UUID.randomUUID();
        CorrelationId corr = CorrelationId.random();
        assertThrows(InvalidInputException.class, () -> AuditEvent.of(null, AuditEventType.DISTRIBUTION, null, object, AuditOutcome.SUCCESS, corr, null));
        assertThrows(InvalidInputException.class, () -> AuditEvent.of(NOW, null, null, object, AuditOutcome.SUCCESS, corr, null));
        assertThrows(InvalidInputException.class, () -> AuditEvent.of(NOW, AuditEventType.DISTRIBUTION, null, null, AuditOutcome.SUCCESS, corr, null));
        assertThrows(InvalidInputException.class, () -> AuditEvent.of(NOW, AuditEventType.DISTRIBUTION, null, object, null, corr, null));
        assertThrows(InvalidInputException.class, () -> AuditEvent.of(NOW, AuditEventType.DISTRIBUTION, null, object, AuditOutcome.SUCCESS, null, null));
    }

    @Test
    void timestampIsRoundedDownToTheMillisecond() {
        AuditEvent e = AuditEvent.of(Instant.parse("2026-11-28T10:00:00.987654321Z"), AuditEventType.DISTRIBUTION,
                null, UUID.randomUUID(), AuditOutcome.SUCCESS, CorrelationId.random(), null);

        assertEquals(Instant.parse("2026-11-28T10:00:00.987Z"), e.occurredAt());
    }

    @Test
    void eachEventGetsItsOwnId() {
        assertNotEquals(withDetail(null).eventId(), withDetail(null).eventId());
    }
}
