package com.doctrace.document.admission;

/** Why a PDF was refused (SR-05, SR-06, spec 5.5). Codes only, no file content. */
public enum RejectionReason {
    /** No bytes at all. */
    EMPTY,
    /** Over the 50 MB limit. */
    TOO_LARGE,
    /** Does not start with a %PDF-1.x or %PDF-2.x header. */
    NOT_A_PDF,
    /** PDFBox could not parse the file. */
    MALFORMED,
    /** The file is encrypted or password-protected. */
    ENCRYPTED,
    /** The document has no page. */
    NO_PAGES,
    /** More than 200 pages. */
    TOO_MANY_PAGES,
    /** More objects than the inspection limit. */
    TOO_COMPLEX,
    /** JavaScript, an automatic or dangerous action, XFA or an active annotation. */
    ACTIVE_CONTENT,
    /** An attached or embedded file. */
    EMBEDDED_FILE,
    /** An image larger than 25 Mpx. */
    IMAGE_TOO_LARGE,
    /** A lossless image eligible for steganography, which is not implemented yet (SR-12). */
    STEGANOGRAPHY_NOT_IMPLEMENTED
}
