package com.doctrace.api.publish;

/** Outcome of an antivirus scan. Only CLEAN lets a file through (SR-05). */
public enum ScanResult {
    CLEAN,
    INFECTED,
    /** The scanner could not give an answer; treated as a refusal. */
    UNAVAILABLE
}
