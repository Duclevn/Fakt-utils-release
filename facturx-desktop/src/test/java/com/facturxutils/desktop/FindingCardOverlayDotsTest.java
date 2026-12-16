package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class FindingCardOverlayDotsTest {
    private static final double Y = 20;
    private static final double PITCH = FindingCardOverlay.DOT_PITCH;

    @Test
    void aShortMarkIsDottedFromEndToEnd() {
        assertEquals(List.of(10.0, Y, 30.0, Y), FindingCardOverlay.dotPoints(10, 30, 800, Y, 1));
    }

    @Test
    void aMarkMillionsOfPixelsWideOnlyGetsTheDotsInView() {
        // An invoice written on one line: the element under the card spans 50 million pixels.
        List<Double> points = FindingCardOverlay.dotPoints(-20_000_000, 30_000_000, 800, Y, 1);
        assertEquals(4, points.size());
        assertTrue(points.get(0) >= -2 * PITCH - 1e-9 && points.get(0) <= 0, "starts just left of the view: " + points.get(0));
        assertTrue(points.get(2) >= 800 && points.get(2) <= 800 + PITCH, "ends just right of the view: " + points.get(2));
    }

    @Test
    void scrollingSidewaysKeepsTheDotsOnTheirGrid() {
        double minX = -1001;
        double first = FindingCardOverlay.dotPoints(minX, 5000, 300, Y, 1).get(0);
        double pitches = (first - minX) / PITCH;
        assertEquals(Math.rint(pitches), pitches, 1e-9);
        double zoomed = FindingCardOverlay.dotPoints(minX, 5000, 300, Y, 1.5).get(0);
        double zoomedPitches = (zoomed - minX) / (PITCH * 1.5);
        assertEquals(Math.rint(zoomedPitches), zoomedPitches, 1e-9);
    }

    @Test
    void aMarkOutOfViewHasNoDots() {
        assertTrue(FindingCardOverlay.dotPoints(900, 1200, 800, Y, 1).isEmpty());
        assertTrue(FindingCardOverlay.dotPoints(-500, -100, 800, Y, 1).isEmpty());
    }
}
