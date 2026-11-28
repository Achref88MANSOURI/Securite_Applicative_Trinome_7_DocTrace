package com.doctrace.security.marking;

import com.doctrace.core.distribution.DistributionRecord;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.security.keys.KeyPurpose;
import com.doctrace.security.keys.KeyService;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Derives the watermark values of a distribution from the HMAC key, through their own
 * HKDF labels (spec 5.8, 5.9). Only these values leave the security module.
 * <ul>
 *   <li>Tag: HMAC over distributionId, documentId, versionId and recipient, cut to 128 bits.
 *       Without the key nobody can write a mark that points to a real distribution.</li>
 *   <li>Positions: HMAC over the distributionId, read as coordinates. Each copy has its
 *       marks in different places, which an attacker cannot predict.</li>
 * </ul>
 */
public final class MarkSecrets {

    public static final int POSITION_COUNT = 3;

    private static final byte[] TAG_LABEL = "DOCTRACE-MARKTAG-v1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] POSITION_LABEL = "DOCTRACE-MARKPOS-v1".getBytes(StandardCharsets.US_ASCII);
    private static final int TAG_BYTES = 16;
    private static final HexFormat HEX = HexFormat.of();

    private final KeyService keys;

    public MarkSecrets(KeyService keys) {
        if (keys == null) {
            throw new InvalidInputException("keys are required");
        }
        this.keys = keys;
    }

    /** Values for a new copy, with the current HMAC key. */
    public DerivedMarks derive(DistributionRecord record) {
        String keyId = keys.currentMacKeyId();
        return new DerivedMarks(tag(record, keyId), positions(record.distributionId().value(), keyId));
    }

    /**
     * True if {@code tagHex} is the tag this record should carry under key {@code keyId}.
     * Constant-time; an unknown key id fails with KeyUnavailableException.
     */
    public boolean tagMatches(DistributionRecord record, String keyId, String tagHex) {
        if (record == null || tagHex == null) {
            return false;
        }
        byte[] expected = tag(record, keyId).getBytes(StandardCharsets.US_ASCII);
        return MessageDigest.isEqual(expected, tagHex.getBytes(StandardCharsets.US_ASCII));
    }

    private String tag(DistributionRecord record, String keyId) {
        if (record == null) {
            throw new InvalidInputException("record is required");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream(128);
        try (DataOutputStream out = new DataOutputStream(bytes)) {
            out.write(TAG_LABEL);
            writeUuid(out, record.distributionId().value());
            writeUuid(out, record.documentId().value());
            writeUuid(out, record.versionId().value());
            byte[] recipient = record.recipient().value().getBytes(StandardCharsets.UTF_8);
            out.writeInt(recipient.length);
            out.write(recipient);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        byte[] mac = keys.mac(KeyPurpose.WATERMARK_TAG, keyId, bytes.toByteArray());
        return HEX.formatHex(Arrays.copyOf(mac, TAG_BYTES));
    }

    private List<DerivedMarks.Point> positions(UUID distributionId, String keyId) {
        Set<DerivedMarks.Point> points = new LinkedHashSet<>();
        // Each HMAC block gives 8 coordinates (4 points); more blocks only if points collide.
        for (int block = 0; points.size() < POSITION_COUNT; block++) {
            byte[] input = ByteBuffer.allocate(POSITION_LABEL.length + 16 + 4)
                    .put(POSITION_LABEL)
                    .putLong(distributionId.getMostSignificantBits())
                    .putLong(distributionId.getLeastSignificantBits())
                    .putInt(block)
                    .array();
            ByteBuffer mac = ByteBuffer.wrap(keys.mac(KeyPurpose.WATERMARK_POSITIONS, keyId, input));
            while (mac.remaining() >= 4 && points.size() < POSITION_COUNT) {
                double x = Short.toUnsignedInt(mac.getShort()) / 65535.0;
                double y = Short.toUnsignedInt(mac.getShort()) / 65535.0;
                points.add(new DerivedMarks.Point(x, y));
            }
        }
        return new ArrayList<>(points);
    }

    private static void writeUuid(DataOutputStream out, UUID uuid) throws IOException {
        out.writeLong(uuid.getMostSignificantBits());
        out.writeLong(uuid.getLeastSignificantBits());
    }
}
