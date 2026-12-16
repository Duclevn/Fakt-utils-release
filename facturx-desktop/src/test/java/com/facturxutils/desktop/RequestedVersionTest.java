package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.facturxutils.core.RuleSetVersions;
import java.util.List;
import org.junit.jupiter.api.Test;

class RequestedVersionTest {
    private static final List<String> VERSIONS = List.of("2026.11", "2026.5", "2025.11");
    private static final List<String> NAMES = List.of("Rules 2026.11", "Rules 2026.5", "Rules 2025.11");

    @Test
    void theDefaultVersionIsRequestedAsAuto() {
        RuleSetVersions versions = new RuleSetVersions("g:a", "2026.5", VERSIONS, NAMES, "2026.5");

        assertEquals("", ValidationScreen.requestedVersion(versions, "2026.5"));
    }

    @Test
    void theNewestVersionIsNamedWhenItIsNotTheDefault() {
        // Peppol BIS 3.1.0 (2026.11) is registered ahead of its validity date: Auto runs 2026.5.
        RuleSetVersions versions = new RuleSetVersions("g:a", "2026.5", VERSIONS, NAMES, "2026.5");

        assertEquals("2026.11", ValidationScreen.requestedVersion(versions, "2026.11"));
        assertEquals("2025.11", ValidationScreen.requestedVersion(versions, "2025.11"));
    }

    @Test
    void theNewestVersionIsAutoWhenItIsTheDefault() {
        RuleSetVersions versions = new RuleSetVersions("g:a", "2026.11", VERSIONS, NAMES);

        assertEquals("", ValidationScreen.requestedVersion(versions, "2026.11"));
        assertEquals("2026.5", ValidationScreen.requestedVersion(versions, "2026.5"));
    }
}
