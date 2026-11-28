package com.doctrace.document.watermark;

import com.doctrace.core.distribution.FailureReason;
import com.doctrace.core.error.InvalidInputException;
import com.doctrace.document.admission.PdfRejectedException;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Checks a marked copy before it may be issued (SR-11, spec 5.5 step 5). It trusts
 * nothing the watermarker said: it loads the output again and requires, on every page,
 * the visible line for this request and at least one discreet mark per requested position.
 */
public final class MarkVerifier {

    private MarkVerifier() {
    }

    /**
     * @param expectedPages page count of the original; the copy must have exactly as many
     * @throws MarkingException with MARK_VERIFICATION_FAILED if any check fails
     */
    public static void verify(byte[] copy, MarkingRequest request, int expectedPages) {
        if (request == null || expectedPages < 1) {
            throw new InvalidInputException("request and expectedPages are required");
        }
        if (copy == null || copy.length == 0 || copy.length > PdfWatermarker.MAX_MARKED_BYTES
                || !new String(copy, 0, Math.min(5, copy.length), StandardCharsets.ISO_8859_1).equals("%PDF-")) {
            throw new MarkingException(FailureReason.MARK_VERIFICATION_FAILED);
        }
        List<PageMarks> pages;
        try {
            pages = MarkReader.read(copy);
        } catch (PdfRejectedException e) {
            throw new MarkingException(FailureReason.MARK_VERIFICATION_FAILED, e);
        }
        if (pages.size() != expectedPages) {
            throw new MarkingException(FailureReason.MARK_VERIFICATION_FAILED);
        }
        String visible = MarkText.visible(request);
        FoundMark expected = MarkText.expectedMark(request);
        int required = request.positions().size();
        for (PageMarks page : pages) {
            if (!page.visibleLines().contains(visible) || page.count(expected) < required) {
                throw new MarkingException(FailureReason.MARK_VERIFICATION_FAILED);
            }
        }
    }
}
