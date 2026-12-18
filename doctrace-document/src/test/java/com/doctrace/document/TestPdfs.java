package com.doctrace.document;

import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.util.function.Consumer;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.encryption.AccessPermission;
import org.apache.pdfbox.pdmodel.encryption.StandardProtectionPolicy;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.image.JPEGFactory;
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;

/** Builds the PDFs used by the tests, entirely in memory. */
public final class TestPdfs {

    private TestPdfs() {
    }

    /** A clean PDF with {@code pages} A4 pages, each holding one line of text. */
    public static byte[] plain(int pages) {
        return build(pages, doc -> { });
    }

    /** A clean PDF, then {@code changes} applied to the document before saving. */
    public static byte[] build(int pages, Consumer<PDDocument> changes) {
        try (PDDocument doc = new PDDocument()) {
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                doc.addPage(page);
                try (PDPageContentStream cs = new PDPageContentStream(doc, page)) {
                    cs.beginText();
                    cs.setFont(font, 12);
                    cs.newLineAtOffset(72, 700);
                    cs.showText("Internal report, page " + i);
                    cs.endText();
                }
            }
            changes.accept(doc);
            return save(doc);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static byte[] save(PDDocument doc) {
        try {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static COSDictionary javaScriptAction(String code) {
        COSDictionary action = new COSDictionary();
        action.setItem(COSName.TYPE, COSName.getPDFName("Action"));
        action.setItem(COSName.S, COSName.JAVA_SCRIPT);
        action.setItem(COSName.JS, new COSString(code));
        return action;
    }

    public static COSDictionary action(String type) {
        COSDictionary action = new COSDictionary();
        action.setItem(COSName.S, COSName.getPDFName(type));
        return action;
    }

    /** Adds a link annotation whose action is {@code action} to the first page. */
    public static void addLink(PDDocument doc, COSDictionary action) {
        COSDictionary link = new COSDictionary();
        link.setItem(COSName.TYPE, COSName.ANNOT);
        link.setItem(COSName.SUBTYPE, COSName.LINK);
        link.setItem(COSName.RECT, new PDRectangle(10, 10, 50, 50).getCOSArray());
        link.setItem(COSName.A, action);
        addAnnotation(doc, link);
    }

    public static void addAnnotation(PDDocument doc, COSDictionary annotation) {
        COSDictionary page = doc.getPage(0).getCOSObject();
        COSArray annots = page.getCOSArray(COSName.ANNOTS);
        if (annots == null) {
            annots = new COSArray();
            page.setItem(COSName.ANNOTS, annots);
        }
        annots.add(annotation);
    }

    /** Draws a lossless (Flate) image of the given size on the first page. */
    public static void drawLosslessImage(PDDocument doc, int width, int height) {
        try {
            draw(doc, LosslessFactory.createFromImage(doc, image(width, height)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Draws a JPEG (DCT) image of the given size on the first page. */
    public static void drawJpegImage(PDDocument doc, int width, int height) {
        try {
            draw(doc, JPEGFactory.createFromImage(doc, image(width, height)));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A JPEG with an alpha channel: PDFBox stores the alpha as a lossless soft mask. */
    public static void drawJpegWithAlpha(PDDocument doc, int width, int height) {
        try {
            BufferedImage argb = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < height; y++) {
                for (int x = 0; x < width; x++) {
                    argb.setRGB(x, y, ((x * 255 / width) << 24) | 0x336699);
                }
            }
            draw(doc, JPEGFactory.createFromImage(doc, argb));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Adds an image object that declares {@code width x height} pixels but holds almost no data. */
    public static void addDeclaredImage(PDDocument doc, int width, int height, COSName filter) {
        try {
            COSStream stream = doc.getDocument().createCOSStream();
            stream.setItem(COSName.TYPE, COSName.XOBJECT);
            stream.setItem(COSName.SUBTYPE, COSName.IMAGE);
            stream.setInt(COSName.WIDTH, width);
            stream.setInt(COSName.HEIGHT, height);
            stream.setInt(COSName.BITS_PER_COMPONENT, 8);
            stream.setItem(COSName.COLORSPACE, COSName.DEVICEGRAY);
            stream.setItem(COSName.FILTER, filter);
            try (OutputStream out = stream.createRawOutputStream()) {
                out.write(new byte[] {0, 0, 0, 0});
            }
            COSDictionary resources = doc.getPage(0).getResources().getCOSObject();
            COSDictionary xobjects = new COSDictionary();
            xobjects.setItem(COSName.getPDFName("ImDeclared"), stream);
            resources.setItem(COSName.XOBJECT, xobjects);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static void encrypt(PDDocument doc, String ownerPassword, String userPassword) {
        try {
            StandardProtectionPolicy policy =
                    new StandardProtectionPolicy(ownerPassword, userPassword, new AccessPermission());
            policy.setEncryptionKeyLength(256);
            doc.protect(policy);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static void draw(PDDocument doc, PDImageXObject image) throws IOException {
        PDPage page = doc.getPage(0);
        try (PDPageContentStream cs = new PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true)) {
            cs.drawImage(image, 72, 300, 150, 150);
        }
    }

    private static BufferedImage image(int width, int height) {
        BufferedImage img = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < height; y++) {
            for (int x = 0; x < width; x++) {
                img.setRGB(x, y, (x * 7 + y * 13) & 0xFFFFFF);
            }
        }
        return img;
    }
}
