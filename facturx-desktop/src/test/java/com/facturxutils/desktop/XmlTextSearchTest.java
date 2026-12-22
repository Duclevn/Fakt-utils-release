package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class XmlTextSearchTest {
    @Test
    void editsSkipTheFullTextScanWhileTheFindBarIsHidden() {
        assertFalse(XmlTextSearch.shouldRescanAfterEdit(false, "ram:ID"));
    }

    @Test
    void editsSkipTheScanWithoutAQuery() {
        assertFalse(XmlTextSearch.shouldRescanAfterEdit(true, ""));
        assertFalse(XmlTextSearch.shouldRescanAfterEdit(true, null));
        assertTrue(XmlTextSearch.shouldRescanAfterEdit(true, "ID"));
    }

    @Test
    void countsCaseInsensitiveNonOverlappingMatches() {
        assertEquals(3, XmlTextSearch.summarize("<ID>a</id> <Id/>", -1, "id").count());
        assertEquals(1, XmlTextSearch.summarize("aaa", -1, "aa").count());
        assertEquals(0, XmlTextSearch.summarize("abc", -1, "").count());
        assertEquals(0, XmlTextSearch.summarize("abc", -1, null).count());
        assertEquals(0, XmlTextSearch.summarize("abc", -1, "zzz").count());
    }

    @Test
    void numbersTheMatchAtTheSelectionInTheSamePass() {
        String text = "x ID x ID x ID";
        assertEquals(new XmlTextSearch.Summary(3, 1), XmlTextSearch.summarize(text, 2, "ID"));
        assertEquals(new XmlTextSearch.Summary(3, 2), XmlTextSearch.summarize(text, 7, "ID"));
        assertEquals(new XmlTextSearch.Summary(3, 3), XmlTextSearch.summarize(text, 12, "ID"));
        assertEquals(new XmlTextSearch.Summary(3, 1), XmlTextSearch.summarize(text, 0, "ID"));
        assertEquals(new XmlTextSearch.Summary(3, 1), XmlTextSearch.summarize(text, -1, "ID"));
    }

    @Test
    void aSelectionThatIsNotAMatchStartNumbersTheFirstMatch() {
        assertEquals(1, XmlTextSearch.summarize("x ID x ID", 4, "ID").matchNumber());
    }

    @Test
    void stepsBetweenCachedMatchStartsAndWraps() {
        int[] starts = XmlTextSearch.matchStarts("x ID x ID x ID", "id");
        assertArrayEquals(new int[] {2, 7, 12}, starts);

        assertEquals(7, XmlTextSearch.nextMatch(starts, 4));
        assertEquals(7, XmlTextSearch.nextMatch(starts, 7));
        assertEquals(2, XmlTextSearch.nextMatch(starts, 13));
        assertEquals(7, XmlTextSearch.previousMatch(starts, 11));
        assertEquals(12, XmlTextSearch.previousMatch(starts, 1));
        assertEquals(12, XmlTextSearch.previousMatch(starts, -1));
        assertEquals(-1, XmlTextSearch.nextMatch(new int[0], 0));
        assertEquals(-1, XmlTextSearch.previousMatch(new int[0], 0));
    }

    @Test
    void numbersOnlyAnExactMatchStart() {
        int[] starts = XmlTextSearch.matchStarts("x ID x ID", "ID");
        assertEquals(2, XmlTextSearch.matchNumber(starts, 7));
        assertEquals(1, XmlTextSearch.matchNumber(starts, 5));
        assertEquals(0, XmlTextSearch.matchStarts("abc", null).length);
    }

    @Test
    void describesAnOffsetAsLineAndColumn() {
        String text = "<a>\n  <b/>\n</a>";
        assertEquals(Messages.text("xml.position", 1, 1), XmlTextSearch.position(text, 0));
        assertEquals(Messages.text("xml.position", 2, 3), XmlTextSearch.position(text, 6));
        assertEquals(Messages.text("xml.position", 3, 1), XmlTextSearch.position(text, 11));
        assertEquals(Messages.text("xml.position", 3, 5), XmlTextSearch.position(text, 999));
        assertEquals(Messages.text("xml.position", 1, 1), XmlTextSearch.position("", -4));
    }

    @Test
    void aSelectionIsAMatchOnlyWhenItIsExactlyOneHitIgnoringCase() {
        String text = "<a>Invoice</a>";
        org.junit.jupiter.api.Assertions.assertTrue(XmlTextSearch.isMatch(text, 3, 10, "invoice"));
        org.junit.jupiter.api.Assertions.assertFalse(XmlTextSearch.isMatch(text, 3, 9, "invoice"));
        org.junit.jupiter.api.Assertions.assertFalse(XmlTextSearch.isMatch(text, 4, 11, "invoice"));
        org.junit.jupiter.api.Assertions.assertFalse(XmlTextSearch.isMatch(text, 3, 3, ""));
        org.junit.jupiter.api.Assertions.assertFalse(XmlTextSearch.isMatch(text, 3, 10, null));
    }
}
