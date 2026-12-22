package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import javafx.geometry.BoundingBox;
import javafx.geometry.Point2D;
import javafx.geometry.Rectangle2D;
import org.junit.jupiter.api.Test;

class XmlEditorMenuTest {
    private static String lookup(String line, String selected) {
        return XmlEditorMenu.lookupText(selected, line, line.indexOf(selected));
    }

    @Test
    void aValueWithAFourDigitSchemeIdOnItsLineIsLookedUpAsAParticipantId() {
        assertEquals("0225:152857363",
            lookup("        <ram:URIID schemeID=\"0225\">152857363</ram:URIID>", "152857363"));
        assertEquals("0208:0123456789",
            lookup("<cbc:EndpointID schemeID='0208'>0123456789</cbc:EndpointID>", "0123456789"));
        // The selection need not be the whole value.
        assertEquals("0225:1528", lookup("<ram:URIID schemeID=\"0225\">152857363</ram:URIID>", "1528"));
    }

    @Test
    void theNearestSchemeIdBeforeTheSelectionWins() {
        String line = "<a schemeID=\"0009\">111</a><b schemeID=\"0088\">222</b>";
        assertEquals("0088:222", lookup(line, "222"));
        assertEquals("0009:111", lookup(line, "111"));
        // A scheme after the value counts when there is none before it.
        assertEquals("0007:5567321707", lookup("5567321707 <x schemeID=\"0007\"/>", "5567321707"));
    }

    @Test
    void otherTextIsSearchedInTheDirectory() {
        assertEquals("Acme GmbH", lookup("<cbc:Name>Acme   GmbH</cbc:Name>", "Acme   GmbH"));
        // A schemeID that is not an ICD (VAT, email) gives no participant ID.
        assertEquals("FR12345678901", lookup("<ram:ID schemeID=\"VA\">FR12345678901</ram:ID>", "FR12345678901"));
        assertEquals("a@example.com", lookup("<cbc:EndpointID schemeID=\"EM\">a@example.com</cbc:EndpointID>", "a@example.com"));
        // Text with a space is a name, never part of a participant ID.
        assertEquals("Acme SA", lookup("<cbc:EndpointID schemeID=\"0009\">Acme SA</cbc:EndpointID>", "Acme SA"));
    }

    @Test
    void aParticipantIdIsLookedUpAsItIs() {
        assertEquals("0088:5790000435968", lookup("<x schemeID=\"0009\">0088:5790000435968</x>", "0088:5790000435968"));
    }

    @Test
    void nothingIsSentForAnEmptyMultiLineOrTooLongSelection() {
        assertNull(XmlEditorMenu.lookupText("", "<a/>", 0));
        assertNull(XmlEditorMenu.lookupText("   ", "<a>   </a>", 3));
        assertNull(XmlEditorMenu.lookupText(null, "", 0));
        assertNull(XmlEditorMenu.lookupText("<a>\n<b>", "<a>", 0));
        assertNull(XmlEditorMenu.lookupText("x".repeat(201), "", 0));
        assertEquals(200, XmlEditorMenu.lookupText("x".repeat(200), "", 0).length());
    }

    @Test
    void theItemSaysWhatItWillDo() {
        assertEquals(Messages.text("peppol.lookup"), XmlEditorMenu.itemText(null, false));
        assertEquals(Messages.text("peppol.lookup.select.one.line.up.to.format", 200), XmlEditorMenu.itemText(null, true));
        assertEquals(Messages.text("lookup.selection", "0225:152857363"), XmlEditorMenu.itemText("0225:152857363", true));
        assertEquals(Messages.text("search.peppol.directory.for.format", "Acme GmbH"), XmlEditorMenu.itemText("Acme GmbH", true));
        String longName = "A".repeat(60);
        assertEquals(Messages.text("search.peppol.directory.for.format", "A".repeat(39) + "\u2026"),
            XmlEditorMenu.itemText(longName, true));
    }

    private static final Rectangle2D SCREEN = new Rectangle2D(0, 0, 1920, 1040);

    @Test
    void theMenuOpensAtThePointerWhenItCoversNoSelection() {
        assertEquals(new Point2D(500, 300), XmlEditorMenu.menuPosition(new Point2D(500, 300), null, 300, 120, SCREEN));
        // A selection elsewhere on the screen does not move it.
        assertEquals(new Point2D(500, 300), XmlEditorMenu.menuPosition(new Point2D(500, 300),
            new BoundingBox(100, 100, 80, 20), 300, 120, SCREEN));
    }

    @Test
    void theMenuGoesUnderTheSelectionItWouldCover() {
        // Right-clicked on a selected value: the menu starts under its line, at the pointer's x.
        assertEquals(new Point2D(520, 324 + XmlEditorMenu.SELECTION_GAP), XmlEditorMenu.menuPosition(
            new Point2D(520, 310), new BoundingBox(480, 300, 120, 24), 300, 120, SCREEN));
    }

    @Test
    void theMenuGoesAboveTheSelectionWhenTheScreenHasNoRoomBelow() {
        Point2D placed = XmlEditorMenu.menuPosition(new Point2D(520, 990), new BoundingBox(480, 980, 120, 24),
            300, 120, SCREEN);
        assertEquals(new Point2D(520, 980 - XmlEditorMenu.SELECTION_GAP - 120), placed);
    }

    @Test
    void aSelectionTooTallForEitherSideLeavesTheMenuAtThePointerOnTheScreen() {
        Point2D placed = XmlEditorMenu.menuPosition(new Point2D(1800, 500), new BoundingBox(0, 10, 1920, 1020),
            300, 120, SCREEN);
        // Kept on the screen: the right edge moves it left.
        assertEquals(new Point2D(1620, 500), placed);
    }
}
