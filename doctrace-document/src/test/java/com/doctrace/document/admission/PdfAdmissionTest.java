package com.doctrace.document.admission;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.doctrace.core.DocTraceLimits;
import com.doctrace.document.TestPdfs;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.function.Executable;

/** SR-05 / SR-06 verification criteria for the PDF part (the antivirus comes with ClamAV). */
class PdfAdmissionTest {

    private static void assertRejected(RejectionReason expected, Executable call) {
        PdfRejectedException e = assertThrows(PdfRejectedException.class, call);
        assertEquals(expected, e.reason());
    }

    private static void assertRejected(RejectionReason expected, byte[] pdf) {
        assertRejected(expected, () -> PdfAdmission.admit(pdf));
    }

    // ---- accepted files

    @Test
    void acceptsCleanPdfsUpToTwoHundredPages() {
        assertEquals(1, PdfAdmission.admit(TestPdfs.plain(1)).pageCount());
        assertEquals(DocTraceLimits.MAX_PDF_PAGES, PdfAdmission.admit(TestPdfs.plain(DocTraceLimits.MAX_PDF_PAGES)).pageCount());
    }

    @Test
    void acceptsAPlainWebLink() {
        COSDictionary uri = TestPdfs.action("URI");
        uri.setItem(COSName.URI, new COSString("https://example.org"));

        assertEquals(1, PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.addLink(doc, uri))).pageCount());
    }

    @Test
    void acceptsJpegImagesAndSmallLosslessImages() {
        PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.drawJpegImage(doc, 400, 300)));
        PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.drawLosslessImage(doc, 127, 400)));
        PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.drawLosslessImage(doc, 64, 64)));
    }

    @Test
    void aLosslessSoftMaskOfAJpegIsNotTreatedAsAnEligibleImage() {
        PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.drawJpegWithAlpha(doc, 200, 200)));
    }

    // ---- size and format

    @Test
    void refusesEmptyAndOversizedInput() {
        assertRejected(RejectionReason.EMPTY, new byte[0]);
        assertRejected(RejectionReason.EMPTY, (byte[]) null);

        byte[] tooLarge = new byte[(int) DocTraceLimits.MAX_DOCUMENT_BYTES + 1];
        byte[] header = "%PDF-1.7".getBytes(StandardCharsets.US_ASCII);
        System.arraycopy(header, 0, tooLarge, 0, header.length);
        assertRejected(RejectionReason.TOO_LARGE, tooLarge);
    }

    @Test
    void refusesFilesThatAreNotPdfs() {
        byte[] png = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0};
        assertRejected(RejectionReason.NOT_A_PDF, png);
        assertRejected(RejectionReason.NOT_A_PDF, "<html><script>alert(1)</script></html>".getBytes());
        assertRejected(RejectionReason.NOT_A_PDF, "%PDF".getBytes());
    }

    @Test
    void refusesAPdfHiddenBehindLeadingBytes() {
        byte[] pdf = TestPdfs.plain(1);
        byte[] polyglot = new byte[pdf.length + 4];
        System.arraycopy("GIF8".getBytes(StandardCharsets.US_ASCII), 0, polyglot, 0, 4);
        System.arraycopy(pdf, 0, polyglot, 4, pdf.length);

        assertRejected(RejectionReason.NOT_A_PDF, polyglot);
    }

    @Test
    void refusesACorruptedPdf() {
        assertRejected(RejectionReason.MALFORMED, "%PDF-1.7\nthis is not a pdf body at all".getBytes());

        byte[] truncated = Arrays.copyOf(TestPdfs.plain(1), 40);
        assertRejected(RejectionReason.MALFORMED, truncated);
    }

    @Test
    void refusesTooManyPages() {
        assertRejected(RejectionReason.TOO_MANY_PAGES, TestPdfs.plain(DocTraceLimits.MAX_PDF_PAGES + 1));
    }

    @Test
    void refusesAPdfWithoutPages() {
        assertRejected(RejectionReason.NO_PAGES, TestPdfs.build(1, doc -> doc.removePage(0)));
    }

    // ---- encryption

    @Test
    void refusesPasswordProtectedPdfs() {
        assertRejected(RejectionReason.ENCRYPTED, TestPdfs.build(1, doc -> TestPdfs.encrypt(doc, "owner", "user")));
    }

    @Test
    void refusesEncryptedPdfsThatOpenWithoutAPassword() {
        assertRejected(RejectionReason.ENCRYPTED, TestPdfs.build(1, doc -> TestPdfs.encrypt(doc, "owner", "")));
    }

    // ---- active content

    @Test
    void refusesJavaScriptOnOpen() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc ->
                doc.getDocumentCatalog().getCOSObject().setItem(COSName.OPEN_ACTION, TestPdfs.javaScriptAction("app.alert(1)"))));
    }

    @Test
    void refusesEvenAHarmlessOpenAction() {
        // Spec 5.5 refuses OpenAction outright, whatever it does.
        COSDictionary goTo = TestPdfs.action("GoTo");
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc ->
                doc.getDocumentCatalog().getCOSObject().setItem(COSName.OPEN_ACTION, goTo)));
    }

    @Test
    void refusesDocumentLevelJavaScript() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> {
            COSDictionary tree = new COSDictionary();
            COSArray names = new COSArray();
            names.add(new COSString("init"));
            names.add(TestPdfs.javaScriptAction("app.alert(1)"));
            tree.setItem(COSName.NAMES, names);
            COSDictionary nameDict = new COSDictionary();
            nameDict.setItem(COSName.JAVA_SCRIPT, tree);
            doc.getDocumentCatalog().getCOSObject().setItem(COSName.NAMES, nameDict);
        }));
    }

    @Test
    void refusesPageAdditionalActions() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> {
            COSDictionary aa = new COSDictionary();
            aa.setItem(COSName.O, TestPdfs.javaScriptAction("app.alert(1)"));
            doc.getPage(0).getCOSObject().setItem(COSName.AA, aa);
        }));
    }

    @Test
    void refusesLaunchSubmitAndImportActions() {
        for (String type : new String[] {"Launch", "SubmitForm", "ImportData"}) {
            COSDictionary action = TestPdfs.action(type);
            assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> TestPdfs.addLink(doc, action)));
        }
    }

    @Test
    void refusesJavaScriptHiddenInAChainedAction() {
        COSDictionary uri = TestPdfs.action("URI");
        uri.setItem(COSName.URI, new COSString("https://example.org"));
        COSArray next = new COSArray();
        next.add(TestPdfs.javaScriptAction("app.alert(1)"));
        uri.setItem(COSName.NEXT, next);

        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> TestPdfs.addLink(doc, uri)));
    }

    @Test
    void refusesXfaForms() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> {
            COSDictionary acroForm = new COSDictionary();
            acroForm.setItem(COSName.FIELDS, new COSArray());
            acroForm.setItem(COSName.getPDFName("XFA"), new COSString("<xdp/>"));
            doc.getDocumentCatalog().getCOSObject().setItem(COSName.ACRO_FORM, acroForm);
        }));
    }

    @Test
    void refusesRichMediaAnnotations() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> {
            COSDictionary annot = new COSDictionary();
            annot.setItem(COSName.TYPE, COSName.ANNOT);
            annot.setItem(COSName.SUBTYPE, COSName.getPDFName("RichMedia"));
            TestPdfs.addAnnotation(doc, annot);
        }));
    }

    // ---- embedded files

    @Test
    void refusesEmbeddedFiles() {
        assertRejected(RejectionReason.EMBEDDED_FILE, TestPdfs.build(1, doc -> {
            try {
                COSStream file = doc.getDocument().createCOSStream();
                file.setItem(COSName.TYPE, COSName.EMBEDDED_FILE);
                try (var out = file.createOutputStream()) {
                    out.write("MZ payload".getBytes());
                }
                COSDictionary ef = new COSDictionary();
                ef.setItem(COSName.F, file);
                COSDictionary spec = new COSDictionary();
                spec.setItem(COSName.TYPE, COSName.FILESPEC);
                spec.setItem(COSName.EF, ef);
                COSArray names = new COSArray();
                names.add(new COSString("invoice.exe"));
                names.add(spec);
                COSDictionary tree = new COSDictionary();
                tree.setItem(COSName.NAMES, names);
                COSDictionary nameDict = new COSDictionary();
                nameDict.setItem(COSName.EMBEDDED_FILES, tree);
                doc.getDocumentCatalog().getCOSObject().setItem(COSName.NAMES, nameDict);
            } catch (java.io.IOException e) {
                throw new java.io.UncheckedIOException(e);
            }
        }));
    }

    @Test
    void refusesFileAttachmentAnnotations() {
        assertRejected(RejectionReason.ACTIVE_CONTENT, TestPdfs.build(1, doc -> {
            COSDictionary annot = new COSDictionary();
            annot.setItem(COSName.TYPE, COSName.ANNOT);
            annot.setItem(COSName.SUBTYPE, COSName.getPDFName("FileAttachment"));
            TestPdfs.addAnnotation(doc, annot);
        }));
    }

    // ---- images

    @Test
    void refusesImagesOverTwentyFiveMegapixels() {
        // 6000 x 5000 = 30 Mpx, declared only: the check reads the dictionary, never the pixels.
        assertRejected(RejectionReason.IMAGE_TOO_LARGE,
                TestPdfs.build(1, doc -> TestPdfs.addDeclaredImage(doc, 6000, 5000, COSName.DCT_DECODE)));
        PdfAdmission.admit(TestPdfs.build(1, doc -> TestPdfs.addDeclaredImage(doc, 5000, 5000, COSName.DCT_DECODE)));
    }

    @Test
    void refusesImagesWithoutValidDimensions() {
        assertRejected(RejectionReason.MALFORMED,
                TestPdfs.build(1, doc -> TestPdfs.addDeclaredImage(doc, 0, 100, COSName.DCT_DECODE)));
    }

    @Test
    void refusesLosslessImagesEligibleForSteganography() {
        assertRejected(RejectionReason.STEGANOGRAPHY_NOT_IMPLEMENTED,
                TestPdfs.build(1, doc -> TestPdfs.drawLosslessImage(doc, 128, 128)));
        assertRejected(RejectionReason.STEGANOGRAPHY_NOT_IMPLEMENTED,
                TestPdfs.build(1, doc -> TestPdfs.addDeclaredImage(doc, 300, 200, COSName.FLATE_DECODE)));
    }

    // ---- inspection limits

    @Test
    void refusesFilesWithMoreObjectsThanTheLimit() throws Exception {
        // Building a file over the real 500 000 limit takes PDFBox more than a minute,
        // so the same mechanism is checked with a limit of 1 000.
        int limit = 1_000;
        byte[] pdf = TestPdfs.build(1, doc -> {
            COSArray padding = new COSArray();
            for (int i = 0; i < limit; i++) {
                padding.add(new COSDictionary());
            }
            doc.getDocumentCatalog().getCOSObject().setItem(COSName.getPDFName("Padding"), padding);
        });

        try (var doc = PdfLoader.load(pdf)) {
            assertRejected(RejectionReason.TOO_COMPLEX, () -> PdfInspector.inspect(doc, limit));
        }
        try (var doc = PdfLoader.load(TestPdfs.plain(1))) {
            PdfInspector.inspect(doc, limit);
        }
        assertEquals(500_000, PdfInspector.MAX_OBJECTS);
    }

    @Test
    void rejectionMessagesCarryOnlyTheReasonCode() {
        PdfRejectedException e = assertThrows(PdfRejectedException.class,
                () -> PdfAdmission.admit("<html>secret content</html>".getBytes()));

        assertEquals("PDF rejected: NOT_A_PDF", e.getMessage());
        assertFalse(e.getMessage().contains("secret"));
    }

    @Test
    void headerCheckRequiresAVersionNumber() {
        assertTrue(PdfAdmission.hasPdfHeader("%PDF-1.7\n".getBytes()));
        assertTrue(PdfAdmission.hasPdfHeader("%PDF-2.0\n".getBytes()));
        assertFalse(PdfAdmission.hasPdfHeader("%PDF-3.0\n".getBytes()));
        assertFalse(PdfAdmission.hasPdfHeader("%PDF-1.x\n".getBytes()));
        assertFalse(PdfAdmission.hasPdfHeader(" %PDF-1.7".getBytes()));
    }
}
