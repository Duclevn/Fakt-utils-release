package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.internal.VesRegistries;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** The Dutch, Romanian, Croatian and Serbian rule sets: which one an invoice gets, and in which versions. */
class NationalRuleSetTest {
    private static final String CIUS = "urn:cen.eu:en16931:2017#compliant#";
    private static final String NETHERLANDS = CIUS + "urn:fdc:nen.nl:nlcius:v1.0";
    private static final String ROMANIA = CIUS + "urn:efactura.mfinante.ro:CIUS-RO:1.0.1";
    private static final String CROATIA = CIUS + "urn:mfin.gov.hr:cius-2025:1.0#conformant#urn:mfin.gov.hr:ext-2025:1.0";
    private static final String SERBIA = CIUS + "urn:mfin.gov.rs:srbdt:2022";

    private final FacturxService service = new FacturxService();
    private String dateBefore;

    @BeforeEach
    void fixTheDay() {
        dateBefore = System.getProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
        on("2026-12-27");
    }

    @AfterEach
    void restoreTheDay() {
        if (dateBefore == null) {
            System.clearProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
        } else {
            on(dateBefore);
        }
    }

    private static void on(String day) {
        System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, day);
    }

    @Test
    void offersTheComingTheCurrentAndThePreviousVersion() throws Exception {
        assertVersions(NETHERLANDS, "org.simplerinvoicing:invoice", "2.0.3-13", List.of("2.0.3-14", "2.0.3-13", "2.0.3-12"));
        assertVersions(ROMANIA, "ro.gov.mfinante.cius-ro:ubl-invoice", "1.0.9", List.of("1.0.9", "1.0.8"));
        assertVersions(CROATIA, "hr.gov.porezna.eracun:ubl-invoice", "1.0.4", List.of("1.0.4", "1.0.3"));
        assertVersions(SERBIA, "rs.gov.mfin.srbdt:ubl-invoice", "1", List.of("1"));
        assertVersions(SERBIA + "#conformant#urn:mfin.gov.rs:srbdtext:2022", "rs.gov.mfin.srbdt:ubl-invoice", "1", List.of("1"));
    }

    @Test
    void theDutchReleaseOf2027BecomesTheDefaultOnItsFirstDay() throws Exception {
        on("2027-02-21");
        assertEquals("2.0.3-13", versions(ubl(NETHERLANDS)).usedVersion());
        on("2027-02-22");
        assertVersions(NETHERLANDS, "org.simplerinvoicing:invoice", "2.0.3-14", List.of("2.0.3-14", "2.0.3-13"));
    }

    private void assertVersions(String specification, String ruleSet, String used, List<String> offered) throws Exception {
        RuleSetVersions versions = versions(ubl(specification));
        assertEquals(ruleSet, versions.ruleSet());
        assertEquals(used, versions.usedVersion());
        assertEquals(used, versions.defaultVersion());
        assertEquals(offered, versions.versions());
    }

    private RuleSetVersions versions(byte[] xml) {
        ValidationReport report = service.validateXml(xml, "invoice.xml");
        assertFalse(report.issues().stream().anyMatch(ValidationIssue::fatal), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.code().equals(ValidationIssue.BASE_RULES_ONLY_CODE)), report.issues().toString());
        return RuleSetVersions.of(report).orElseThrow();
    }

    @Test
    void everyOfferedVersionRuns() throws Exception {
        for (String specification : List.of(NETHERLANDS, ROMANIA, CROATIA, SERBIA)) {
            byte[] invoice = ubl(specification);
            for (String version : versions(invoice).versions()) {
                ValidationReport report = service.validateXml(invoice, "invoice.xml", ValidationProfile.DEFAULT, version);
                assertFalse(report.issues().stream().anyMatch(ValidationIssue::fatal), report.issues().toString());
                assertEquals(version, RuleSetVersions.of(report).orElseThrow().usedVersion());
            }
        }
    }

    @Test
    void reportsBrokenNationalRules() throws Exception {
        // The Dutch rules are for Dutch sellers only.
        assertFinding(NETHERLANDS, "BR-NL-", "<cbc:IdentificationCode>NL</cbc:IdentificationCode>");
        assertFinding(ROMANIA, "BR-RO-");
        assertFinding(CROATIA, "HR-");
        assertFinding(SERBIA, "RSR-");
    }

    private void assertFinding(String specification, String prefix) throws Exception {
        assertFinding(specification, prefix, "$0");
    }

    /** The test invoice of a German seller breaks rules of the country; {@code sellerCountry} replaces the seller's. */
    private void assertFinding(String specification, String prefix, String sellerCountry) throws Exception {
        String invoice = new String(ubl(specification), StandardCharsets.UTF_8)
            .replaceFirst("<cbc:IdentificationCode>[^<]*</cbc:IdentificationCode>", sellerCountry);
        ValidationReport report = service.validateXml(invoice.getBytes(StandardCharsets.UTF_8), "invoice.xml");
        assertTrue(report.issues().stream().anyMatch(issue -> issue.blocking() && issue.code().startsWith(prefix)),
            specification + " " + report.issues());
    }

    @Test
    void namesTheRuleSetInTheDocumentSummary() throws Exception {
        assertEquals("org.simplerinvoicing:invoice:2.0.3-13", service.validateXml(ubl(NETHERLANDS), "invoice.xml").issues()
            .stream().filter(issue -> issue.code().equals("VESID")).findFirst().orElseThrow().message());
    }

    @Test
    void ciiHasDutchRulesAndTheEn16931RulesOtherwise(@TempDir Path folder) throws Exception {
        assertEquals("org.simplerinvoicing:nlcius-cii", versions(cii(NETHERLANDS, folder)).ruleSet());
        assertEquals("eu.cen.en16931:cii", RuleSetVersions.of(
            service.validateXml(cii(ROMANIA, folder), "invoice.xml")).orElseThrow().ruleSet());
    }

    private byte[] cii(String specification, Path folder) throws Exception {
        Path source = Files.write(folder.resolve("invoice.xml"), ubl(specification));
        return Files.readAllBytes(service.convertUblToCii(source, ubl(specification)));
    }

    private static byte[] ubl(String specification) throws Exception {
        try (var input = NationalRuleSetTest.class.getResourceAsStream("complete-ubl-invoice.xml")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8)
                .replaceFirst("(<cbc:CustomizationID>)[^<]*", "$1" + specification).getBytes(StandardCharsets.UTF_8);
        }
    }
}
