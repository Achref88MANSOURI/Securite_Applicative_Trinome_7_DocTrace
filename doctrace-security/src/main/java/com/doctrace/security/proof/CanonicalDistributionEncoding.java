package com.doctrace.security.proof;

import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.error.InvalidInputException;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.UUID;

/**
 * Canonical serialization of a {@link DistributionRecord} for its HMAC (SR-14), format
 * {@code DOCTRACE-DIST-v1}. Every field is written in a fixed order:
 *
 * <pre>
 * label            length-prefixed ASCII "DOCTRACE-DIST-v1"
 * distributionId   16 bytes
 * documentId       16 bytes
 * versionId        16 bytes
 * recipient        length-prefixed UTF-8
 * issuedAt         8-byte epoch seconds + 4-byte nanoseconds
 * state            length-prefixed ASCII enum name
 * stateChangedAt   8-byte epoch seconds + 4-byte nanoseconds
 * finalSha256      1 byte (0 absent / 1 present) + 32 bytes if present
 * failureReason    1 byte (0 absent / 1 present) + length-prefixed ASCII name if present
 * </pre>
 *
 * Lengths are prefixed and absent values marked explicitly, so two different records
 * can never produce the same bytes. Changing this layout requires a new label.
 */
public final class CanonicalDistributionEncoding {

    public static final String LABEL = "DOCTRACE-DIST-v1";

    private CanonicalDistributionEncoding() {
    }

    public static byte[] encode(DistributionRecord record) {
        if (record == null) {
            throw new InvalidInputException("record is required");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(256);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            writeText(out, LABEL);
            writeUuid(out, record.distributionId().value());
            writeUuid(out, record.documentId().value());
            writeUuid(out, record.versionId().value());
            writeText(out, record.recipient().value());
            writeInstant(out, record.issuedAt());
            writeText(out, record.state().name());
            writeInstant(out, record.stateChangedAt());
            if (record.finalSha256() == null) {
                out.writeByte(0);
            } else {
                out.writeByte(1);
                out.write(record.finalSha256().bytes());
            }
            if (record.failureReason() == null) {
                out.writeByte(0);
            } else {
                out.writeByte(1);
                writeText(out, record.failureReason().name());
            }
        } catch (IOException e) {
            // Cannot happen with an in-memory stream.
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }

    private static void writeText(DataOutputStream out, String text) throws IOException {
        byte[] utf8 = text.getBytes(StandardCharsets.UTF_8);
        out.writeInt(utf8.length);
        out.write(utf8);
    }

    private static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }

    private static void writeInstant(DataOutputStream out, Instant instant) throws IOException {
        out.writeLong(instant.getEpochSecond());
        out.writeInt(instant.getNano());
    }
}
