package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ValidationLayoutTest {
    @Test
    void columnWidthsReserveSpaceForTheMessageAtEveryScale() {
        for (double zoom : new double[]{1, 1.25, 2}) {
            assertEquals(74 * zoom, ValidationScreen.columnWidth(420 * zoom, zoom, 74, 168, .16));
            assertEquals(168 * zoom, ValidationScreen.columnWidth(1600 * zoom, zoom, 74, 168, .16));
        }
    }
}
