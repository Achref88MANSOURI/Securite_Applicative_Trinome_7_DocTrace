package com.doctrace.document.watermark;

import com.doctrace.core.id.DistributionId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The text of both marks, and how to find them again.
 * <ul>
 *   <li>Visible: {@code CONFIDENTIEL - <recipient> - <yyyy-MM-dd HH:mm> UTC - <first 8 characters of the id>}</li>
 *   <li>Discreet: {@code DOCTRACE-MARK-v1:<distributionId>:<tag>}</li>
 * </ul>
 * Only ASCII is used, so the standard Helvetica font can always draw it.
 */
public final class MarkText {

    static final String DISCREET_PREFIX = "DOCTRACE-MARK-v1:";

    private static final DateTimeFormatter VISIBLE_DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm").withZone(ZoneOffset.UTC);

    private static final Pattern DISCREET = Pattern.compile(Pattern.quote(DISCREET_PREFIX)
            + "([0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}):([0-9a-f]{32})");

    private static final Pattern VISIBLE = Pattern.compile(
            "CONFIDENTIEL - [A-Za-z0-9._:@-]{1,255} - \\d{4}-\\d{2}-\\d{2} \\d{2}:\\d{2} UTC - [0-9a-f]{8}");

    private MarkText() {
    }

    public static String visible(MarkingRequest request) {
        return "CONFIDENTIEL - " + request.recipient().value()
                + " - " + VISIBLE_DATE.format(request.issuedAt()) + " UTC"
                + " - " + shortId(request.distributionId());
    }

    public static String discreet(MarkingRequest request) {
        return DISCREET_PREFIX + request.distributionId() + ":" + request.tagHex();
    }

    public static FoundMark expectedMark(MarkingRequest request) {
        return new FoundMark(request.distributionId(), request.tagHex());
    }

    static String shortId(DistributionId id) {
        return id.toString().substring(0, 8);
    }

    static List<FoundMark> findDiscreet(String text) {
        List<FoundMark> found = new ArrayList<>();
        Matcher m = DISCREET.matcher(text);
        while (m.find()) {
            found.add(new FoundMark(DistributionId.parse(m.group(1)), m.group(2)));
        }
        return found;
    }

    static List<String> findVisible(String text) {
        List<String> found = new ArrayList<>();
        Matcher m = VISIBLE.matcher(text);
        while (m.find()) {
            found.add(m.group());
        }
        return found;
    }
}
