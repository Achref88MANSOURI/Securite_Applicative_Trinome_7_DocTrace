package com.doctrace.document.watermark;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.UserId;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.regex.Pattern;

/**
 * What to write into one copy (SR-11). The marking engine holds no keys (spec 5.5):
 * the authentication tag and the positions are computed by the caller and passed in.
 *
 * @param tagHex    32 lower-case hex characters (128 bits) authenticating the mark
 * @param positions at least 3 distinct positions for the discreet mark, used on every page
 */
public record MarkingRequest(
        DistributionId distributionId,
        UserId recipient,
        Instant issuedAt,
        String tagHex,
        List<MarkPosition> positions) {

    public static final int MIN_DISCREET_MARKS = 3;
    public static final int MAX_DISCREET_MARKS = 16;

    private static final Pattern TAG = Pattern.compile("[0-9a-f]{32}");

    public MarkingRequest {
        if (distributionId == null || recipient == null || issuedAt == null) {
            throw new InvalidInputException("distributionId, recipient and issuedAt are required");
        }
        if (tagHex == null || !TAG.matcher(tagHex).matches()) {
            throw new InvalidInputException("tagHex must be 32 lower-case hexadecimal characters");
        }
        if (positions == null || positions.size() < MIN_DISCREET_MARKS || positions.size() > MAX_DISCREET_MARKS) {
            throw new InvalidInputException("between " + MIN_DISCREET_MARKS + " and " + MAX_DISCREET_MARKS
                    + " positions are required");
        }
        positions = List.copyOf(positions);
        if (new HashSet<>(positions).size() != positions.size()) {
            throw new InvalidInputException("positions must be distinct");
        }
    }
}
