package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Validate > France CTC offers the France CTC releases under Select version, as Auto offers its rule set's. */
class FranceCtcRuleSetVersionTest {
    private static final FacturxService SERVICE = new FacturxService();

    @Test
    void theFranceCtcLayerRunsTheChosenReleaseAndTheFirstLayerKeepsItsDefault() {
        List<String> offeredSeveral = new ArrayList<>();
        for (Format format : List.of(Format.EXTENDED_CTC_FR, Format.FACTURX_EN16931, Format.PEPPOL_BIS)) {
            byte[] xml = xml(format);
            ValidationReport report = validate(xml, "");
            RuleSetVersions versions = RuleSetVersions.of(report).orElseThrow(() -> new AssertionError(format
                + " states no versions: " + report.issues()));
            assertTrue(versions.ruleSet().startsWith("fr.ctc:"), format + " " + versions.ruleSet());
            assertTrue(versions.defaultUsed(), format.toString());
            assertEquals(versions.usedVesId(), artefact(report, "FR-CTC-VESID"), format.toString());
            String compliance = artefact(report, "COMPLIANCE-VESID");
            if (versions.versions().size() > 1) {
                offeredSeveral.add(versions.ruleSet());
            }
            for (String version : versions.versions()) {
                ValidationReport chosen = validate(xml, version);
                RuleSetVersions used = RuleSetVersions.of(chosen).orElseThrow();
                assertEquals(version, used.usedVersion(), format + " " + version);
                assertEquals(versions.defaultVersion(), used.defaultVersion(), format + " " + version);
                assertEquals(used.usedVesId(), artefact(chosen, "FR-CTC-VESID"), format + " " + version);
                // A composite profile (EXTENDED-CTC-FR) is its own first layer; otherwise layer 1 is unchanged.
                assertEquals(compliance.equals(versions.usedVesId()) ? used.usedVesId() : compliance,
                    artefact(chosen, "COMPLIANCE-VESID"), format + " " + version);
                assertFalse(chosen.issues().stream().anyMatch(issue ->
                    issue.code().equals(RuleSetVersions.UNAVAILABLE_CODE)), format + " " + version);
            }
        }
        assertFalse(offeredSeveral.isEmpty(), "no France CTC rule set offers an older release");
    }

    /**
     * An older release that stands in for the Factur-X EXTENDED set keeps today's Factur-X EXTENDED rules as the
     * first layer: a note with a subject code and no text fails BR-FXEXT-01 under 1.4-04 and under 1.3.1 alike.
     */
    @Test
    void anOlderReleaseKeepsTodaysFacturXExtendedRules(@TempDir Path folder) throws Exception {
        String cii = new String(xml(Format.FACTURX_EXTENDED), java.nio.charset.StandardCharsets.UTF_8);
        String withNote = cii.replace("</rsm:ExchangedDocument>",
            "<ram:IncludedNote><ram:SubjectCode>AAI</ram:SubjectCode></ram:IncludedNote></rsm:ExchangedDocument>");
        assertNotEquals(cii, withNote);
        Path pdf = folder.resolve("extended-note.pdf");
        Files.write(pdf, SERVICE.convertToFacturx(withNote.getBytes(java.nio.charset.StandardCharsets.UTF_8), folder));

        ValidationReport current = SERVICE.validatePdf(pdf, ValidationProfile.FRANCE_CTC, "");
        ValidationReport older = SERVICE.validatePdf(pdf, ValidationProfile.FRANCE_CTC, "1.3.1");
        assertTrue(hasError(current, "BR-FXEXT-01"), current.issues().toString());
        assertTrue(hasError(older, "BR-FXEXT-01"), older.issues().toString());
        assertEquals("fr.ctc:extended-cii:1.3.1", message(older, "FR-CTC-VESID"));
        assertFalse(message(older, "COMPLIANCE-VESID").startsWith("fr.ctc:"), message(older, "COMPLIANCE-VESID"));
        assertTrue(older.issues().stream().filter(issue -> issue.layer() == ValidationLayer.FR_CTC
                && issue.severity() != Severity.INFO)
            .noneMatch(issue -> issue.code().startsWith("BR-FX")), older.issues().toString());
    }

