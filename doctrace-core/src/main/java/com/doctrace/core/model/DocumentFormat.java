package com.doctrace.core.model;

/**
 * Formats admitted to the catalogue. Only formats with a defined marking process are
 * listed, so "storable" and "distributable" stay the same set (SR-05).
 */
public enum DocumentFormat {
    PDF("application/pdf");

    private final String mediaType;

    DocumentFormat(String mediaType) {
        this.mediaType = mediaType;
    }

    public String mediaType() {
        return mediaType;
    }
}
