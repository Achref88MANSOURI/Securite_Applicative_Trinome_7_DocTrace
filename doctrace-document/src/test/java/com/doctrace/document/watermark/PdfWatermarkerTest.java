package com.doctrace.document.watermark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.distribution.FailureReason;
import com.doctrace.document.TestPdfs;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.document.admission.RejectionReason;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;

/** SR-11 verification criteria: one and several pages, two recipients, marks on every page. */
class PdfWatermarkerTest {

    private final PdfWatermarker watermarker = new PdfWatermarker();

    @Test
    void marksEveryPageOfOneAndThreePageDocumentsForTwoRecipients() {
        for (int pages : new int[] {1, 3}) {
            byte[] original = TestPdfs.plain(pages);
            for (String recipient : List.of("reader-a", "reader-b")) {
                MarkingRequest request = Requests.forRecipient(recipient);

                byte[] copy = watermarker.mark(original, request);

                MarkVerifier.verify(copy, request, pages);
                List<PageMarks> found = MarkReader.read(copy);
                assertEquals(pages, found.size());
                for (PageMarks page : found) {
                    assertEquals(List.of(MarkText.visible(request)), page.visibleLines(), "page " + page.pageNumber());
                    assertEquals(3, page.count(MarkText.expectedMark(request)), "page " + page.pageNumber());
                    assertEquals(3, page.discreetMarks().size(), "no other marks on page " + page.pageNumber());
                }
            }
        }
    }

    @Test
    void visibleLineNamesRecipientDateAndShortId() {
        MarkingRequest request = Requests.forRecipient("reader-a");
        String line = MarkReader.read(watermarker.mark(TestPdfs.plain(1), request)).getFirst().visibleLines().getFirst();

        assertTrue(line.startsWith("CONFIDENTIEL - reader-a - 2026-11-28 10:15 UTC - "));
        assertTrue(line.endsWith(request.distributionId().toString().substring(0, 8)));
    }

    @Test
    void twoCopiesOfTheSameOriginalCarryDifferentMarks() {
        byte[] original = TestPdfs.plain(2);
        MarkingRequest a = Requests.forRecipient("reader-a");
        MarkingRequest b = Requests.forRecipient("reader-b");

        byte[] copyA = watermarker.mark(original, a);
        byte[] copyB = watermarker.mark(original, b);

        assertFalse(Arrays.equals(copyA, copyB));
        assertNotEquals(MarkReader.read(copyA).getFirst().discreetMarks(), MarkReader.read(copyB).getFirst().discreetMarks());
        assertThrows(MarkingException.class, () -> MarkVerifier.verify(copyA, b, 2));
    }

    @Test
    void moreRequestedPositionsGiveMoreMarksPerPage() {
        MarkingRequest request = Requests.forRecipient("reader-a", List.of(
                new MarkPosition(0, 0), new MarkPosition(1, 1), new MarkPosition(0.5, 0.5),
                new MarkPosition(0.2, 0.9), new MarkPosition(0.9, 0.1)));

        byte[] copy = watermarker.mark(TestPdfs.plain(2), request);

        MarkVerifier.verify(copy, request, 2);
        assertEquals(5, MarkReader.read(copy).get(1).count(MarkText.expectedMark(request)));
    }

    @Test
    void keepsTheOriginalContent() throws Exception {
        byte[] copy = watermarker.mark(TestPdfs.plain(2), Requests.forRecipient("reader-a"));

        try (PDDocument doc = Loader.loadPDF(copy)) {
            String text = new PDFTextStripper().getText(doc);
            assertTrue(text.contains("Internal report, page 1"));
            assertTrue(text.contains("Internal report, page 2"));
        }
    }

    @Test
    void rewritesTheFileSoAppendedBytesAreDropped() {
        byte[] pdf = TestPdfs.plain(1);
        byte[] tail = "\n<script>alert('polyglot')</script>\n".getBytes(StandardCharsets.US_ASCII);
        byte[] withTail = Arrays.copyOf(pdf, pdf.length + tail.length);
        System.arraycopy(tail, 0, withTail, pdf.length, tail.length);

        byte[] copy = watermarker.mark(withTail, Requests.forRecipient("reader-a"));

        assertFalse(new String(copy, StandardCharsets.ISO_8859_1).contains("polyglot"));
    }

    @Test
    void marksPagesWhoseVisibleAreaDoesNotStartAtZero() {
        byte[] original = TestPdfs.build(1, doc -> doc.getPage(0).setCropBox(new PDRectangle(100, 200, 400, 500)));
        MarkingRequest request = Requests.forRecipient("reader-a");

        MarkVerifier.verify(watermarker.mark(original, request), request, 1);
    }

    @Test
    void refusesAnOriginalThatIsNotAdmissible() {
        byte[] withPng = TestPdfs.build(1, doc -> TestPdfs.drawLosslessImage(doc, 200, 200));
        PdfRejectedException steg = assertThrows(PdfRejectedException.class,
                () -> watermarker.mark(withPng, Requests.forRecipient("reader-a")));
        assertEquals(RejectionReason.STEGANOGRAPHY_NOT_IMPLEMENTED, steg.reason());

        byte[] withJs = TestPdfs.build(1, doc -> doc.getDocumentCatalog().getCOSObject()
                .setItem(COSName.OPEN_ACTION, TestPdfs.javaScriptAction("app.alert(1)")));
        PdfRejectedException js = assertThrows(PdfRejectedException.class,
                () -> watermarker.mark(withJs, Requests.forRecipient("reader-a")));
        assertEquals(RejectionReason.ACTIVE_CONTENT, js.reason());
    }

    @Test
    void refusesAPageTooSmallForAReadableVisibleMark() {
        byte[] tiny = TestPdfs.build(1, doc -> {
            PDPage page = doc.getPage(0);
            page.setMediaBox(new PDRectangle(60, 60));
            page.setCropBox(new PDRectangle(60, 60));
        });

        MarkingException e = assertThrows(MarkingException.class,
                () -> watermarker.mark(tiny, Requests.forRecipient("reader-a")));
        assertEquals(FailureReason.MARKING_FAILED, e.reason());
    }

    @Test
    void shrinksALongVisibleLineOnANarrowPageOrRefuses() {
        // "w" is one of the widest Helvetica letters: 200 of them cannot fit on 300 pt at 4 pt.
        String longRecipient = "w".repeat(200);
        byte[] narrow = TestPdfs.build(1, doc -> {
            doc.getPage(0).setMediaBox(new PDRectangle(300, 400));
            doc.getPage(0).setCropBox(new PDRectangle(300, 400));
        });

        // At 4 pt Helvetica the line no longer fits on 300 pt: no weaker copy is produced.
        MarkingException e = assertThrows(MarkingException.class,
                () -> watermarker.mark(narrow, Requests.forRecipient(longRecipient)));
        assertEquals(FailureReason.MARKING_FAILED, e.reason());

        MarkingRequest medium = Requests.forRecipient("r".repeat(40));
        MarkVerifier.verify(watermarker.mark(narrow, medium), medium, 1);
    }
}
