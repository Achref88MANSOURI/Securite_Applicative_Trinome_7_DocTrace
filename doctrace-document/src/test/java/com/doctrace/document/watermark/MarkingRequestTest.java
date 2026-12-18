package com.doctrace.document.watermark;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.doctrace.core.error.InvalidInputException;
import com.doctrace.core.id.DistributionId;
import com.doctrace.core.id.UserId;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MarkingRequestTest {

    private static final String TAG = "0123456789abcdef0123456789abcdef";

    private static MarkingRequest with(String tag, List<MarkPosition> positions) {
        return new MarkingRequest(DistributionId.random(), new UserId("reader-a"), Requests.ISSUED, tag, positions);
    }

    @Test
    void requiresAtLeastThreeDistinctPositions() {
        assertThrows(InvalidInputException.class, () -> with(TAG, Requests.THREE.subList(0, 2)));
        assertThrows(InvalidInputException.class, () -> with(TAG, List.of(
                new MarkPosition(0.1, 0.1), new MarkPosition(0.1, 0.1), new MarkPosition(0.5, 0.5))));
        assertThrows(InvalidInputException.class, () -> with(TAG, null));

        List<MarkPosition> seventeen = new ArrayList<>();
        for (int i = 0; i < 17; i++) {
            seventeen.add(new MarkPosition(i / 20.0, i / 20.0));
        }
        assertThrows(InvalidInputException.class, () -> with(TAG, seventeen));
    }

    @Test
    void requiresA128BitLowerCaseHexTag() {
        assertThrows(InvalidInputException.class, () -> with("0123", Requests.THREE));
        assertThrows(InvalidInputException.class, () -> with(TAG.toUpperCase(), Requests.THREE));
        assertThrows(InvalidInputException.class, () -> with(TAG + "00", Requests.THREE));
        assertThrows(InvalidInputException.class, () -> with(null, Requests.THREE));
    }

    @Test
    void positionsMustBeInsideThePage() {
        assertThrows(InvalidInputException.class, () -> new MarkPosition(-0.01, 0.5));
        assertThrows(InvalidInputException.class, () -> new MarkPosition(0.5, 1.01));
        assertThrows(InvalidInputException.class, () -> new MarkPosition(Double.NaN, 0.5));
    }

    @Test
    void positionsAreCopied() {
        List<MarkPosition> positions = new ArrayList<>(Requests.THREE);
        MarkingRequest r = with(TAG, positions);
        positions.clear();

        assertEquals(3, r.positions().size());
    }

    @Test
    void marksHaveTheDocumentedFormat() {
        MarkingRequest r = new MarkingRequest(DistributionId.parse("0f8fad5b-d9cb-469f-a165-70867728950e"),
                new UserId("reader-a"), Requests.ISSUED, TAG, Requests.THREE);

        assertEquals("CONFIDENTIEL - reader-a - 2026-11-28 10:15 UTC - 0f8fad5b", MarkText.visible(r));
        assertEquals("DOCTRACE-MARK-v1:0f8fad5b-d9cb-469f-a165-70867728950e:" + TAG, MarkText.discreet(r));
    }
}
