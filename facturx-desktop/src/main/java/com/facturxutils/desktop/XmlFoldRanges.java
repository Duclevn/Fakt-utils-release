package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;

/**
 * The parts of an XML text that can be collapsed: elements, start tags, comments and CDATA sections that run
 * over several lines. It reads the text once, also while it is not well-formed (an edit in progress): a broken
 * tag or an element without its end tag has no range, and the rest keeps its own.
 */
final class XmlFoldRanges {
    private record Open(String name, int line) {
    }

    private final String text;
    private final TreeMap<Integer, Integer> ranges = new TreeMap<>();
    private final List<Open> open = new ArrayList<>();
    private int position;
    private int line;

    private XmlFoldRanges(String text) {
        this.text = text;
    }

    /**
     * For each 0-based line that can be collapsed, the last line that then hides; the line itself stays. The
     * line of an end tag stays too when the tag stands alone there. When several ranges begin on one line,
     * the longest counts.
     */
    static TreeMap<Integer, Integer> of(String text) {
        XmlFoldRanges reader = new XmlFoldRanges(text);
        reader.read();
        return reader.ranges;
    }

    private void read() {
        while (true) {
            int next = text.indexOf('<', position);
            if (next < 0) {
                return;
            }
            moveTo(next);
            if (text.startsWith("<!--", position)) {
                section("-->");
            } else if (text.startsWith("<![CDATA[", position)) {
                section("]]>");
            } else if (text.startsWith("<?", position)) {
                section("?>");
            } else if (text.startsWith("</", position)) {
                endTag();
            } else {
                startTag();
            }
        }
    }

    private void moveTo(int target) {
        for (int index = position; index < target; index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        position = target;
    }

    private void section(String end) {
        int first = line;
        int found = text.indexOf(end, position);
        if (found < 0) {
            // Not closed yet: the next "<" is read as if this one were text.
            moveTo(position + 1);
            return;
        }
        moveTo(found + end.length());
        add(first, line);
    }

    private void startTag() {
        int first = line;
        int nameStart = position + 1;
        int close = tagEnd(nameStart);
        if (close < 0 || !isNameStart(nameStart)) {
            moveTo(nameStart);
            return;
        }
        String name = name(nameStart);
        boolean empty = text.charAt(close - 1) == '/';
        moveTo(close + 1);
        if (empty) {
            add(first, line);
        } else {
            open.add(new Open(name, first));
        }
    }

    private void endTag() {
        int close = tagEnd(position + 2);
        if (close < 0) {
            moveTo(position + 2);
            return;
        }
        String name = name(position + 2);
        for (int index = open.size() - 1; index >= 0; index--) {
            Open element = open.get(index);
            if (element.name().equals(name)) {
                add(element.line(), aloneOnItsLine() ? line - 1 : line);
                open.subList(index, open.size()).clear();
                break;
            }
        }
        moveTo(close + 1);
    }

    /** The tag's ">" outside quotes, or -1 when another "<" comes first (no tag may hold one). */
    private int tagEnd(int from) {
        char quote = 0;
        for (int index = from; index < text.length(); index++) {
            char character = text.charAt(index);
            if (character == '<') {
                return -1;
            }
            if (quote != 0) {
                quote = character == quote ? 0 : quote;
            } else if (character == '"' || character == '\'') {
                quote = character;
            } else if (character == '>') {
                return index;
            }
        }
        return -1;
    }

    private boolean isNameStart(int index) {
        return index < text.length()
            && (Character.isLetter(text.charAt(index)) || text.charAt(index) == '_' || text.charAt(index) == ':');
    }

    private String name(int from) {
        int end = from;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))
            && text.charAt(end) != '>' && text.charAt(end) != '/') {
            end++;
        }
        return text.substring(from, end);
    }

    private boolean aloneOnItsLine() {
        int index = position - 1;
        while (index >= 0 && text.charAt(index) != '\n') {
            if (!Character.isWhitespace(text.charAt(index))) {
                return false;
            }
            index--;
        }
        return true;
    }

    private void add(int first, int last) {
        if (last > first) {
            ranges.merge(first, last, Math::max);
        }
    }
}
