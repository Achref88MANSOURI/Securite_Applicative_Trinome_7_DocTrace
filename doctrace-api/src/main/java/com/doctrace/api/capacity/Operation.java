package com.doctrace.api.capacity;

/** Costly operations subject to quotas and to the job gate (SR-19). */
public enum Operation {
    PUBLISH,
    DOWNLOAD,
    VERIFY
}
