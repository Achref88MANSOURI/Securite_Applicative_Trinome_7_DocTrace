package com.doctrace.document.watermark;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.document.admission.PdfAdmission;
import com.doctrace.document.admission.PdfLoader;
import com.doctrace.document.admission.PdfRejectedException;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Writes the marks of one distribution into a PDF (SR-11):
 * <ul>
 *   <li>a visible line at the bottom of every page, naming the recipient, the date and
 *       a short distribution id;</li>
 *   <li>a discreet mark (2 pt, very light grey) at every requested position on every page.</li>
 * </ul>
 * The input is admitted again first, so a file whose policy status changed is refused.
 * The whole file is rewritten, which drops anything appended after the end of the PDF.
 * The result is either a complete copy or an exception; it must still be checked by
 * {@link MarkVerifier} before use.
 */
public final class PdfWatermarker {

    /** Marks add a few kilobytes per page; this bounds the size of the copy. */
    public static final long MAX_MARKED_BYTES = DocTraceLimits.MAX_DOCUMENT_BYTES + 2_000_000L;

    static final float VISIBLE_FONT_SIZE = 8f;
    static final float MIN_VISIBLE_FONT_SIZE = 4f;
    static final float DISCREET_FONT_SIZE = 2f;
    private static final float VISIBLE_GREY = 0.35f;
    private static final float DISCREET_GREY = 0.92f;
    private static final float BOTTOM_MARGIN = 10f;
    private static final float SIDE_MARGIN = 6f;

    private final PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);

    /**
     * @throws PdfRejectedException if the original is not admissible
     * @throws MarkingException     with MARKING_FAILED if a mark cannot be placed or the file cannot be written
     */
    public byte[] mark(byte[] original, MarkingRequest request) {
        if (request == null) {
            throw new InvalidInputException("request is required");
        }
        PdfAdmission.admit(original);

        String visible = MarkText.visible(request);
        String discreet = MarkText.discreet(request);
        PDDocument document = PdfLoader.load(original);
        try {
            for (PDPage page : document.getPages()) {
                markPage(document, page, visible, discreet, request);
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream(original.length + 64 * 1024);
            document.save(out);
            if (out.size() > MAX_MARKED_BYTES) {
                throw new MarkingException(FailureReason.MARKING_FAILED);
            }
            return out.toByteArray();
        } catch (MarkingException e) {
            throw e;
        } catch (IOException | RuntimeException e) {
            throw new MarkingException(FailureReason.MARKING_FAILED, e);
        } finally {
            closeQuietly(document);
        }
    }

    private void markPage(PDDocument document, PDPage page, String visible, String discreet,
            MarkingRequest request) throws IOException {
        PDRectangle box = page.getCropBox();
        float visibleWidthAt1pt = font.getStringWidth(visible) / 1000f;
        float available = box.getWidth() - 2 * SIDE_MARGIN;
        float visibleSize = Math.min(VISIBLE_FONT_SIZE, available / visibleWidthAt1pt);
        if (visibleSize < MIN_VISIBLE_FONT_SIZE || box.getHeight() < 4 * BOTTOM_MARGIN) {
            // The visible mark would be unreadable: refuse rather than issue a weaker copy.
            throw new MarkingException(FailureReason.MARKING_FAILED);
        }
        float discreetWidth = font.getStringWidth(discreet) / 1000f * DISCREET_FONT_SIZE;
        if (discreetWidth > available) {
            throw new MarkingException(FailureReason.MARKING_FAILED);
        }

        // resetContext=true wraps the existing content in q/Q, so its graphics state cannot hide the marks.
        try (PDPageContentStream cs = new PDPageContentStream(document, page,
                PDPageContentStream.AppendMode.APPEND, true, true)) {
            cs.beginText();
            cs.setFont(font, visibleSize);
            cs.setNonStrokingColor(VISIBLE_GREY);
            float visibleX = box.getLowerLeftX() + (box.getWidth() - visibleWidthAt1pt * visibleSize) / 2;
            cs.newLineAtOffset(visibleX, box.getLowerLeftY() + BOTTOM_MARGIN);
            cs.showText(visible);
            cs.endText();

            for (MarkPosition p : request.positions()) {
                float x = box.getLowerLeftX() + SIDE_MARGIN
                        + (float) p.x() * (box.getWidth() - 2 * SIDE_MARGIN - discreetWidth);
                float y = box.getLowerLeftY() + 2 * BOTTOM_MARGIN
                        + (float) p.y() * (box.getHeight() - 3 * BOTTOM_MARGIN);
                cs.beginText();
                cs.setFont(font, DISCREET_FONT_SIZE);
                cs.setNonStrokingColor(DISCREET_GREY);
                cs.newLineAtOffset(x, y);
                cs.showText(discreet);
                cs.endText();
            }
        }
    }

    private static void closeQuietly(PDDocument document) {
        try {
            document.close();
        } catch (IOException ignored) {
            // discarded
        }
    }
}
