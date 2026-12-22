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
        assertTrue(development.text().startsWith(Messages.text("this.is.a.development.build")));
        assertTrue(FacturxDesktopApp.isHttpsLink(UpdateCheck.RELEASE_PAGE));
        assertTrue(FacturxDesktopApp.isHttpsLink(UpdateCheck.STORE_PAGE));
    }

    @Test
    void namesANewSpecificationOnlyWhenItChanged() {
        String en16931 = "urn:cen.eu:en16931:2017";
        assertFalse(FacturxDesktopApp.facturxCopyText(en16931, en16931, List.of()).contains("BT-24"));
        String peppol = en16931 + "#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
        assertTrue(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains(Messages.text("pdf.names.format", "", "EN 16931", peppol).strip()));
        assertTrue(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains(peppol));
        assertFalse(FacturxDesktopApp.facturxCopyText(peppol, en16931, List.of()).contains(Messages.text("e.values.of.the.ubl.are.not.format", "").strip()));
        assertTrue(FacturxDesktopApp.facturxCopyText(en16931, en16931, List.of("CardAccount/NetworkID: VISA"))
            .contains(Messages.text("e.values.of.the.ubl.are.not.format", "• CardAccount/NetworkID: VISA")));
        assertTrue(FacturxDesktopApp.lostContentList(java.util.Collections.nCopies(9, "ID: 1")).endsWith("• " + Messages.text("and.more", 2)));
    }

    @Test
    void namesTheZugferdXRechnungProfile() {
        String peppol = "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
        String xrechnung = "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
        String text = FacturxDesktopApp.facturxCopyText(peppol, xrechnung, List.of(), true);
        assertTrue(text.contains(Messages.text("has.the.zugferd.profile.xrechnung.for.germany").strip()), text);
        assertTrue(text.contains(Messages.text("that.xml.meets.the.xrechnung.rules.the")), text);
        assertTrue(text.contains(Messages.text("pdf.names.format", "", "XRechnung 3.0", peppol).strip()), text);
        String kept = FacturxDesktopApp.facturxCopyText(xrechnung, xrechnung, List.of());
        assertTrue(kept.contains(Messages.text("has.the.zugferd.profile.xrechnung.for.germany").strip()) && !kept.contains("BT-24"), kept);
        assertFalse(FacturxDesktopApp.facturxCopyText(peppol, "urn:cen.eu:en16931:2017", List.of()).contains(Messages.text("has.the.zugferd.profile.xrechnung.for.germany").strip()));
    }
}
