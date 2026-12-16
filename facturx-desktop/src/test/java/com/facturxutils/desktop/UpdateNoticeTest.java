package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.desktop.worker.UpdateCheck;
import java.util.List;
import org.junit.jupiter.api.Test;

class UpdateNoticeTest {
    @Test
    void offersAPageOnlyForANewerRelease() {
        assertNull(UpdateNotice.of("2.3.0", "2.3.0", false).page());
        assertNull(UpdateNotice.of("2.3.0", "2.4.0", true).page());
        assertEquals(UpdateCheck.RELEASE_PAGE, UpdateNotice.of("2.3.1", "2.3.0", false).page());
        assertEquals(UpdateCheck.STORE_PAGE, UpdateNotice.of("2.3.1", "2.3.0", true).page());
        UpdateNotice development = UpdateNotice.of("2.3.1", "development build", false);
        assertEquals(UpdateCheck.RELEASE_PAGE, development.page());
        assertTrue(development.text().startsWith("This is a development build."));
        assertTrue(FacturxDesktopApp.isHttpsLink(UpdateCheck.RELEASE_PAGE));
        assertTrue(FacturxDesktopApp.isHttpsLink(UpdateCheck.STORE_PAGE));
    }

    @Test
    void namesANewSpecificationOnlyWhenItChanged() {
        String en16931 = "urn:cen.eu:en16931:2017";
        assertFalse(FacturxDesktopApp.facturxCopyText(en16931, en16931, List.of()).contains("BT-24"));
        String peppol = en16931 + "#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
        assertTrue(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains("names EN 16931 as its specification"));
        assertTrue(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains(peppol));
        assertFalse(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains("not in the PDF"));
        assertTrue(FacturxDesktopApp.facturxCopyText(en16931, en16931, List.of("CardAccount/NetworkID: VISA"))
            .contains("not in the PDF:\n\n• CardAccount/NetworkID: VISA"));
        assertTrue(FacturxDesktopApp.lostContentList(java.util.Collections.nCopies(9, "ID: 1")).endsWith("• and 2 more"));
    }

    @Test
    void namesTheZugferdXRechnungProfile() {
        String peppol = "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
        String xrechnung = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
        String text = FacturxDesktopApp.facturxCopyText(peppol, xrechnung, List.of(), true);
        assertTrue(text.contains("ZUGFeRD profile XRECHNUNG"), text);
        assertTrue(text.contains("meets the XRechnung rules"), text);
        assertTrue(text.contains("names XRechnung 3.0 as its specification (BT-24)"), text);
        String kept = FacturxDesktopApp.facturxCopyText(xrechnung, xrechnung, List.of());
        assertTrue(kept.contains("ZUGFeRD profile XRECHNUNG") && !kept.contains("BT-24"), kept);
        assertFalse(FacturxDesktopApp.facturxCopyText(peppol, "urn:cen.eu:en16931:2017", List.of()).contains("XRECHNUNG"));
    }
}
