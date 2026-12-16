package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FranceFluxPhiveValidationTest {
    private final FacturxService service = new FacturxService();

    @Test
    void routesFlux1CiiBaseToTheRegisteredPhiveVesid() {
        ValidationReport report = service.validateXml(flux1Cii("Base"), "flux1.xml");

        assertVesid(report, "fr.ctc.flux1:cii-demarrage:1.2");
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().equals("VESID-NOT-REGISTERED")),
            report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.FR_CTC));
    }

    @Test
    void routesFlux1UblFullToTheRegisteredPhiveVesid() {
        ValidationReport report = service.validateXml(flux1Ubl("Full"), "flux1.xml", ValidationProfile.FRANCE_CTC);

        assertVesid(report, "fr.ctc.flux1:ubl-invoice-cible:1.2");
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().equals("VESID-NOT-REGISTERED")),
            report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.FR_CTC));
    }

    @Test
    void routesNamespaceLessFlux10ReportAndCanOpenIt(@TempDir Path temporaryDirectory) throws Exception {
        byte[] xml = ("<Report><ReportDocument>"
            + "<Id>TX-1</Id>"
            + "<IssueDateTime><DateTimeString>2026-01-01T00:00:00Z</DateTimeString></IssueDateTime>"
            + "<TypeCode>10</TypeCode>"
            + "<Sender><Id schemeId=\"0002\">SENDER</Id><Name>Sender</Name><RoleCode>EMITTER</RoleCode></Sender>"
            + "<Issuer><Id schemeId=\"0002\">ISSUER</Id><Name>Issuer</Name><RoleCode>DECLARANT</RoleCode></Issuer>"
            + "</ReportDocument></Report>")
            .getBytes(StandardCharsets.UTF_8);
        ValidationReport report = service.validateXml(xml, "flux10.xml");

        assertVesid(report, "fr.ctc.flux10:report:1.2");
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE
                && issue.artefact().contains("PPF_Flux10_v1_2.xslt")), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().equals("VESID-NOT-REGISTERED")));

        Path input = temporaryDirectory.resolve("flux10.xml");
        Files.write(input, xml);
        FacturxDocument document = service.open(input);
        assertEquals("fr.ctc.flux10:report:1.2", document.summary().vesId());
        assertFalse(document.validationReport().issues().stream()
            .anyMatch(issue -> issue.code().equals("VESID-NOT-DETERMINED")));
    }

    private static void assertVesid(ValidationReport report, String expected) {
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && issue.code().equals("VESID")
                && expected.equals(issue.message())), report.issues().toString());
    }

    private static byte[] flux1Cii(String trajectory) {
        return ("""
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn.cpro.gouv.fr:1p0:einvoicingextract#%s</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
            </rsm:CrossIndustryInvoice>
            """).formatted(trajectory).getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] flux1Ubl(String trajectory) {
        return ("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn.cpro.gouv.fr:1p0:einvoicingextract#%s</cbc:CustomizationID>
            </Invoice>
            """).formatted(trajectory).getBytes(StandardCharsets.UTF_8);
    }
}
