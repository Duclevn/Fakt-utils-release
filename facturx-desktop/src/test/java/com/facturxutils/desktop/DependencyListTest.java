package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class DependencyListTest {
    @Test
    void parsesTheDependencyPluginOutputSortedAndWithoutDuplicates() {
        List<DependencyList.Entry> entries = DependencyList.parse("""
            The following files have been resolved:
               org.openjfx:javafx-graphics:jar:win:25.0.5.1:compile
               org.apache.pdfbox:pdfbox:jar:3.0.7:compile -- module org.apache.pdfbox
               org.openjfx:javafx-graphics:jar:linux:25.0.5.1:compile
               com.helger.commons:ph-base:jar:12.5.1:compile -- module ph.base (auto)

            """);
        assertEquals(List.of(
            "com.helger.commons:ph-base:12.5.1",
            "org.apache.pdfbox:pdfbox:3.0.7",
            "org.openjfx:javafx-graphics:25.0.5.1"),
            entries.stream().map(DependencyList.Entry::coordinates).toList());
    }

    @Test
    void filtersCopiesAndCountsTheLibraries() {
        List<DependencyList.Entry> entries = DependencyList.parse(
            "a.b:one:jar:1.0:compile\na.b:two:jar:2.0:runtime\nc.d:three:jar:3.0:compile\n");
        assertEquals(2, entries.stream().filter(entry -> entry.matches("A.B")).count());
        assertTrue(entries.getLast().matches("three 3.0"));
        assertFalse(entries.getFirst().matches("three"));
        assertEquals("a.b:one:1.0\na.b:two:2.0\nc.d:three:3.0\n", DependencyList.copyText(entries));
        assertEquals("3 libraries", DependencyList.countText(3, 3));
        assertEquals("1 library", DependencyList.countText(1, 1));
        assertEquals("2 of 146 libraries", DependencyList.countText(2, 146));
    }

    @Test
    void theBuildProducesTheListAndItParses() {
        assertNotNull(DependencyList.class.getResource(DependencyList.RESOURCE),
            "the build writes the dependency list into the class path");
        List<DependencyList.Entry> entries = DependencyList.load();
        assertFalse(entries.isEmpty());
        assertTrue(entries.stream().anyMatch(entry -> entry.name().equals("javafx-graphics")), "JavaFX is listed");
        assertTrue(entries.stream().anyMatch(entry -> entry.name().equals("pdfbox")));
        assertTrue(entries.stream().noneMatch(entry -> entry.group().equals("com.facturxutils")),
            "this project's own modules are not libraries");
        assertEquals(entries.size(), entries.stream().map(DependencyList.Entry::coordinates).distinct().count());
    }
}
