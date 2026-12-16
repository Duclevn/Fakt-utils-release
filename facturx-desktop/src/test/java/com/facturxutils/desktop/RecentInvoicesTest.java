package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.prefs.Preferences;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class RecentInvoicesTest {
    private final Preferences prefs = Preferences.userRoot().node("peppol-utils-test-" + UUID.randomUUID());
    private final RecentInvoices recent = new RecentInvoices(prefs);

    @AfterEach
    void cleanup() throws Exception {
        prefs.removeNode();
    }

    @Test
    void latestUseWinsAndOnlyThreePathsSurviveRestart() throws Exception {
        prefs.put("recent-invoice-7", Path.of("former.xml").toAbsolutePath().toString());
        for (int i = 0; i < 10; i++) {
            recent.remember(Path.of(i + ".xml"));
        }
        recent.remember(Path.of("unused", "..", "5.xml"));
        assertEquals(List.of("5.xml", "9.xml", "8.xml"),
            recent.paths().stream().map(path -> path.getFileName().toString()).toList());
        assertEquals(recent.paths(), new RecentInvoices(prefs).paths());
        assertEquals(3, prefs.keys().length);
    }

    @Test
    void equalPathsFollowPlatformCaseRules() {
        Path upper = Path.of("INVOICE.xml");
        Path lower = Path.of("invoice.xml");
        recent.remember(upper);
        recent.remember(lower);
        assertEquals(java.io.File.separatorChar == '\\' ? 1 : 2, recent.paths().size());
        assertEquals(lower.toAbsolutePath().toString(), recent.paths().getFirst().toString());
    }

    @Test
    void removalAndClearPersistWithoutChangingOtherPreferences() {
        prefs.put("unrelated", "keep");
        recent.remember(Path.of("one.xml"));
        recent.remember(Path.of("two.xml"));
        recent.remove(Path.of("one.xml"));
        assertEquals(List.of(Path.of("two.xml").toAbsolutePath()), new RecentInvoices(prefs).paths());
        recent.clear();
        assertTrue(new RecentInvoices(prefs).paths().isEmpty());
        assertEquals("keep", prefs.get("unrelated", null));
    }

    @Test
    void unicodeAndSeparatorsInFileNamesRoundTrip() {
        Path odd = Path.of("Hà Nội", "A & B; [édition] = 10% #1's invoice.xml").toAbsolutePath();
        recent.remember(odd);
        assertEquals(List.of(odd), new RecentInvoices(prefs).paths());
    }

    @Test
    void veryLongPathsAreNeverTruncatedOrAllowedToBreakASave() {
        Path root = Path.of("invoices").toAbsolutePath();
        Path nearLimit = root.resolve("a".repeat(Preferences.MAX_VALUE_LENGTH - root.toString().length() - 5) + ".xml");
        recent.remember(nearLimit);
        Path overLimit = nearLimit.resolveSibling(nearLimit.getFileName() + "x");
        recent.remember(overLimit);
        assertEquals(List.of(overLimit, nearLimit), recent.paths());
        assertEquals(List.of(nearLimit), new RecentInvoices(prefs).paths());
    }
}
