package com.doctrace.document.watermark;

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
     * @throws PdfRejectedException if the file cannot be loaded, is encrypted, or text extraction fails
     */
    public static List<PageMarks> read(byte[] pdf) {
        if (pdf == null || pdf.length == 0) {
            throw new PdfRejectedException(RejectionReason.EMPTY);
        }
        PDDocument document = PdfLoader.load(pdf);
        try {
            PDFTextStripper stripper = new PDFTextStripper();
            int pages = document.getNumberOfPages();
            List<PageMarks> result = new ArrayList<>(pages);
            for (int page = 1; page <= pages; page++) {
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                result.add(new PageMarks(page, MarkText.findDiscreet(text), MarkText.findVisible(text)));
            }
            return result;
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
