package com.doctrace.document.watermark;

import com.doctrace.core.error.InvalidInputException;

/**
 * Where to place one discreet mark, as fractions of the page's visible area:
 * (0, 0) is the bottom-left corner, (1, 1) the top-right. Positions are chosen per
 * distribution by the caller, so different copies carry marks in different places.
 */
public record MarkPosition(double x, double y) {

    public MarkPosition {
        if (!(x >= 0 && x <= 1) || !(y >= 0 && y <= 1)) {
            throw new InvalidInputException("mark positions must be between 0 and 1");
        }
    }
}
