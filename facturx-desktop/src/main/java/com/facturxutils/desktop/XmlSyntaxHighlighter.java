package com.facturxutils.desktop;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.IntPredicate;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.model.PlainTextChange;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;

/**
 * Lightweight regex-based XML syntax highlighting for the RichTextFX editors.
 * Documents above {@link #MAX_HIGHLIGHTED_XML_CHARACTERS} stay unhighlighted so
 * very large invoices remain responsive.
 */
final class XmlSyntaxHighlighter {
    static final int MAX_HIGHLIGHTED_XML_CHARACTERS = 1_000_000;
    private static final Pattern XML_TOKEN_PATTERN = Pattern.compile(
        "<!--.*?-->|<!\\[CDATA\\[.*?\\]\\]>|<\\?.*?\\?>|</?[^<>]+?>",
        Pattern.DOTALL);
    private static final Pattern XML_TAG_PART_PATTERN = Pattern.compile(
        "</?|/?>|=|\"[^\"]*\"|'[^']*'|[A-Za-z_][\\w.-]*(?::[A-Za-z_][\\w.-]*)?");

    private XmlSyntaxHighlighter() {
    }

    /**
     * Computes spans off the JavaFX thread, for a newly loaded document or a
     * debounced editor refresh. Returns {@code null} for empty text, where no
     * spans need to be applied.
     */
    static StyleSpans<Collection<String>> refreshSpans(String text) {
        return text.isEmpty()
            ? null
            : text.length() > MAX_HIGHLIGHTED_XML_CHARACTERS
                ? unhighlighted(text.length())
                : compute(text);
    }

    /** Characters {@code [start, end)} whose styles change. */
    record Range(int start, int end) {
    }

    /** One editor's changes since the last applied result, in current document coordinates. */
    static final class Edits {
        private int start;
        private int end;
        private boolean full = true;

        void changed(PlainTextChange change) {
            int position = change.getPosition();
            String inserted = change.getInserted();
            String removed = change.getRemoved();
            // Never infer lexical state across markup changes, undo of a paste, or the size threshold.
            if (full || hasDelimiter(inserted) || hasDelimiter(removed)) {
                full = true;
                return;
            }
            start = Math.min(start, position);
            end = Math.max(position + inserted.length(), end + inserted.length() - removed.length());
        }

        private static boolean hasDelimiter(String text) {
            return text.indexOf('<') >= 0 || text.indexOf('>') >= 0;
        }

        Range pending() {
            return full || start > end ? null : new Range(start, end);
        }

        void applied(boolean incremental) {
            full = !incremental;
            start = Integer.MAX_VALUE;
            end = 0;
        }
    }

    record Highlight(int offset, StyleSpans<Collection<String>> spans, boolean incremental) {
    }

    /** On the worker, rescan a complete value or tag, including whitespace whose style can change.
     * A comment, CDATA or processing instruction can contain delimiters. Use the full lexer then. */
    static Highlight highlight(String text, Range edit) {
        int declarationEnd = text.startsWith("<?") ? text.indexOf("?>") : -2;
        boolean simple = !text.isEmpty() && text.length() <= MAX_HIGHLIGHTED_XML_CHARACTERS
            && declarationEnd != -1 && text.indexOf("<!") < 0 && text.indexOf("<?", 1) < 0
            && text.indexOf("<>") < 0;
        if (simple && edit != null && edit.start() >= declarationEnd + 2) {
            int left = Math.max(text.lastIndexOf('<', edit.start() - 1), text.lastIndexOf('>', edit.start() - 1));
            int open = text.indexOf('<', edit.start());
            int close = text.indexOf('>', edit.start());
            if (left >= 0 && text.charAt(left) == '>' && open >= edit.end() && (close < 0 || open < close)) {
                return part(text, left + 1, open);
            }
            if (left >= 0 && text.charAt(left) == '<' && close >= edit.end() && (open < 0 || close < open)) {
                return part(text, left, close + 1);
            }
        }
        return new Highlight(0, refreshSpans(text), simple);
    }

    private static Highlight part(String text, int start, int end) {
        return new Highlight(start, refreshSpans(text.substring(start, end)), true);
    }

    /** Called on the JavaFX thread only if no edit superseded the snapshot. */
    static void apply(CodeArea editor, Edits edits, Highlight result) {
        int offset = result.offset();
        var spans = result.spans();
        if (spans != null) {
            int end = offset + spans.length();
            var current = editor.getStyleSpans(offset, end);
            String text = offset == 0 && end == editor.getLength() ? editor.getText() : editor.getText(offset, end);
            Range changed = changedRange(current, spans, index -> text.charAt(index) == '\n');
            if (changed != null) {
                editor.setStyleSpans(offset + changed.start(), spans.subView(changed.start(), changed.end()));
            }
        }
        edits.applied(result.incremental());
    }

    /**
     * The smallest range outside which {@code current} and {@code next} style
     * every character alike, or {@code null} when they agree everywhere. A
     * line break never counts as a difference: the editor reports the style
     * of its paragraph's last character for it, not the one it was given.
     */
    static Range changedRange(StyleSpans<Collection<String>> current,
        StyleSpans<Collection<String>> next, IntPredicate lineBreakAt) {
        int length = next.length();
        if (current.length() != length) {
            return new Range(0, length);
        }
        int prefix = commonRun(new SpanCursor(current, false), new SpanCursor(next, false),
            length, lineBreakAt);
        if (prefix == length) {
            return null;
        }
        int suffix = commonRun(new SpanCursor(current, true), new SpanCursor(next, true),
            length - prefix, matched -> lineBreakAt.test(length - 1 - matched));
        return new Range(prefix, length - suffix);
    }

