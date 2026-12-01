package com.doctrace.api.verify;

/** Whether the marks of the file could be read. */
public enum MarkReading {
    /** Not needed: an exact match was found first. */
    SKIPPED,
    /** The file was read page by page. */
    READ,
    /** The file is not a PDF; only its fingerprint was used. */
    NOT_A_PDF,
    /** A PDF that could not be read: damaged, encrypted, or over 200 pages. */
    NOT_ANALYSABLE
}
