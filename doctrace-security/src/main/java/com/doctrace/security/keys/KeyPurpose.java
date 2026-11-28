package com.doctrace.security.keys;

import java.nio.charset.StandardCharsets;

/**
 * One derived key per use (spec 5.8): each purpose has its own HKDF label, so a key
 * leaked for one use reveals neither the master key nor the keys for other uses.
 */
public enum KeyPurpose {

    /** HMAC-SHA-256 over distribution records (SR-14). */
    DISTRIBUTION_PROOF("DOCTRACE-HKDF-DISTRIBUTION-PROOF-v1"),

    /** Tag written inside the discreet watermark, so a forged mark can be detected (spec 5.9). */
    WATERMARK_TAG("DOCTRACE-HKDF-WATERMARK-TAG-v1"),

    /** Positions of the discreet watermark, different for every distribution (spec 5.8). */
    WATERMARK_POSITIONS("DOCTRACE-HKDF-WATERMARK-POSITIONS-v1");

    private final String label;

    KeyPurpose(String label) {
        this.label = label;
    }

    public byte[] label() {
        return label.getBytes(StandardCharsets.US_ASCII);
    }
}
