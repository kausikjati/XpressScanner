package com.xpressscanner.logic;

import static com.google.mlkit.vision.barcode.common.Barcode.*;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

public class ScanSelectionTest {
    private final ScanSelection selection = new ScanSelection();

    private int single(String value, int format) {
        selection.beginFrame();
        selection.consider(0, value, format, 400, 300, 800, 600);
        return selection.confirmedIndex();
    }

    @Test public void singleQrAndChecksummedLabelsPassOnFirstFrame() {
        assertEquals(0, single("https://example.org/?a=1&b=2", FORMAT_QR_CODE));
        assertEquals(0, single("01234", FORMAT_CODE_128));
        assertEquals(0, single("4006381333931", FORMAT_EAN_13));
        assertEquals(0, single("12345", FORMAT_DATA_MATRIX));
    }

    @Test public void uncheckedLabelsNeedConsecutiveMatchingValueAndFormat() {
        for (int type : new int[]{FORMAT_CODE_39, FORMAT_ITF, FORMAT_CODABAR}) {
            assertEquals(-1, single("12345", type));
            assertEquals(-1, single("12346", type));
            assertEquals(0, single("12346", type));
        }
        assertEquals(-1, single("12346", FORMAT_CODE_39));
    }

    @Test public void emptyFramesAndSessionChangesBreakConfirmation() {
        assertEquals(-1, single("A", FORMAT_CODE_39));
        selection.beginFrame();
        assertEquals(-1, selection.confirmedIndex());
        assertEquals(-1, single("A", FORMAT_CODE_39));
        selection.reset();
        assertEquals(-1, single("A", FORMAT_CODE_39));
        assertEquals(0, single("A", FORMAT_CODE_39));
    }

    @Test public void ignoresBlankAndCroppedCodesInNonSquarePreview() {
        selection.beginFrame();
        selection.consider(0, null, FORMAT_QR_CODE, 200, 400, 400, 800);
        selection.consider(1, "  ", FORMAT_CODE_128, 200, 400, 400, 800);
        selection.consider(2, "outside", FORMAT_QR_CODE, -5, 400, 400, 800);
        selection.consider(3, "visible", FORMAT_CODE_128, 210, 700, 400, 800);
        assertEquals(3, selection.confirmedIndex());
    }

    @Test public void nearestVisibleCodeWinsRegardlessOfOrder() {
        selection.beginFrame();
        selection.consider(0, "edge", FORMAT_CODE_128, 50, 20, 800, 600);
        selection.consider(1, "near", FORMAT_QR_CODE, 410, 300, 800, 600);
        assertEquals(-1, selection.confirmedIndex());
        selection.beginFrame();
        selection.consider(0, "near", FORMAT_QR_CODE, 405, 300, 800, 600);
        selection.consider(1, "edge", FORMAT_CODE_128, 60, 20, 800, 600);
        assertEquals(0, selection.confirmedIndex());
    }

    @Test public void smallJitterBetweenTwoTargetsDoesNotSwitchLabels() {
        selection.beginFrame();
        selection.consider(0, "A", FORMAT_CODE_128, 355, 300, 800, 600);
        selection.consider(1, "B", FORMAT_CODE_128, 450, 300, 800, 600);
        assertEquals(-1, selection.confirmedIndex());
        selection.beginFrame();
        selection.consider(0, "A", FORMAT_CODE_128, 345, 300, 800, 600);
        selection.consider(1, "B", FORMAT_CODE_128, 440, 300, 800, 600);
        assertEquals(0, selection.confirmedIndex());
    }
}
