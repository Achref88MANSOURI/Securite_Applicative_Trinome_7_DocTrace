package com.doctrace.security.marking;

import java.util.List;

/**
 * Marking values for one distribution, as plain data: the security module does not
 * depend on the document module, and the document module never sees a key.
 *
 * @param tagHex    32 lower-case hex characters (128-bit HMAC tag)
 * @param positions distinct points, each coordinate between 0 and 1
 */
public record DerivedMarks(String tagHex, List<Point> positions) {

    public DerivedMarks {
        positions = List.copyOf(positions);
    }

    /** A position as fractions of the page: (0, 0) bottom-left, (1, 1) top-right. */
    public record Point(double x, double y) {
    }
}
