package com.doctrace.core.id;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.error.InvalidInputException;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class IdentifiersTest {

    private static final String CANONICAL = "123e4567-e89b-42d3-a456-426614174000";

    @Test
    void parsesCanonicalUuids() {
        assertEquals(UUID.fromString(CANONICAL), DocumentId.parse(CANONICAL).value());
        assertEquals(UUID.fromString(CANONICAL), VersionId.parse(CANONICAL).value());
        assertEquals(UUID.fromString(CANONICAL), DistributionId.parse(CANONICAL.toUpperCase()).value());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {
        "1-2-3-4-5",                                  // accepted by UUID.fromString, refused here
        "123e4567e89b42d3a456426614174000",           // no dashes
        "123e4567-e89b-42d3-a456-4266141740000",      // too long
        "{123e4567-e89b-42d3-a456-426614174000}",     // braces
        " 123e4567-e89b-42d3-a456-426614174000",      // whitespace
        "123e4567-e89b-42d3-a456-42661417400g",       // not hex
        "' OR 1=1 --"
    })
    void rejectsAnythingButACanonicalUuid(String text) {
        assertThrows(InvalidInputException.class, () -> DocumentId.parse(text));
        assertThrows(InvalidInputException.class, () -> DistributionId.parse(text));
    }

    @Test
    void rejectsNullValues() {
        assertThrows(InvalidInputException.class, () -> new DocumentId(null));
        assertThrows(InvalidInputException.class, () -> new VersionId(null));
        assertThrows(InvalidInputException.class, () -> new DistributionId(null));
        assertThrows(InvalidInputException.class, () -> new CorrelationId(null));
    }

    @Test
    void randomDistributionIdsDiffer() {
        assertNotEquals(DistributionId.random(), DistributionId.random());
    }

    @ParameterizedTest
    @ValueSource(strings = {"reader-a", "f81d4fae-7dec-11d0-a765-00a0c91e6bf6", "service-account:api", "a.b@c"})
    void acceptsTokenSubjects(String subject) {
        assertEquals(subject, new UserId(subject).value());
    }

    @ParameterizedTest
    @NullAndEmptySource
    @ValueSource(strings = {"two words", "tab\tchar", "line\nbreak", "<script>", "é"})
    void rejectsSubjectsOutsideTheAllowedCharacters(String subject) {
        assertThrows(InvalidInputException.class, () -> new UserId(subject));
    }

    @Test
    void rejectsSubjectsLongerThan255Characters() {
        new UserId("a".repeat(255));
        assertThrows(InvalidInputException.class, () -> new UserId("a".repeat(256)));
    }

    @Test
    void validationMessagesDoNotEchoTheInput() {
        InvalidInputException e = assertThrows(InvalidInputException.class, () -> DocumentId.parse("secret-value"));
        assertEquals(false, e.getMessage().contains("secret-value"));
    }
}
