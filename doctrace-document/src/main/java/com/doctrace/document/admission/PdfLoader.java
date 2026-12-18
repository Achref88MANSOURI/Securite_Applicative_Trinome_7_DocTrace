package com.doctrace.document.admission;

import java.io.IOException;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.io.MemoryUsageSetting;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException;

/**
 * Loads PDFs with a capped in-memory stream cache and no temporary files on disk
 * (SR-06: temporary data stays out of users' reach). Encrypted files are refused.
 */
public final class PdfLoader {

    /** Cap on PDFBox's stream cache, which grows when a document is modified and saved. */
    private static final long STREAM_CACHE_BYTES = 128L * 1024 * 1024;

    private PdfLoader() {
    }

    /** The caller must close the returned document. */
    public static PDDocument load(byte[] pdf) {
        PDDocument document;
        try {
            document = Loader.loadPDF(pdf, "", null, null,
                    MemoryUsageSetting.setupMainMemoryOnly(STREAM_CACHE_BYTES).streamCache);
        } catch (InvalidPasswordException e) {
            throw new PdfRejectedException(RejectionReason.ENCRYPTED, e);
        } catch (IOException | RuntimeException e) {
            throw new PdfRejectedException(RejectionReason.MALFORMED, e);
        }
        if (document.isEncrypted()) {
            closeQuietly(document);
            throw new PdfRejectedException(RejectionReason.ENCRYPTED);
        }
        return document;
    }

    static void closeQuietly(PDDocument document) {
        try {
            document.close();
        } catch (IOException ignored) {
            // nothing useful to do; the document is discarded
        }
    }
}
