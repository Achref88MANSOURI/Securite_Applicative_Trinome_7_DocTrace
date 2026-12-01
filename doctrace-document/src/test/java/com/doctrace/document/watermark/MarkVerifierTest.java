package com.doctrace.document.watermark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.UserId;
import com.doctrace.document.TestPdfs;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** A copy whose marks are missing or wrong must never pass (SR-11: such a PDF cannot be issued). */
class MarkVerifierTest {

    private final PdfWatermarker watermarker = new PdfWatermarker();

    private static void assertVerificationFails(Executable call) {
        MarkingException e = assertThrows(MarkingException.class, call);
        assertEquals(FailureReason.MARK_VERIFICATION_FAILED, e.reason());
    }

    @Test
    void anUnmarkedOriginalFails() {
        assertVerificationFails(() -> MarkVerifier.verify(TestPdfs.plain(2), Requests.forRecipient("reader-a"), 2));
    }

    @Test
    void aCopyWithOnePageStrippedOfItsMarksFails() throws Exception {
        MarkingRequest request = Requests.forRecipient("reader-a");
        byte[] copy = watermarker.mark(TestPdfs.plain(3), request);

        byte[] stripped;
        try (PDDocument doc = Loader.loadPDF(copy)) {
            doc.getPage(1).setContents(new PDStream(doc));
            stripped = TestPdfs.save(doc);
        }

        assertVerificationFails(() -> MarkVerifier.verify(stripped, request, 3));
    }

    @Test
    void aCopyWithFewerDiscreetMarksThanRequestedFails() {
        MarkingRequest three = Requests.forRecipient("reader-a");
        byte[] copy = watermarker.mark(TestPdfs.plain(1), three);
        MarkingRequest fourSameIds = new MarkingRequest(three.distributionId(), three.recipient(), three.issuedAt(),
                three.tagHex(), List.of(new MarkPosition(0.1, 0.8), new MarkPosition(0.6, 0.5),
                        new MarkPosition(0.3, 0.2), new MarkPosition(0.9, 0.9)));

        assertVerificationFails(() -> MarkVerifier.verify(copy, fourSameIds, 1));
    }

    @Test
    void aCopyMarkedWithAnotherTagFails() {
        MarkingRequest request = Requests.forRecipient("reader-a");
        byte[] copy = watermarker.mark(TestPdfs.plain(1), request);
        MarkingRequest otherTag = new MarkingRequest(request.distributionId(), request.recipient(),
                request.issuedAt(), "ffffffffffffffffffffffffffffffff", request.positions());

        assertVerificationFails(() -> MarkVerifier.verify(copy, otherTag, 1));
    }

    @Test
    void aPageCountDifferentFromTheOriginalFails() {
        MarkingRequest request = Requests.forRecipient("reader-a");
        byte[] copy = watermarker.mark(TestPdfs.plain(2), request);

        assertVerificationFails(() -> MarkVerifier.verify(copy, request, 3));
    }

    @Test
    void somethingThatIsNotAPdfFails() {
        MarkingRequest request = Requests.forRecipient("reader-a");

        assertVerificationFails(() -> MarkVerifier.verify(new byte[0], request, 1));
        assertVerificationFails(() -> MarkVerifier.verify(null, request, 1));
        assertVerificationFails(() -> MarkVerifier.verify("not a pdf".getBytes(), request, 1));
        assertVerificationFails(() -> MarkVerifier.verify("%PDF-1.7 broken".getBytes(), request, 1));
    }

    @Test
    void refusesMissingArguments() {
        byte[] pdf = TestPdfs.plain(1);

        assertThrows(InvalidInputException.class, () -> MarkVerifier.verify(pdf, null, 1));
        assertThrows(InvalidInputException.class, () -> MarkVerifier.verify(pdf, Requests.forRecipient("reader-a"), 0));
    }

    /**
     * Regression: a real input from a randomised run. Two of the three marks land on the same
     * line and overlap, so the same character of both marks falls at almost the same spot.
     * PDFBox used to drop it as a "duplicate", the third mark no longer read back, and the
     * copy was refused with MARK_VERIFICATION_FAILED (an intermittent CI failure).
     */
    @Test
    void overlappingMarksAreAllReadBack() {
        MarkingRequest request = new MarkingRequest(
                DistributionId.parse("a377c864-3729-499c-a6ae-b878444754f2"), new UserId("reader-a"),
                Requests.ISSUED, "d940daf005cd401fb9668f436d124125",
                List.of(new MarkPosition(0.7652399481193255, 0.22865644312199587),
                        new MarkPosition(0.7610284580758373, 0.14262607766842145),
                        new MarkPosition(0.874891279468986, 0.22830548561837186)));
        byte[] copy = watermarker.mark(TestPdfs.plain(2), request);

        MarkVerifier.verify(copy, request, 2);
        for (PageMarks page : MarkReader.read(copy)) {
            assertEquals(3, page.count(MarkText.expectedMark(request)));
        }
    }
}
