package com.doctrace.document.admission;

import com.doctrace.core.DocTraceLimits;
import java.nio.charset.StandardCharsets;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Decides whether a PDF may enter the catalogue or be marked (SR-05, SR-06). Checks run
 * cheapest first: size, header, parse, encryption, page count, then a full object scan.
 * The antivirus scan is a separate step, added with ClamAV.
 */
public final class PdfAdmission {

    private PdfAdmission() {
    }

    public static AdmittedPdf admit(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw new PdfRejectedException(RejectionReason.EMPTY);
        }
        if (pdf.length > DocTraceLimits.MAX_DOCUMENT_BYTES) {
            throw new PdfRejectedException(RejectionReason.TOO_LARGE);
        }
        if (!hasPdfHeader(pdf)) {
            throw new PdfRejectedException(RejectionReason.NOT_A_PDF);
        }
        PDDocument document = PdfLoader.load(pdf);
        try {
            int pages = document.getNumberOfPages();
            if (pages < 1) {
                throw new PdfRejectedException(RejectionReason.NO_PAGES);
            }
            if (pages > DocTraceLimits.MAX_PDF_PAGES) {
                throw new PdfRejectedException(RejectionReason.TOO_MANY_PAGES);
            }
            PdfInspector.inspect(document);
            return new AdmittedPdf(pages);
        } catch (PdfRejectedException e) {
            throw e;
        } catch (RuntimeException e) {
            // PDFBox may fail lazily while walking a damaged file.
            throw new PdfRejectedException(RejectionReason.MALFORMED, e);
        } finally {
            PdfLoader.closeQuietly(document);
        }
    }

    /**
     * True if the file starts at byte 0 with "%PDF-1.d" or "%PDF-2.d". The PDF format
     * tolerates leading junk, but DocTrace does not: it is a classic polyglot trick.
     */
    static boolean hasPdfHeader(byte[] pdf) {
        if (pdf.length < 8) {
            return false;
        }
        String head = new String(pdf, 0, 8, StandardCharsets.ISO_8859_1);
        return head.matches("%PDF-[12]\\.[0-9]");
    }
}
