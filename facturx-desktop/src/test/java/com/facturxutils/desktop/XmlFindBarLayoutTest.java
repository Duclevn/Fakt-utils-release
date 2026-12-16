package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class XmlFindBarLayoutTest {
    // Natural widths at 100% zoom: Find, the 12-character field minimum,
    // Previous, Next, Close and "1 / 19". One row needs 549 with the gaps.
    private static final double LABEL = 34;
    private static final double FIELD_MIN = 144;
    private static final double PREVIOUS = 86;
    private static final double NEXT = 58;
    private static final double CLOSE = 62;
    private static final double STATUS = 125;

    @Test
    void everythingStaysOnOneRowWhileTheFieldKeepsItsMinimum() {
        assertTrue(XmlFindBarPane.oneRow(549, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, STATUS));
    }

    @Test
    void theButtonsMoveToASecondRowRatherThanBeingCut() {
        assertFalse(XmlFindBarPane.oneRow(548, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, STATUS));
    }

    @Test
    void largerTextNeedsMoreWidthForOneRow() {
        double zoom = 1.6;
        assertFalse(XmlFindBarPane.oneRow(549 * 1.3, LABEL * zoom, FIELD_MIN * zoom,
            PREVIOUS * zoom, NEXT * zoom, CLOSE * zoom, STATUS * zoom));
    }

    @Test
    void theReplaceButtonsUnderTheCountTakeNoExtraRoomWhileTheyAreNarrower() {
        // Replace and Replace all are about 150 wide; the count and the three buttons are wider.
        assertTrue(XmlFindBarPane.oneRow(549, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, STATUS, 150));
        assertFalse(XmlFindBarPane.oneRow(548, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, STATUS, 150));
    }

    @Test
    void wideReplaceButtonsUnderAnEmptyCountNeedMoreRoomThanTheFindRow() {
        // With an empty count the find row needs 416; 300 of replace buttons need 34 + 144 + 300 + 3 * 8.
        assertTrue(XmlFindBarPane.oneRow(416, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, 0, 150));
        assertFalse(XmlFindBarPane.oneRow(415, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, 0, 300));
        assertTrue(XmlFindBarPane.oneRow(34 + 8 + 144 + 8 + 300, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, 0, 300));
    }

    @Test
    void anEmptyCountTakesNoWidth() {
        assertTrue(XmlFindBarPane.oneRow(416, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, 0));
        assertFalse(XmlFindBarPane.oneRow(415, LABEL, FIELD_MIN, PREVIOUS, NEXT, CLOSE, 0));
    }
}
