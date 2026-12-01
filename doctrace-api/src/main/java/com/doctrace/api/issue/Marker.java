package com.doctrace.api.issue;

import com.doctrace.document.watermark.MarkingRequest;
import com.doctrace.document.watermark.PdfWatermarker;

/**
 * The watermark step of the pipeline. Production uses {@link PdfWatermarker}; tests
 * replace it to inject failures. Whatever it returns is checked by the pipeline, so a
 * faulty marker cannot cause an unmarked copy to be issued.
 */
@FunctionalInterface
public interface Marker {

    byte[] mark(byte[] original, MarkingRequest request);

    static Marker pdfWatermarker() {
        PdfWatermarker watermarker = new PdfWatermarker();
        return watermarker::mark;
    }
}
