package com.doctrace.document.admission;

import com.doctrace.core.DocTraceLimits;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSStream;
import org.apache.pdfbox.pdmodel.PDDocument;

/**
 * Walks every object reachable from the document trailer, without decoding any stream,
 * and refuses content that is active, embedded or outside the processing limits
 * (SR-05, SR-06, spec 5.5).
 *
 * <p>Checking every object, rather than only the usual places (catalogue, pages,
 * annotations), also catches active content hidden in unusual places, such as an
 * action chained under {@code /Next}.
 *
 * <p>Known limit: images drawn inline in a content stream (BI ... EI) are not
 * inspected, because that would mean decoding the content streams.
 */
public final class PdfInspector {

    /** Upper bound on objects visited, so a crafted file cannot make inspection endless. */
    static final int MAX_OBJECTS = 500_000;

    /** Keys whose mere presence means active or embedded content. */
    private static final Map<COSName, RejectionReason> FORBIDDEN_KEYS = Map.of(
            COSName.JS, RejectionReason.ACTIVE_CONTENT,
            COSName.JAVA_SCRIPT, RejectionReason.ACTIVE_CONTENT,
            COSName.OPEN_ACTION, RejectionReason.ACTIVE_CONTENT,
            COSName.AA, RejectionReason.ACTIVE_CONTENT,
            COSName.getPDFName("XFA"), RejectionReason.ACTIVE_CONTENT,
            COSName.EMBEDDED_FILES, RejectionReason.EMBEDDED_FILE,
            COSName.EF, RejectionReason.EMBEDDED_FILE);

    /** Action types (/S) that run code, open files or send data. */
    private static final Set<COSName> FORBIDDEN_ACTIONS = Set.of(
            COSName.JAVA_SCRIPT,
            COSName.getPDFName("Launch"),
            COSName.getPDFName("SubmitForm"),
            COSName.getPDFName("ImportData"),
            COSName.getPDFName("GoToE"),
            COSName.getPDFName("RichMediaExecute"),
            COSName.getPDFName("Rendition"),
            COSName.getPDFName("Movie"),
            COSName.getPDFName("Sound"));

    /** Annotation types that embed media, 3D scenes or files. */
    private static final Set<COSName> FORBIDDEN_ANNOTATIONS = Set.of(
            COSName.getPDFName("RichMedia"),
            COSName.getPDFName("3D"),
            COSName.getPDFName("Screen"),
            COSName.getPDFName("Movie"),
            COSName.getPDFName("Sound"),
            COSName.getPDFName("FileAttachment"));

    /** Filters that keep pixels exact, so the image could carry LSB steganography. */
    private static final Set<COSName> LOSSLESS_FILTERS = Set.of(
            COSName.FLATE_DECODE,
            COSName.LZW_DECODE,
            COSName.RUN_LENGTH_DECODE,
            COSName.ASCII_HEX_DECODE,
            COSName.ASCII85_DECODE);

    private PdfInspector() {
    }

    public static void inspect(PDDocument document) {
        inspect(document, MAX_OBJECTS);
    }

    /** Same, with a custom object limit; lets tests exercise the limit without building a huge file. */
    static void inspect(PDDocument document, int maxObjects) {
        List<COSStream> images = new ArrayList<>();
        Set<COSBase> masks = Collections.newSetFromMap(new IdentityHashMap<>());
        Set<COSBase> visited = Collections.newSetFromMap(new IdentityHashMap<>());
        Deque<COSBase> pending = new ArrayDeque<>();
        pending.push(document.getDocument().getTrailer());

        while (!pending.isEmpty()) {
            COSBase item = dereference(pending.pop());
            if (item == null || !visited.add(item)) {
                continue;
            }
            if (visited.size() > maxObjects) {
                throw new PdfRejectedException(RejectionReason.TOO_COMPLEX);
            }
            if (item instanceof COSDictionary dict) {
                checkDictionary(dict);
                if (dict instanceof COSStream stream && COSName.IMAGE.equals(dict.getCOSName(COSName.SUBTYPE))) {
                    images.add(stream);
                }
                COSBase mask = dereference(dict.getDictionaryObject(COSName.SMASK));
                if (mask != null) {
                    masks.add(mask);
                }
                for (COSBase value : dict.getValues()) {
                    pending.push(value);
                }
            } else if (item instanceof COSArray array) {
                for (COSBase value : array) {
                    pending.push(value);
                }
            }
        }

        for (COSStream image : images) {
            checkImage(image, masks.contains(image));
        }
    }

    private static void checkDictionary(COSDictionary dict) {
        for (Map.Entry<COSName, RejectionReason> forbidden : FORBIDDEN_KEYS.entrySet()) {
            if (dict.containsKey(forbidden.getKey())) {
                throw new PdfRejectedException(forbidden.getValue());
            }
        }
        COSName action = dict.getCOSName(COSName.S);
        if (action != null && FORBIDDEN_ACTIONS.contains(action)) {
            throw new PdfRejectedException(RejectionReason.ACTIVE_CONTENT);
        }
        if (COSName.EMBEDDED_FILE.equals(dict.getCOSName(COSName.TYPE))) {
            throw new PdfRejectedException(RejectionReason.EMBEDDED_FILE);
        }
        COSName subtype = dict.getCOSName(COSName.SUBTYPE);
        if (subtype != null && FORBIDDEN_ANNOTATIONS.contains(subtype)) {
            throw new PdfRejectedException(RejectionReason.ACTIVE_CONTENT);
        }
    }

    private static void checkImage(COSStream image, boolean isSoftMask) {
        int width = image.getInt(COSName.WIDTH, -1);
        int height = image.getInt(COSName.HEIGHT, -1);
        if (width <= 0 || height <= 0) {
            throw new PdfRejectedException(RejectionReason.MALFORMED);
        }
        if ((long) width * height > DocTraceLimits.MAX_IMAGE_PIXELS) {
            throw new PdfRejectedException(RejectionReason.IMAGE_TOO_LARGE);
        }
        boolean stencilMask = image.getBoolean(COSName.IMAGE_MASK, false);
        if (!isSoftMask && !stencilMask && isLossless(image)
                && width >= DocTraceLimits.STEGANOGRAPHY_MIN_DIMENSION
                && height >= DocTraceLimits.STEGANOGRAPHY_MIN_DIMENSION) {
            throw new PdfRejectedException(RejectionReason.STEGANOGRAPHY_NOT_IMPLEMENTED);
        }
    }

    private static boolean isLossless(COSStream image) {
        COSBase filter = dereference(image.getDictionaryObject(COSName.FILTER));
        if (filter == null) {
            return true;
        }
        if (filter instanceof COSName name) {
            return LOSSLESS_FILTERS.contains(name);
        }
        if (filter instanceof COSArray array) {
            for (COSBase f : array) {
                if (!(dereference(f) instanceof COSName name) || !LOSSLESS_FILTERS.contains(name)) {
                    return false;
                }
            }
            return true;
        }
        return false;
    }

    private static COSBase dereference(COSBase base) {
        return base instanceof COSObject obj ? obj.getObject() : base;
    }
}
