package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class ExternalLinkTest {
    @Test
    void onlyAbsoluteHttpsLinksOpen() {
        assertTrue(FacturxDesktopApp.isHttpsLink("https://github.com/Duclevn/Fakt-utils-release/issues"));
        assertTrue(FacturxDesktopApp.isHttpsLink("HTTPS://docs.peppol.eu/edelivery/"));
    }

    @Test
    void otherSchemesAndMalformedLinksAreRefused() {
        assertFalse(FacturxDesktopApp.isHttpsLink(null));
        assertFalse(FacturxDesktopApp.isHttpsLink(""));
        assertFalse(FacturxDesktopApp.isHttpsLink("http://example.com/"));
        assertFalse(FacturxDesktopApp.isHttpsLink("file:///C:/Windows/System32/calc.exe"));
        assertFalse(FacturxDesktopApp.isHttpsLink("ms-msdt:/id PCWDiagnostic"));
        assertFalse(FacturxDesktopApp.isHttpsLink("https:///no-host"));
        assertFalse(FacturxDesktopApp.isHttpsLink("example.com/relative"));
        assertFalse(FacturxDesktopApp.isHttpsLink("https://bad host/"));
    }
}
