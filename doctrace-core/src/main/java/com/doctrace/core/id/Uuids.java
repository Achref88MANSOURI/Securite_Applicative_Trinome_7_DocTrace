package com.doctrace.core.id;

import com.doctrace.core.error.InvalidInputException;
import java.util.UUID;
import java.util.regex.Pattern;

/**
 * Strict UUID parsing. {@link UUID#fromString} accepts non-canonical forms such as
 * "1-2-3-4-5"; DocTrace only accepts the canonical 8-4-4-4-12 hexadecimal form (SR-16).
 */
final class Uuids {

    private static final Pattern CANONICAL =
            Pattern.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

    private Uuids() {
    }

    static UUID parse(String text, String field) {
        if (text == null || !CANONICAL.matcher(text).matches()) {
            throw new InvalidInputException(field + " must be a canonical UUID");
        }
        return UUID.fromString(text);
    }

    static UUID require(UUID value, String field) {
        if (value == null) {
            throw new InvalidInputException(field + " is required");
        }
        return value;
    }
}
