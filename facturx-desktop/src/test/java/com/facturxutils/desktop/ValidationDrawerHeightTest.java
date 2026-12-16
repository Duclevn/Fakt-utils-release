package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ValidationDrawerHeightTest {
    @Test
    void theDefaultDrawerIs240PixelsTallWhateverTheWindowHeight() {
        for (double height : new double[] {600, 650, 820, 1200}) {
            double divider = ValidationDrawer.dividerFor(Double.NaN, 1.0, height);
            assertEquals(240, height * (1 - divider), 0.001, "height " + height);
        }
    }

    @Test
    void theDefaultFollowsTheInterfaceZoom() {
        double divider = ValidationDrawer.dividerFor(Double.NaN, 1.25, 1000);

        assertEquals(300, 1000 * (1 - divider), 0.001);
    }

    @Test
    void theHeightTheUserDraggedToIsKeptWhenTheWindowIsResized() {
        double before = ValidationDrawer.dividerFor(400, 1.0, 820);
        double after = ValidationDrawer.dividerFor(400, 1.0, 1100);

        assertEquals(400, 820 * (1 - before), 0.001);
        assertEquals(400, 1100 * (1 - after), 0.001);
    }

    @Test
    void inAShortWindowTheDefaultDrawerLeavesTheDocumentSixtyPercent() {
        double divider = ValidationDrawer.dividerFor(Double.NaN, 1.0, 350);

        assertEquals(140, 350 * (1 - divider), 0.001);
    }

    @Test
    void aPassedResultOpensAShorterDrawer() {
        double divider = ValidationDrawer.dividerFor(Double.NaN, 1.0, 820, true);

        assertEquals(76, 820 * (1 - divider), 0.001);
    }

    @Test
    void aDraggedHeightIsNotCapped() {
        double divider = ValidationDrawer.dividerFor(200, 1.0, 350, true);

        assertEquals(200, 350 * (1 - divider), 0.001, "a dragged height is kept even above the 40% opening cap");
    }

    @Test
    void theFittedHeightFollowsTheZoomAndTheShortWindowCap() {
        assertEquals(150, 1000 * (1 - ValidationDrawer.dividerForOpening(Double.NaN, 1.25, 1000, 120)), 0.001);
        assertEquals(140, 350 * (1 - ValidationDrawer.dividerForOpening(Double.NaN, 1.0, 350, 240)), 0.001);
    }
}