    private static boolean hasError(ValidationReport report, String code) {
        return report.issues().stream().anyMatch(issue -> code.equals(issue.code())
            && (issue.severity() == Severity.ERROR || issue.severity() == Severity.FATAL));
    }

    private static String message(ValidationReport report, String code) {
        return report.issues().stream().filter(issue -> code.equals(issue.code())).map(ValidationIssue::message)
            .findFirst().orElse("");
    }

    /** A Factur-X profile has its own France CTC set from 1.4-04 on; an older release runs on the CII set. */
    @Test
    void aFacturXPdfOffersTheOlderReleasesOnTheCiiSet(@TempDir Path folder) throws Exception {
        for (Format format : List.of(Format.FACTURX_EN16931, Format.FACTURX_EXTENDED)) {
            Path pdf = folder.resolve(format + ".pdf");
            Files.write(pdf, SERVICE.convertToFacturx(xml(format), folder));
            RuleSetVersions offered = RuleSetVersions.of(
                SERVICE.validatePdf(pdf, ValidationProfile.FRANCE_CTC, "")).orElseThrow();
            assertTrue(offered.ruleSet().startsWith("fr.ctc:facturx-"), format + " " + offered.ruleSet());
            assertTrue(offered.versions().contains("1.3.1"), format + " " + offered.versions());

            ValidationReport older = SERVICE.validatePdf(pdf, ValidationProfile.FRANCE_CTC, "1.3.1");
            RuleSetVersions used = RuleSetVersions.of(older).orElseThrow();
            String cii = format == Format.FACTURX_EXTENDED ? "fr.ctc:extended-cii:1.3.1" : "fr.ctc:cii:1.3.1";
            assertEquals(cii, used.usedVesId(), format.toString());
            assertEquals(cii, artefact(older, "FR-CTC-VESID"), format.toString());
            assertEquals(offered.versions(), used.versions(), format.toString());
            assertEquals(offered.defaultVersion(), used.defaultVersion(), format.toString());
            assertTrue(used.olderThanDefault(), format.toString());
        }
    }

    @Test
    void aReleaseFranceCtcDoesNotRegisterIsAFatalFinding() {
        ValidationReport report = validate(xml(Format.EXTENDED_CTC_FR), "1999.1");

        assertTrue(report.issues().stream().anyMatch(issue -> issue.fatal()
            && issue.code().equals(RuleSetVersions.UNAVAILABLE_CODE)), report.issues().toString());
        assertTrue(RuleSetVersions.of(report).isEmpty());
    }

    private static ValidationReport validate(byte[] xml, String version) {
        return SERVICE.validateXml(xml, "invoice.xml", ValidationProfile.FRANCE_CTC, version);
    }

    private static String artefact(ValidationReport report, String code) {
        return report.issues().stream().filter(issue -> issue.code().equals(code)).map(ValidationIssue::artefact)
            .findFirst().orElse("");
    }

    private static byte[] xml(Format format) {
        Country country = format == Format.PEPPOL_BIS ? Country.BELGIUM : Country.FRANCE;
        LocalDate date = LocalDate.of(2026, 12, 8);
        byte[] ubl = SERVICE.createTestInvoice(new TestInvoice(country, format,
            TestInvoice.processes(country, format, false).getFirst(), false, "TEST-1", date, "TEST-0", date,
            country.sampleLines(), List.of(new TestInvoice.Adjustment(false, 0, new BigDecimal("50.00"), null))));
        return format.container() == TestInvoice.Container.UBL ? ubl
            : SERVICE.convertUblToCiiContent(Path.of("invoice.xml"), ubl).xml();
    }
}
