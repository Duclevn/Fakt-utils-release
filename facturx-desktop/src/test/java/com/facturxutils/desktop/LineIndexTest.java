package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class LineIndexTest {
    @Test
    void agreesWithCountingFromTheStartForEveryOffset() {
        for (String text : new String[] {"", "abc", "\n", "a\nb", "\n\nx\n", "line one\r\nline two\n\nend"}) {
            LineIndex lines = new LineIndex(text);
            for (int offset = -2; offset <= text.length() + 2; offset++) {
                assertEquals(ValidationLocations.lineAt(text, offset), lines.lineAt(offset), text + " @" + offset);
            }
        }
    }

    @Test
    void startOfLineIsTheOffsetAfterThePreviousNewline() {
        LineIndex lines = new LineIndex("ab\ncd\n\nef");
        assertEquals(0, lines.startOfLine(0));
        assertEquals(0, lines.startOfLine(1));
        assertEquals(3, lines.startOfLine(2));
        assertEquals(6, lines.startOfLine(3));
        assertEquals(7, lines.startOfLine(4));
        assertEquals(9, lines.startOfLine(5));
        assertEquals(9, lines.startOfLine(99));
    }
}
