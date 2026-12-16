package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class FranceCtcPhiveValidationTest {
    private final FacturxService service = new FacturxService();

    @Test
    void malformedXmlStopsBeforeEitherPhiveLayer() {
        ValidationReport report = validate("<broken>", "broken.xml");

        assertTrue(report.hasFatalErrors());
        assertTrue(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.XML));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.PHIVE));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.FR_CTC));
    }

    @Test
    void ciiEn16931UsesDetectedComplianceVesidThenFranceCtcCiiVesid() {
        ValidationReport report = validate(cii("urn:cen.eu:en16931:2017"), "en16931.cii.xml");

        assertRoute(report, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "eu.cen.en16931:cii:");
        assertRoute(report, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:cii:");
        assertNoLegacyFranceCtcRuleSet(report);
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE && issue.blocking()), report.issues().toString());
    }

    @Test
    void extendedCiiUsesOneCompositeVesidSplitAcrossTwoLayers() {
        byte[] xml = cii("urn:france:ctc:extended-ctc-fr").getBytes(StandardCharsets.UTF_8);
        InvoiceSummary summary = service.summarize(xml);
        ValidationReport report = service.validateXml(xml, "extended.cii.xml", ValidationProfile.FRANCE_CTC);

        assertEquals("France CTC Extended CII", summary.profileName());
        assertTrue(summary.vesId().startsWith("fr.ctc:extended-cii:"), summary.vesId());
        assertRoute(report, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "fr.ctc:extended-cii:");
        assertRoute(report, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:extended-cii:");
        assertNoLegacyFranceCtcRuleSet(report);
    }

    @Test
    void ublInvoiceCreditNoteAndCdarSelectTheirOwnFranceRuleSets() {
        assertRoute(
            validate(ubl("Invoice", "urn:cen.eu:en16931:2017"), "invoice.ubl.xml"),
            ValidationLayer.FR_CTC,
            "FR-CTC-VESID",
            "fr.ctc:ubl-invoice:");
        assertRoute(
            validate(ubl("CreditNote", "urn:cen.eu:en16931:2017"), "credit-note.ubl.xml"),
            ValidationLayer.FR_CTC,
            "FR-CTC-VESID",
            "fr.ctc:ubl-creditnote:");

        String cdar = """
            <rsm:CrossDomainAcknowledgementAndResponse
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossDomainAcknowledgementAndResponse:100"/>
            """;
        ValidationReport cdarReport = validate(cdar, "response.cdar.xml");
        assertRoute(cdarReport, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "fr.ctc:cdar:");
        assertRoute(cdarReport, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:cdar:");
    }

    @Test
    void franceCiusUblInvoiceKeepsDddIdentityAndFallsBackOnlyForFranceValidation() {
        String customizationId =
            "urn:cen.eu:en16931:2017#compliant#urn:peppol:france:billing:cius:1.0";
        byte[] xml = ubl("Invoice", customizationId).getBytes(StandardCharsets.UTF_8);

        InvoiceSummary summary = service.summarize(xml);
        ValidationReport report = service.validateXml(
            xml, "france-cius.ubl.xml", ValidationProfile.FRANCE_CTC);

        assertTrue(summary.profileName().isBlank(), summary.profileName());
        assertTrue(summary.vesId().isBlank(), summary.vesId());
        assertRoute(report, ValidationLayer.PHIVE, "COMPLIANCE-VESID-FALLBACK", "France CIUS fallback");
        assertRoute(report, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "eu.cen.en16931:ubl:");
        assertNoLegacyFranceCtcRuleSet(report);
        assertRoute(report, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:ubl-invoice:");
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.code().equals("COMPLIANCE-VESID-NOT-REGISTERED")), report.issues().toString());
    }

    @Test
    void facturxProfilesUseTheDedicatedFranceCtcFacturxRuleSets() {
        ValidationReport en16931 = validate(
            cii("urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:en16931"), "en16931.fx.xml");
        assertRoute(en16931, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "fr.factur-x:en16931:");
        assertRoute(en16931, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:facturx-en16931:");
        assertNoLegacyFranceCtcRuleSet(en16931);

        ValidationReport basicWl = validate(
            cii("urn:factur-x.eu:1p0:basicwl"), "basicwl.fx.xml");
        assertRoute(basicWl, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "fr.factur-x:basicwl:");
        assertRoute(basicWl, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:facturx-basicwl:");
        assertNoLegacyFranceCtcRuleSet(basicWl);

        ValidationReport extended = validate(
            cii("urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:extended"), "extended.fx.xml");
        assertRoute(extended, ValidationLayer.PHIVE, "COMPLIANCE-VESID", "fr.ctc:facturx-extended:");
        assertRoute(extended, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:facturx-extended:");
        assertNoLegacyFranceCtcRuleSet(extended);

        ValidationReport basic = validate(
            cii("urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic"), "basic.fx.xml");
        assertRoute(basic, ValidationLayer.FR_CTC, "FR-CTC-VESID", "fr.ctc:cii:");
    }

    @Test
    void selectsTheLatestFranceRulesIndependentlyOfValidityDates() {
        assertEquals(
            "fr.ctc:cii:1.4-04",
            FacturxService.latestFranceCtcVesId("cii"));
    }

    private ValidationReport validate(String xml, String systemId) {
        return service.validateXml(
            xml.getBytes(StandardCharsets.UTF_8),
            systemId,
            ValidationProfile.FRANCE_CTC);
    }

    /** Only the latest France CTC release runs; an older one (such as 1.3.1) never adds a layer of its own. */
    private static void assertNoLegacyFranceCtcRuleSet(ValidationReport report) {
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.message().startsWith("fr.ctc:") && issue.message().endsWith(":1.3.1")),
            report.issues().toString());
        assertEquals(1, report.issues().stream().filter(issue -> issue.code().equals("FR-CTC-VESID")).count(),
            report.issues().toString());
    }

    private static void assertRoute(
        ValidationReport report,
        ValidationLayer layer,
        String code,
        String vesidPrefix) {

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == layer
                && issue.code().equals(code)
                && issue.message().startsWith(vesidPrefix)), report.issues().toString());
    }

    private static String cii(String guideline) {
        return """
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>%s</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """.formatted(guideline);
    }

    private static String ubl(String root, String customizationId) {
        return """
            <%1$s
                xmlns="urn:oasis:names:specification:ubl:schema:xsd:%1$s-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>%2$s</cbc:CustomizationID>
            </%1$s>
            """.formatted(root, customizationId);
    }
}
