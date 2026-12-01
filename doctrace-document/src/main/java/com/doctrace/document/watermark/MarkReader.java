package com.doctrace.document.watermark;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.document.admission.PdfLoader;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.document.admission.RejectionReason;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;

/**
 * Reads the marks of a PDF from its extracted text, page by page. Extraction works on
 * the text a reader would see, not on our own drawing commands, so it still finds marks
 * after a tool has rewritten the file without changing the text.
 */
public final class MarkReader {

    private MarkReader() {
    }

    /**
     * Reading never runs anything in the file: it only extracts text. Active content is
     * therefore tolerated here, so a suspect file that was altered can still be examined.
     *
     * @throws PdfRejectedException if the file cannot be loaded, is encrypted, has more than
     *                              200 pages, or text extraction fails
     */
    public static List<PageMarks> read(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw new PdfRejectedException(RejectionReason.EMPTY);
        }
        PDDocument document = PdfLoader.load(pdf);
        try {
            int pages = document.getNumberOfPages();
            if (pages > DocTraceLimits.MAX_PDF_PAGES) {
                // A suspect file may come from anywhere: bound the work before extracting text.
                throw new PdfRejectedException(RejectionReason.TOO_MANY_PAGES);
            }
            PDFTextStripper stripper = new PDFTextStripper();
            // By default PDFBox drops a glyph when the same character was already drawn at almost
            // the same spot (a trick for fake bold). Marks sit at secret, unpredictable positions,
            // so one can land on another mark, or on the page's own text, and lose a character to
            // that filter. Every glyph must be kept for the marks to be read back exactly.
            stripper.setSuppressDuplicateOverlappingText(false);
            // Keep characters in drawing order: each mark is drawn in one piece, so it stays
            // contiguous in the extracted text even when it overlaps other text on the same line.
            stripper.setSortByPosition(false);
            List<PageMarks> result = new ArrayList<>(pages);
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                result.add(new PageMarks(page, MarkText.findDiscreet(text), MarkText.findVisible(text)));
            }
            return result;
        } catch (PdfRejectedException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new PdfRejectedException(RejectionReason.MALFORMED, e);
        } finally {
            try {
                document.close();
            } catch (IOException ignored) {
                // discarded
            }
        }
    }
}
