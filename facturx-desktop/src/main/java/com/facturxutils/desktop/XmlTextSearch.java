package com.facturxutils.desktop;

import java.util.Arrays;

/**
 * Pure text scans behind the XML editor's find bar. They walk the whole
 * document, so the editor only runs them while the find bar is visible and
 * debounces them while the text is being edited.
 */
final class XmlTextSearch {
    private XmlTextSearch() {
    }

    /** Whether an edit should trigger a full-text rescan: only for a visible bar with a query. */
    static boolean shouldRescanAfterEdit(boolean searchBarVisible, String query) {
        return searchBarVisible && query != null && !query.isEmpty();
    }

    static boolean matchesAt(String text, int index, String query) {
        return index >= 0
            && index + query.length() <= text.length()
            && text.regionMatches(true, index, query, 0, query.length());
    }

    /** Whether the characters from {@code start} to {@code end} are exactly one match of {@code query}. */
    static boolean isMatch(String text, int start, int end, String query) {
        return query != null && !query.isEmpty() && end - start == query.length() && matchesAt(text, start, query);
    }

    /** Match count and the current match's 1-based number. */
    record Summary(int count, int matchNumber) {
    }

    /**
     * Counts the non-overlapping case-insensitive matches and numbers the one that starts at
     * {@code selectedStart} (1 when none does).
     */
    static Summary summarize(String text, int selectedStart, String query) {
        int[] starts = matchStarts(text, query);
        return new Summary(starts.length, matchNumber(starts, selectedStart));
    }

    /**
     * Starts of the non-overlapping case-insensitive matches, in document order. One walk over
     * the text serves the count, the current match's number and every Next/Previous step until
     * the text or the query changes.
     */
    static int[] matchStarts(String text, String query) {
        if (text == null || query == null || query.isEmpty()) {
            return new int[0];
        }
        int[] starts = new int[16];
        int count = 0;
        int step = query.length();
        for (int index = 0; index <= text.length() - step; index++) {
            if (matchesAt(text, index, query)) {
                if (count == starts.length) {
                    starts = Arrays.copyOf(starts, count * 2);
                }
                starts[count++] = index;
                index += step - 1;
            }
        }
        return Arrays.copyOf(starts, count);
    }

    /** The first match at or after {@code from}, wrapping to the first match; -1 without matches. */
    static int nextMatch(int[] starts, int from) {
        if (starts.length == 0) {
            return -1;
        }
        int position = insertionPoint(starts, from);
        return position < starts.length ? starts[position] : starts[0];
    }

    /** The last match at or before {@code from}, wrapping to the last match; -1 without matches. */
    static int previousMatch(int[] starts, int from) {
        if (starts.length == 0) {
            return -1;
        }
        int found = Arrays.binarySearch(starts, from);
        if (found >= 0) {
            return starts[found];
        }
        int position = -found - 1;
        return position > 0 ? starts[position - 1] : starts[starts.length - 1];
    }

    /** The 1-based number of the match that starts at {@code selectedStart}, or 1 when none does. */
    static int matchNumber(int[] starts, int selectedStart) {
        int found = Arrays.binarySearch(starts, selectedStart);
        return found >= 0 ? found + 1 : 1;
    }

    private static int insertionPoint(int[] starts, int from) {
        int found = Arrays.binarySearch(starts, from);
        return found >= 0 ? found : -found - 1;
    }

    /** "Line N, column M" (both 1-based) for a character offset, as announced for the XML editor's caret. */
    static String position(String text, int offset) {
        int end = Math.max(0, Math.min(offset, text.length()));
        int line = 1;
        int lineStart = 0;
        for (int index = 0; index < end; index++) {
            if (text.charAt(index) == '\n') {
                line++;
                lineStart = index + 1;
            }
        }
        return Messages.text("xml.position", line, end - lineStart + 1);
    }
}
