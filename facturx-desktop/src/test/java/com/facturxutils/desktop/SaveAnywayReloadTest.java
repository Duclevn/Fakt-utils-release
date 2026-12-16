package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;

import org.junit.jupiter.api.Test;

import com.facturxutils.core.FacturxService;
import com.facturxutils.core.PeppolService;

class SaveAnywayReloadTest {
    private static final byte[] MALFORMED =
        "<Invoice xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:Invoice-2\"><".getBytes(StandardCharsets.UTF_8);

    @Test
    void xmlSavedAnywayThatIsNotWellFormedFallsBackInsteadOfFailingTheSave() {
        FacturxService service = new FacturxService();
        PeppolService peppol = new PeppolService();

        // The steps of preparing a reopened document that parse the XML again.
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> service.analyzeXml(MALFORMED).toString(), () -> "unparsed"));
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> peppol.determineProcessIdentifier(MALFORMED), () -> "unparsed"));
        assertEquals("unparsed", FacturxDesktopApp.preparedOrUnparsed(
            () -> peppol.determineDocumentTypeIdentifier(MALFORMED), () -> "unparsed"));
    }

    @Test
    void aDocumentThatParsesIsPreparedAsUsual() {
        assertEquals("prepared", FacturxDesktopApp.preparedOrUnparsed(() -> "prepared", () -> "unparsed"));
    }
}
