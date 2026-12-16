package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.function.IntPredicate;
import org.fxmisc.richtext.model.StyleSpans;
import org.fxmisc.richtext.model.StyleSpansBuilder;
import org.junit.jupiter.api.Test;

class XmlSyntaxHighlighterTest {
    private static final Collection<String> NONE = Collections.emptyList();
    private static final Collection<String> VALUE = List.of("xml-value");
    private static final Collection<String> ELEMENT = List.of("xml-element");

    @Test
    void aSmallEditInALargeInvoiceOnlyColoursOneValue() {
        String before = "<?xml version='1.0'?><Invoice>" + "<ID>123</ID>\n".repeat(40_000);
        String xml = before + "<Name>Company</Name></Invoice>";
        int at = before.length() + 7;
        var result = XmlSyntaxHighlighter.highlight(xml, new XmlSyntaxHighlighter.Range(at, at + 1));
        assertEquals(at - 1, result.offset());
        assertEquals(7, result.spans().length());
        assertEquals(VALUE, result.spans().getStyleSpan(0).getStyle());
    }

    @Test
    void aLargePasteOrSpecialMarkupUsesTheWholeDocument() {
        for (String xml : List.of("<a><!-- <id>1</id> --></a>", "<a><![CDATA[<id>1</id>]]></a>",
            "<a><?more <id>1</id> ?></a>", "<a><id>1</id>" + "x".repeat(1_000_001) + "</a>")) {
            int at = xml.indexOf('1');
            var result = XmlSyntaxHighlighter.highlight(xml, new XmlSyntaxHighlighter.Range(at, at + 1));
            assertEquals(0, result.offset());
            assertEquals(xml.length(), result.spans().length());
            org.junit.jupiter.api.Assertions.assertFalse(result.incremental());
        }
    }

    @Test
    void identicalStylesNeedNoRestyling() {
        String text = "<a>1</a>\n<b>2</b>";
        StyleSpans<Collection<String>> spans = XmlSyntaxHighlighter.compute(text);

        assertNull(XmlSyntaxHighlighter.changedRange(spans, XmlSyntaxHighlighter.compute(text), lineBreaks(text)));
    }

    @Test
    void restylesOnlyTheCharactersBetweenTheFirstAndLastDifference() {
        StyleSpans<Collection<String>> current = spans(NONE, 4, VALUE, 3, NONE, 5);
        StyleSpans<Collection<String>> next = spans(NONE, 4, ELEMENT, 2, VALUE, 1, NONE, 5);

        assertEquals(new XmlSyntaxHighlighter.Range(4, 6),
            XmlSyntaxHighlighter.changedRange(current, next, index -> false));
    }

    @Test
    void comparesCharactersRegardlessOfHowTheSpansAreSplit() {
        StyleSpans<Collection<String>> current = spans(VALUE, 2, VALUE, 3, NONE, 1);
        StyleSpans<Collection<String>> next = spans(VALUE, 5, NONE, 1);

        assertNull(XmlSyntaxHighlighter.changedRange(current, next, index -> false));
    }

    @Test
    void ignoresTheStyleTheEditorReportsForLineBreaks() {
        // The editor gives a line break its paragraph's last style ("xml-element"
        // here); the computed spans gave it none. That is not a change.
        String text = "ab\ncd";
        StyleSpans<Collection<String>> current = spans(ELEMENT, 3, VALUE, 2);
        StyleSpans<Collection<String>> next = spans(ELEMENT, 2, NONE, 1, VALUE, 2);

        assertNull(XmlSyntaxHighlighter.changedRange(current, next, lineBreaks(text)));
    }

    @Test
    void aDifferentLengthRestylesEverything() {
        StyleSpans<Collection<String>> current = spans(NONE, 3);
        StyleSpans<Collection<String>> next = spans(NONE, 5);

        assertEquals(new XmlSyntaxHighlighter.Range(0, 5),
            XmlSyntaxHighlighter.changedRange(current, next, index -> false));
    }

    @Test
    void aChangeAtTheEndKeepsTheUnchangedPrefix() {
        StyleSpans<Collection<String>> current = spans(VALUE, 6, NONE, 2);
        StyleSpans<Collection<String>> next = spans(VALUE, 6, ELEMENT, 2);

        assertEquals(new XmlSyntaxHighlighter.Range(6, 8),
            XmlSyntaxHighlighter.changedRange(current, next, index -> false));
    }

    @Test
    void aNamespacePrefixAndItsColonGetTheirOwnStyle() {
        String text = "<ram:Name xsi:type=\"x\" id=\"1\">v</ram:Name>";

        assertEquals(List.of(
            "<|xml-bracket", "ram:|xml-prefix", "Name|xml-element", " |",
            "xsi:|xml-prefix", "type|xml-attribute", "=|xml-equals", "\"x\"|xml-attribute-value", " |",
            "id|xml-attribute", "=|xml-equals", "\"1\"|xml-attribute-value", ">|xml-bracket",
            "v|xml-value",
            "</|xml-bracket", "ram:|xml-prefix", "Name|xml-element", ">|xml-bracket"),
            describe(text, XmlSyntaxHighlighter.compute(text)));
    }

    @Test
    void anUnprefixedNameHasNoPrefixSpan() {
        String text = "<Invoice xmlns:cbc=\"u\"/>";

        assertEquals(List.of(
            "<|xml-bracket", "Invoice|xml-element", " |",
            "xmlns:|xml-prefix", "cbc|xml-attribute", "=|xml-equals", "\"u\"|xml-attribute-value",
            "/>|xml-bracket"),
            describe(text, XmlSyntaxHighlighter.compute(text)));
    }

    /** Each span as {@code text|style}, the style empty for an unstyled span. */
    private static List<String> describe(String text, StyleSpans<Collection<String>> spans) {
        List<String> described = new java.util.ArrayList<>();
        int start = 0;
        for (var span : spans) {
            String style = span.getStyle().isEmpty() ? "" : span.getStyle().iterator().next();
            described.add(text.substring(start, start + span.getLength()) + "|" + style);
            start += span.getLength();
        }
        return described;
    }

    private static IntPredicate lineBreaks(String text) {
        return index -> text.charAt(index) == '\n';
    }

    @SuppressWarnings("unchecked")
    private static StyleSpans<Collection<String>> spans(Object... styleAndLength) {
        StyleSpansBuilder<Collection<String>> builder = new StyleSpansBuilder<>();
        for (int index = 0; index < styleAndLength.length; index += 2) {
            builder.add((Collection<String>) styleAndLength[index], (Integer) styleAndLength[index + 1]);
        }
        return builder.create();
    }
}
