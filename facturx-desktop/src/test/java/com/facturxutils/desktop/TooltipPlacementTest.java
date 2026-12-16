package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TooltipPlacementTest {
    private static final double OWNER_X = 100;
    private static final double OWNER_WIDTH = 1000;

    @Test
    void aTooltipThatFitsStaysWhereItWas() {
        assertEquals(400, TooltipPlacement.fittedX(400, 200, OWNER_X, OWNER_WIDTH));
    }

    @Test
    void aTooltipPastTheRightEdgeSlidesLeftOfTheMargin() {
        // The window ends at 1100; a 300px tooltip must end 8px before that.
        assertEquals(1100 - TooltipPlacement.MARGIN - 300,
            TooltipPlacement.fittedX(1000, 300, OWNER_X, OWNER_WIDTH));
    }

    @Test
    void aTooltipLeftOfTheWindowMovesInsideIt() {
        assertEquals(OWNER_X + TooltipPlacement.MARGIN, TooltipPlacement.fittedX(20, 200, OWNER_X, OWNER_WIDTH));
    }

    @Test
    void aTooltipWiderThanTheWindowStartsAtTheLeftMargin() {
        assertEquals(OWNER_X + TooltipPlacement.MARGIN, TooltipPlacement.fittedX(500, 1200, OWNER_X, OWNER_WIDTH));
    }

    @Test
    void aTooltipWrapsAtItsMaximumWidthOrAtTheWindowWhenNarrower() {
        assertEquals(TooltipPlacement.MAX_WIDTH, TooltipPlacement.maxWidthIn(1600), 0.001);
        assertEquals(284.0, TooltipPlacement.maxWidthIn(300), 0.001);
        assertEquals(120.0, TooltipPlacement.maxWidthIn(40), 0.001);
    }
}
