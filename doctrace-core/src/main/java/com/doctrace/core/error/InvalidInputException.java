package com.doctrace.core.error;

/** A value failed validation (SR-16). The message names the field, never echoes the raw value. */
public final class InvalidInputException extends DocTraceException {

    public InvalidInputException(String message) {
        super(message);
    }
}
