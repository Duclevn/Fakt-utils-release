package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import com.facturxutils.core.FacturxService;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class GeneratedConversionTest {
    @Test
    void conversionFollowsTheAnalyzedEditorContentsInBothDirections() {
        FacturxService service = new FacturxService();
        String cii = "<CrossIndustryInvoice xmlns='urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100'/>";
        String ubl = "<Invoice xmlns='urn:oasis:names:specification:ubl:schema:xsd:Invoice-2'/>";
        assertEquals("CII", FacturxDesktopApp.conversionSyntax(service.analyzeXml(cii.getBytes(StandardCharsets.UTF_8))));
        assertEquals("UBL", FacturxDesktopApp.conversionSyntax(service.analyzeXml(ubl.getBytes(StandardCharsets.UTF_8))));
        assertNull(FacturxDesktopApp.conversionSyntax(service.analyzeXml("<other/>".getBytes(StandardCharsets.UTF_8))));
        assertNull(FacturxDesktopApp.conversionSyntax(null));
    }
}
