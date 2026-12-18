package com.doctrace.document.watermark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.document.TestPdfs;
import com.doctrace.document.admission.PdfRejectedException;
import com.doctrace.document.admission.RejectionReason;
import org.apache.pdfbox.cos.COSName;
import org.junit.jupiter.api.Test;

/** Reading suspect files: bounded work, nothing executed, active content tolerated. */
class MarkReaderTest {

    @Test
    void refusesFilesOverTwoHundredPages() {
        PdfRejectedException e = assertThrows(PdfRejectedException.class,
                () -> MarkReader.read(TestPdfs.plain(DocTraceLimits.MAX_PDF_PAGES + 1)));

        assertEquals(RejectionReason.TOO_MANY_PAGES, e.reason());
    }

    @Test
    void readsAMarkedCopyEvenIfJavaScriptWasAddedAfterwards() {
        MarkingRequest request = Requests.forRecipient("reader-a");
        byte[] copy = new PdfWatermarker().mark(TestPdfs.plain(1), request);
        // The leaker adds a script; the marks must still be readable for the investigation.
        byte[] tampered = withOpenActionScript(copy);

        assertEquals(3, MarkReader.read(tampered).getFirst().count(MarkText.expectedMark(request)));
    }

    @Test
    void refusesEncryptedAndEmptyFiles() {
        assertEquals(RejectionReason.ENCRYPTED, assertThrows(PdfRejectedException.class,
                () -> MarkReader.read(TestPdfs.build(1, doc -> TestPdfs.encrypt(doc, "owner", "user")))).reason());
        assertEquals(RejectionReason.EMPTY, assertThrows(PdfRejectedException.class,
                () -> MarkReader.read(new byte[0])).reason());
    }

    @Test
    void aCleanUnmarkedFileHasNoMarks() {
        assertTrue(MarkReader.read(TestPdfs.plain(2)).stream().allMatch(p -> p.discreetMarks().isEmpty()));
    }

    private static byte[] withOpenActionScript(byte[] pdf) {
        try (var doc = org.apache.pdfbox.Loader.loadPDF(pdf)) {
            doc.getDocumentCatalog().getCOSObject().setItem(COSName.OPEN_ACTION, TestPdfs.javaScriptAction("app.alert(1)"));
            return TestPdfs.save(doc);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }
}
