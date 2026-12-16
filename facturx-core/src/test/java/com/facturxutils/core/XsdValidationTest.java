package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.internal.VesRegistries;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Schematron rules alone accept XML that breaks its schema, so every rule set must check the XSD first. */
class XsdValidationTest {
    private static final FacturxService SERVICE = new FacturxService();
    private static final String NUMBER = "XSD-1";

    @TempDir
    Path folder;

    @Test
    void everyRegisteredRuleSetStartsWithAnXsdThatStopsTheRun() {
        for (var vesSet : VesRegistries.create().getAll()) {
            var first = vesSet.getAllExecutors().get(0);
            assertTrue(first.getValidationArtefact().getValidationType().getBaseType().isXSD()
                && first.isStopValidationOnError(), vesSet.getID().getAsSingleID());
        }
    }

    @Test
    void ublThatOnlyBreaksItsSchemaIsAnErrorAtItsElement() {
        String xml = ubl(Country.BELGIUM, Format.PEPPOL_BIS);
        assertFalse(validate(xml, ValidationProfile.DEFAULT).hasBlockingErrors());
        String number = "<cbc:ID>" + NUMBER + "</cbc:ID>";
        String swapped = changed(xml, xml.replaceFirst(
            "(?s)(" + number + ")(\\s*)(<cbc:IssueDate>[^<]*</cbc:IssueDate>)", "$3$2$1"));

        assertXsdError(validate(swapped, ValidationProfile.DEFAULT), "/ubl:Invoice[1]/cbc:IssueDate[1]");
        assertXsdError(validate(changed(xml, xml.replace(number, number + "<cbc:Unknown>x</cbc:Unknown>")),
            ValidationProfile.DEFAULT), "/ubl:Invoice[1]/cbc:Unknown[1]");
    }

    @Test
    void theLocationCountsTheElementsOfTheSameName() {
        String xml = ubl(Country.BELGIUM, Format.PEPPOL_BIS);
        int second = xml.indexOf("<cac:InvoiceLine>", xml.indexOf("<cac:InvoiceLine>") + 1);
        assertTrue(second > 0, xml);
        int inside = second + "<cac:InvoiceLine>".length();

        assertXsdError(validate(xml.substring(0, inside) + "<cbc:Unknown>x</cbc:Unknown>" + xml.substring(inside),
            ValidationProfile.DEFAULT), "/ubl:Invoice[1]/cac:InvoiceLine[2]/cbc:Unknown[1]");
    }

    @Test
    void ciiThatOnlyBreaksItsSchemaIsAnErrorAtItsElement() throws Exception {
        String xml = cii(Country.GERMANY, Format.XRECHNUNG_CII);
        assertFalse(validate(xml, ValidationProfile.DEFAULT).hasBlockingErrors());

        assertXsdError(validate(withUnknownElement(xml), ValidationProfile.DEFAULT),
            "/rsm:CrossIndustryInvoice[1]/rsm:ExchangedDocument[1]/ram:Unknown[1]");
    }

    /** Both schemas fail: the error is listed once, and both layers say that their rules did not run. */
    @Test
    void aSchemaErrorOfBothFranceCtcLayersIsReportedOnce() throws Exception {
        ValidationReport report = validate(withUnknownElement(facturx()), ValidationProfile.FRANCE_CTC);

        assertEquals(1, report.blockingCount(), report.issues().toString());
        assertEquals(ValidationLayer.PHIVE, xsdErrors(report).getFirst().layer());
        assertEquals(List.of(ValidationLayer.PHIVE, ValidationLayer.FR_CTC), layersNotRun(report));
    }

    /**
     * ValidFromDateTime has another type in the D22B schema of the France rules than in the D16B schema of
     * EN 16931. Only the France rule set rejects it then, and its BR-FR rules do not run: that must show.
     */
    @Test
    void aSchemaErrorOfOnlyTheFranceCtcLayerIsReported() throws Exception {
        String withoutNotes = facturx().replaceAll("(?s)<ram:IncludedNote>.*?</ram:IncludedNote>\\s*", "");
        assertTrue(validate(withoutNotes, ValidationProfile.FRANCE_CTC).issues().stream().anyMatch(issue ->
            issue.blocking() && issue.code().startsWith("BR-FR-05")));
        int tax = withoutNotes.indexOf("<ram:ApplicableTradeTax>",
            withoutNotes.indexOf("<ram:ApplicableHeaderTradeSettlement>"));
        String xml = withoutNotes.substring(0, tax) + """
            <ram:SpecifiedTradeSettlementPaymentMeans><ram:TypeCode>48</ram:TypeCode>
            <ram:ApplicableTradeSettlementFinancialCard><ram:ID>1234</ram:ID><ram:ValidFromDateTime>
            <udt:DateTimeString format="102">20260101</udt:DateTimeString></ram:ValidFromDateTime>
            </ram:ApplicableTradeSettlementFinancialCard></ram:SpecifiedTradeSettlementPaymentMeans>
            """ + withoutNotes.substring(tax);
        assertFalse(validate(xml, ValidationProfile.DEFAULT).hasBlockingErrors());

        ValidationReport report = validate(xml, ValidationProfile.FRANCE_CTC);

        assertTrue(report.hasBlockingErrors(), report.issues().toString());
        ValidationIssue error = xsdErrors(report).getFirst();
        assertEquals(ValidationLayer.FR_CTC, error.layer());
        assertTrue(error.location().endsWith("/ram:ValidFromDateTime[1]"), error.location());
        assertEquals(List.of(ValidationLayer.FR_CTC), layersNotRun(report));
    }

