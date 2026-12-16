package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ScrollViewportMathTest {
    @Test
    void treatsOnlyARealExtentDifferenceAsOverflow() {
        assertFalse(ScrollViewportMath.isOverflowing(500, 500));
        assertFalse(ScrollViewportMath.isOverflowing(500, 500.5));
        assertTrue(ScrollViewportMath.isOverflowing(500, 500.5001));
        assertFalse(ScrollViewportMath.isOverflowing(0, 2_000));
        assertFalse(ScrollViewportMath.isOverflowing(Double.NaN, 2_000));
    }

    @Test
    void preservesPixelOffsetWhenContentExpands() {
        double offset = ScrollViewportMath.pixelOffset(2_000, 500, 0.4);

        assertEquals(600, offset);
        assertEquals(600.0 / 3_500,
            ScrollViewportMath.vvalueForPixelOffset(4_000, 500, offset), 0.0000001);
    }

    @Test
    void preservesPixelOffsetWhenContentCollapses() {
        double offset = ScrollViewportMath.pixelOffset(4_000, 500, 0.5);

        assertEquals(1,
            ScrollViewportMath.vvalueForPixelOffset(2_000, 500, offset), 0.0000001);
    }

    @Test
    void clampsToTheBottomWhenTheNewContentIsTooShortForTheOldOffset() {
        assertEquals(1,
            ScrollViewportMath.vvalueForPixelOffset(1_000, 500, 2_000), 0.0000001);
        assertEquals(0,
            ScrollViewportMath.vvalueForPixelOffset(400, 500, 200), 0.0000001);
    }

    @Test
    void adjustsPixelOffsetToKeepToggledRowAtTheSameViewportY() {
        assertEquals(720,
            ScrollViewportMath.adjustPixelOffsetForViewportShift(600, 320, 440),
            0.0000001);
        assertEquals(480,
            ScrollViewportMath.adjustPixelOffsetForViewportShift(600, 440, 320),
            0.0000001);
    }
}
