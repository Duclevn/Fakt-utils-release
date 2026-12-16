package com.facturxutils.desktop;

import java.util.Arrays;

/**
 * The line starts of one text, found in a single pass, so that the line of an offset and the
 * offset of a line are a binary search instead of a scan from the start. A validation run with
 * thousands of findings on a large file asks for thousands of lines.
 */
final class LineIndex {
    private final int length;
    /** Offsets of every newline character, in order. */
    private final int[] newlines;

    LineIndex(String text) {
        String value = text == null ? "" : text;
        length = value.length();
        int[] found = new int[16];
        int count = 0;
        for (int index = value.indexOf('\n'); index >= 0; index = value.indexOf('\n', index + 1)) {
            if (count == found.length) {
                found = Arrays.copyOf(found, found.length * 2);
            }
            found[count++] = index;
        }
        newlines = Arrays.copyOf(found, count);
    }

    /** The 1-based line holding a character offset; as {@link ValidationLocations#lineAt(String, int)}. */
    int lineAt(int offset) {
        int end = Math.max(0, Math.min(offset, length));
        int position = Arrays.binarySearch(newlines, end);
        // The newlines before end: an exact hit at end is not before it.
        int before = position >= 0 ? position : -position - 1;
        return before + 1;
    }

    /** The offset where a 1-based line starts, the end of the text for a line past the last one. */
    int startOfLine(int line) {
        if (line <= 1) {
            return 0;
        }
        return line - 2 < newlines.length ? newlines[line - 2] + 1 : length;
    }
}