    @Test
    void aValidInvoiceHasNoNoteAboutRulesThatDidNotRun() throws Exception {
        assertEquals(List.of(), layersNotRun(validate(facturx(), ValidationProfile.FRANCE_CTC)));
    }

    /** The Schematron-only save option does not cover XML that breaks its schema. */
    @Test
    void aSchemaErrorBlocksTheSave() throws Exception {
        String xml = ubl(Country.BELGIUM, Format.PEPPOL_BIS);
        Path target = folder.resolve("invoice.xml");
        Files.writeString(target, xml);
        String number = "<cbc:ID>" + NUMBER + "</cbc:ID>";
        byte[] broken = changed(xml, xml.replace(number, number + "<cbc:Unknown>x</cbc:Unknown>"))
            .getBytes(StandardCharsets.UTF_8);

        for (SaveOptions options : List.of(SaveOptions.STRICT, SaveOptions.ALLOW_INVALID_SCHEMATRON)) {
            assertThrows(FacturxException.class, () -> SERVICE.overwriteXml(target, broken, options));
        }
        assertEquals(xml, Files.readString(target));
    }

    private static void assertXsdError(ValidationReport report, String location) {
        List<ValidationIssue> errors = xsdErrors(report);
        assertEquals(1, errors.size(), report.issues().toString());
        assertEquals(1, report.blockingCount(), report.issues().toString());
        assertEquals(location, errors.getFirst().location());
        assertTrue(errors.getFirst().artefact().endsWith(".xsd"), errors.getFirst().artefact());
        assertEquals("test.xml", report.detailsFor(errors.getFirst()).sourceLocation());
        assertEquals(List.of(ValidationLayer.PHIVE), layersNotRun(report));
    }

    private static List<ValidationIssue> xsdErrors(ValidationReport report) {
        return report.issues().stream()
            .filter(issue -> issue.blocking() && issue.code().equals(ValidationIssue.XSD_CODE)).toList();
    }

    private static List<ValidationLayer> layersNotRun(ValidationReport report) {
        return report.issues().stream()
            .filter(issue -> issue.severity() == Severity.INFO
                && issue.code().equals(ValidationIssue.RULES_NOT_RUN_CODE))
            .map(ValidationIssue::layer).toList();
    }

    private static ValidationReport validate(String xml, ValidationProfile profile) {
        return SERVICE.validateXml(xml.getBytes(StandardCharsets.UTF_8), "test.xml", profile);
    }

    private static String withUnknownElement(String cii) {
        String number = "<ram:ID>" + NUMBER + "</ram:ID>";
        return changed(cii, cii.replace(number, number + "<ram:Unknown>x</ram:Unknown>"));
    }

    private static String changed(String before, String after) {
        assertNotEquals(before, after);
        return after;
    }

    private static String ubl(Country country, Format format) {
        return new String(SERVICE.createTestInvoice(new TestInvoice(country, format,
            TestInvoice.processes(country, format, false).getFirst(), false, NUMBER, LocalDate.of(2026, 12, 8),
            "", null, country.sampleLines(), List.of())), StandardCharsets.UTF_8);
    }

    private static String cii(Country country, Format format) throws Exception {
        return new String(SERVICE.convertUblToCiiContent(Path.of("test.xml"),
            ubl(country, format).getBytes(StandardCharsets.UTF_8)).xml(), StandardCharsets.UTF_8);
    }

    private String facturx() throws Exception {
        Path pdf = folder.resolve("test.pdf");
        Files.write(pdf, SERVICE.convertToFacturx(
            ubl(Country.FRANCE, Format.FACTURX_EN16931).getBytes(StandardCharsets.UTF_8), folder));
        return new String(SERVICE.extractPrimaryXml(pdf), StandardCharsets.UTF_8);
    }
}
