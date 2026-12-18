package com.doctrace.document.watermark;

import java.util.List;

/**
 * Marks found on one page.
 *
 * @param pageNumber    1-based page number
 * @param discreetMarks every discreet mark found, repeats included
 * @param visibleLines  every visible mark line found, as written on the page
 */
public record PageMarks(int pageNumber, List<FoundMark> discreetMarks, List<String> visibleLines) {

    public PageMarks {
        discreetMarks = List.copyOf(discreetMarks);
        visibleLines = List.copyOf(visibleLines);
    }

    public long count(FoundMark mark) {
        return discreetMarks.stream().filter(mark::equals).count();
    }
}
