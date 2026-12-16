package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class RuleSetVersionsTest {
    private static final List<String> VERSIONS = List.of("2026.11", "2026.5", "2025.11");
    private static final List<String> NAMES = List.of("Rules 2026.11", "Rules 2026.5", "Rules 2025.11");

    private static RuleSetVersions roundTrip(RuleSetVersions versions) {
        ValidationReport report = new ValidationReport();
        versions.addTo(report, "x.xml");
        return RuleSetVersions.of(report).orElseThrow();
    }

    @Test
    void theNewestVersionIsTheDefaultWhenNoneIsNamed() {
        RuleSetVersions versions = roundTrip(new RuleSetVersions("g:a", "2026.11", VERSIONS, NAMES));

        assertEquals("2026.11", versions.defaultVersion());
        assertTrue(versions.defaultUsed());
        assertTrue(versions.latestUsed());
    }

    @Test
    void aNewestReleaseThatIsNotYetInForceIsNotTheDefault() {
        RuleSetVersions versions = roundTrip(new RuleSetVersions("g:a", "2026.5", VERSIONS, NAMES, "2026.5"));

        assertEquals("2026.5", versions.defaultVersion());
        assertTrue(versions.defaultUsed());
        assertFalse(versions.latestUsed());
        assertFalse(versions.olderThanDefault());
    }

    @Test
    void aChosenVersionIsOlderOrNewerThanTheDefault() {
        RuleSetVersions older = roundTrip(new RuleSetVersions("g:a", "2025.11", VERSIONS, NAMES, "2026.5"));
        RuleSetVersions newer = roundTrip(new RuleSetVersions("g:a", "2026.11", VERSIONS, NAMES, "2026.5"));

        assertFalse(older.defaultUsed());
        assertTrue(older.olderThanDefault());
        assertFalse(newer.defaultUsed());
        assertFalse(newer.olderThanDefault());
        assertEquals("2026.5", older.defaultVersion());
    }

    @Test
    void aDefaultThatIsNotRegisteredCountsAsTheNewest() {
        assertEquals("2026.11", new RuleSetVersions("g:a", "2026.5", VERSIONS, NAMES, "1999.1").defaultVersion());
    }
}
