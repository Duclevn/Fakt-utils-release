package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;

class ChangeLogTest {
    @Test
    void theNewestEntryIsTheVersionBeingBuilt() throws Exception {
        var version = Pattern.compile("<artifactId>facturx-utils-parent</artifactId>\\s*<version>([^<]+)</version>")
            .matcher(Files.readString(Path.of("pom.xml")));
        assertTrue(version.find());
        List<ChangeLog.Release> releases = ChangeLog.load();

        assertEquals(version.group(1), releases.getFirst().version());
        assertEquals("2.4.5", releases.getLast().version());
        for (ChangeLog.Release release : releases) {
            assertTrue(release.version().matches("\\d+\\.\\d+\\.\\d+"), release.version());
            assertFalse(release.changes().isEmpty(), release.version());
        }
    }

    @Test
    void readsVersionsAndTheirChanges() {
        assertEquals(List.of(
                new ChangeLog.Release("2.0.0", List.of(new ChangeLog.Change("One", "First: a :: b"),
                    new ChangeLog.Change("Two", "Second."))),
                new ChangeLog.Release("1.9.0", List.of(new ChangeLog.Change("Three", "Third.")))),
            ChangeLog.parse("2.0.0\r\nOne :: First: a :: b\r\nTwo :: Second.\r\n\r\n1.9.0\r\nThree :: Third.\r\n"));
        assertEquals(List.of(), ChangeLog.parse(""));
    }
}
