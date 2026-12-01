package com.doctrace.core.distribution;

/**
 * Why a distribution ended in {@link DistributionState#FAILED}. Codes only: they go into
 * records and audit events, so they carry no free text (SR-09).
 */
public enum FailureReason {
    /** Decryption failed or the GCM tag did not verify (SR-07). */
    ORIGINAL_DECRYPTION_FAILED,
    /** The original's SHA-256 differs from the published value (SR-10). */
    ORIGINAL_INTEGRITY_MISMATCH,
    /** The original no longer passes admission (active content, malformed, encrypted...) (SR-05). */
    ORIGINAL_NOT_ADMISSIBLE,
    /** The file holds a PNG eligible for steganography, which is not implemented yet (SR-12). */
    STEGANOGRAPHY_NOT_IMPLEMENTED,
    /** The file is outside the processing limits (pages, pixels, duration) (SR-06). */
    PROCESSING_LIMIT_EXCEEDED,
    /** The watermark could not be applied (SR-11). */
    MARKING_FAILED,
    /** The required marks were not found when the final file was read back (SR-11). */
    MARK_VERIFICATION_FAILED,
    /** The final SHA-256 could not be computed (SR-13). */
    FINGERPRINT_FAILED,
    /** The authenticated record could not be saved (SR-13). */
    RECORD_PERSISTENCE_FAILED,
    /** Access was no longer granted at the check made just before sending (spec 5.7). */
    ACCESS_REVOKED_BEFORE_DELIVERY
}