    /** How many characters, up to {@code limit}, both cursors style alike before they differ. */
    private static int commonRun(SpanCursor first, SpanCursor second, int limit, IntPredicate lineBreakAfter) {
        int matched = 0;
        while (matched < limit && first.hasCharacter() && second.hasCharacter()) {
            int run = Math.min(Math.min(first.remaining, second.remaining), limit - matched);
            if (!first.style().equals(second.style())) {
                if (!lineBreakAfter.test(matched)) {
                    break;
                }
                run = 1;
            }
            first.remaining -= run;
            second.remaining -= run;
            matched += run;
        }
        return matched;
    }

    /** Walks the characters of a span list from either end, skipping empty spans. */
    private static final class SpanCursor {
        private final StyleSpans<Collection<String>> spans;
        private final int step;
        private int index;
        private int remaining;

        private SpanCursor(StyleSpans<Collection<String>> spans, boolean fromEnd) {
            this.spans = spans;
            this.step = fromEnd ? -1 : 1;
            this.index = fromEnd ? spans.getSpanCount() : -1;
        }

        private boolean hasCharacter() {
            while (remaining == 0) {
                index += step;
                if (index < 0 || index >= spans.getSpanCount()) {
                    return false;
                }
                remaining = spans.getStyleSpan(index).getLength();
            }
            return true;
        }

        private Collection<String> style() {
            return spans.getStyleSpan(index).getStyle();
        }
    }

    static StyleSpans<Collection<String>> compute(String text) {
        Matcher matcher = XML_TOKEN_PATTERN.matcher(text);
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        int lastEnd = 0;
        while (matcher.find()) {
            addXmlValueSpan(spans, text, lastEnd, matcher.start());
            appendXmlTokenHighlighting(spans, matcher.group());
            lastEnd = matcher.end();
        }
        addXmlValueSpan(spans, text, lastEnd, text.length());
        return spans.create();
    }

    private static StyleSpans<Collection<String>> unhighlighted(int length) {
        StyleSpansBuilder<Collection<String>> spans = new StyleSpansBuilder<>();
        spans.add(Collections.emptyList(), length);
        return spans.create();
    }

    private static void addXmlValueSpan(
        StyleSpansBuilder<Collection<String>> spans, String text, int start, int end) {
        if (end <= start) {
            return;
        }
        Collection<String> style = text.substring(start, end).isBlank()
            ? Collections.emptyList()
            : List.of("xml-value");
        addSpan(spans, style, end - start);
    }

    private static void appendXmlTokenHighlighting(StyleSpansBuilder<Collection<String>> spans, String token) {
        if (token.startsWith("<!--")) {
            spans.add(List.of("xml-comment"), token.length());
        } else if (token.startsWith("<![CDATA[")) {
            spans.add(List.of("xml-cdata"), token.length());
        } else if (token.startsWith("<?")) {
            spans.add(List.of("xml-processing"), token.length());
        } else {
            appendXmlTagHighlighting(spans, token);
        }
    }

    private static void appendXmlTagHighlighting(StyleSpansBuilder<Collection<String>> spans, String tag) {
        Matcher matcher = XML_TAG_PART_PATTERN.matcher(tag);
        int lastEnd = 0;
        boolean elementName = true;
        while (matcher.find()) {
            addSpan(spans, Collections.emptyList(), matcher.start() - lastEnd);
            String part = matcher.group();
            addTagPart(spans, part, xmlStyleForTagPart(part, elementName));
            if (elementName && isXmlName(part)) {
                elementName = false;
            }
            lastEnd = matcher.end();
        }
        addSpan(spans, Collections.emptyList(), tag.length() - lastEnd);
    }

    /**
     * An element or attribute name keeps its style for the local name; a namespace prefix and its
     * colon ({@code ram:}) get {@code xml-prefix}, so the prefix can be quieter than the name.
     */
    private static void addTagPart(StyleSpansBuilder<Collection<String>> spans, String part,
        Collection<String> style) {
        int colon = part.indexOf(':');
        boolean name = style.contains("xml-element") || style.contains("xml-attribute");
        if (!name || colon <= 0) {
            spans.add(style, part.length());
            return;
        }
        spans.add(List.of("xml-prefix"), colon + 1);
        spans.add(style, part.length() - colon - 1);
    }

    private static void addSpan(StyleSpansBuilder<Collection<String>> spans, Collection<String> style, int length) {
        if (length > 0) {
            spans.add(style, length);
        }
    }

    private static Collection<String> xmlStyleForTagPart(String part, boolean elementName) {
        if (part.charAt(0) == '<' || part.charAt(part.length() - 1) == '>') {
            return List.of("xml-bracket");
        }
        if (part.equals("=")) {
            return List.of("xml-equals");
        }
        if (part.charAt(0) == '"' || part.charAt(0) == '\'') {
            return List.of("xml-attribute-value");
        }
        return elementName ? List.of("xml-element") : List.of("xml-attribute");
    }

    private static boolean isXmlName(String part) {
        return !part.isEmpty() && (Character.isLetter(part.charAt(0)) || part.charAt(0) == '_');
    }
}
