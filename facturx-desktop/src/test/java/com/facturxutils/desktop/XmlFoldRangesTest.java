package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import org.junit.jupiter.api.Test;

class XmlFoldRangesTest {
    private static Map<Integer, Integer> ranges(String... lines) {
        return XmlFoldRanges.of(String.join("\n", lines));
    }

    @Test
    void anElementHidesItsLinesAndKeepsItsEndTag() {
        assertEquals(Map.of(1, 5, 2, 3), ranges(
            "<?xml version=\"1.0\"?>",
            "<Invoice>",
            "  <Party>",
            "    <ID>1</ID>",
            "  </Party>",
            "  <ID>2</ID>",
            "</Invoice>"));
    }

    @Test
    void startTagsCommentsAndTextOverSeveralLinesCollapseToo() {
        assertEquals(Map.of(0, 10, 3, 4, 5, 6, 7, 8, 9, 10), ranges(
            "<a:Invoice xmlns:a=\"x\"",
            "    b=\"a > b\"",
            "    c='/>'>",
            "  <Empty x=\"1\"",
            "    y=\"2\"/>",
            "  <!-- <not> a tag",
            "  -->",
            "  <Note><![CDATA[ </a:Invoice>",
            "  ]]></Note>",
            "  <Text>one",
            "    two</Text>",
            "</a:Invoice>"));
    }

    @Test
    void severalRangesOnOneLineCollapseToTheLongest() {
        assertEquals(Map.of(0, 2), ranges("<?xml?><A><B>", "  <C/>", "</B></A>"));
        assertEquals(Map.of(), ranges("<A><B>1</B></A>"));
        assertEquals(Map.of(), ranges(""));
    }

    @Test
    void anUnfinishedEditLeavesTheOtherRanges() {
        assertEquals(Map.of(0, 5, 1, 2), ranges(
            "<A>",
            "  <B>",
            "    <x y=\"",
            "  </B>",
            "  <unclosed>",
            "  </stray> < 5 <!-- open",
            "</A>"));
    }
}
