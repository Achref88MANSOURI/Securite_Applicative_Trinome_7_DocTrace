package com.doctrace.core;

import java.time.Duration;

/**
 * Limits taken from the security specification (sections 2.6, 5.5 and 5.6).
 * They are the single source for every module; change them here only.
 */
public final class DocTraceLimits {

    /** SR-05: maximum size of a published version, 50 MB (50 000 000 bytes). */
    public static final long MAX_DOCUMENT_BYTES = 50_000_000L;

    /** Spec 5.5: maximum number of pages in a PDF. */
    public static final int MAX_PDF_PAGES = 200;

    /** Spec 5.5: maximum pixels of a decoded image (25 Mpx). */
    public static final long MAX_IMAGE_PIXELS = 25_000_000L;

    /** SR-12: minimum width and height of a PNG eligible for steganography. */
    public static final int STEGANOGRAPHY_MIN_DIMENSION = 128;

    /** Spec 5.6: maximum number of marking jobs running at the same time. */
    public static final int MAX_ACTIVE_JOBS = 4;

    /** Spec 5.6: maximum number of marking jobs waiting in the queue. */
    public static final int JOB_QUEUE_CAPACITY = 20;

    /** Spec 5.5: maximum duration of one marking job. */
    public static final Duration JOB_TIMEOUT = Duration.ofSeconds(30);

    private DocTraceLimits() {
    }
}
