package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.internal.VesRegistries;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Invoices of the United Arab Emirates (Peppol PINT AE): their rules, rendering, conversions and anonymized copy. */
class PintAeTest {
    private final FacturxService service = new FacturxService();
    private String dateBefore;

    @BeforeEach
    void fixTheDay() {
        dateBefore = System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, "2026-12-27");
    }

    @AfterEach
    void restoreTheDay() {
        if (dateBefore == null) {
            System.clearProperty(VesRegistries.REFERENCE_DATE_PROPERTY);
        } else {
            System.setProperty(VesRegistries.REFERENCE_DATE_PROPERTY, dateBefore);
        }
    }

    @Test
    void aCorrectInvoicePassesTheRulesInForceAndThePreviousOnes() throws Exception {
        ValidationReport report = service.validateXml(bytes(invoice()), "invoice.xml");
        assertClean(report);
        RuleSetVersions versions = RuleSetVersions.of(report).orElseThrow();
        assertEquals("org.peppol.pint.ae:invoice", versions.ruleSet());
        assertEquals("2026.11", versions.defaultVersion());
        assertEquals(List.of("2026.11", "2026.5"), versions.versions());

        ValidationReport previous = service.validateXml(bytes(invoice()), "invoice.xml", ValidationProfile.DEFAULT, "2026.5");
        assertClean(previous);
        assertEquals("2026.5", RuleSetVersions.of(previous).orElseThrow().usedVersion());
    }

    @Test
    void reportsBrokenRules() throws Exception {
        assertFinding("ibr-co-16", invoice().replace(">1050.00</cbc:PayableAmount>", ">999.00</cbc:PayableAmount>"));
        assertFinding("ibr-132-ae", invoice().replace("199999999100003", "123"));
        assertFinding("ibr-154-ae", invoice().replace("<cbc:ProfileExecutionID>00001010</cbc:ProfileExecutionID>", ""));
        assertFinding("ibr-128-ae", invoice().replace(">SHJ<", ">Sharjah<"));
    }

    @Test
    void creditNotesAndSelfBillingHaveTheirOwnRuleSets() throws Exception {
        assertEquals("org.peppol.pint.ae:invoice-self-billing", ruleSet(selfBilling(invoice())));
        assertEquals("org.peppol.pint.ae:creditnote", ruleSet(creditNote()));
        assertEquals("org.peppol.pint.ae:creditnote-self-billing", ruleSet(selfBilling(creditNote())));
    }

    @Test
    void pintOfOtherCountriesStillHasNoRules() throws Exception {
        for (String country : List.of("sg-1", "aunz-1", "jp-1", "my-1", "eu-1", "om-1")) {
            ValidationReport report = service.validateXml(bytes(invoice().replace("@ae-1", "@" + country)), "invoice.xml");
            assertTrue(report.issues().stream().anyMatch(ValidationIssue::fatal), country + " " + report.issues());
        }
    }

    @Test
    void theRenderingNamesATaxInvoiceItsTransactionTypesAndTheRegistrations() throws Exception {
        String pages = pages(invoice());
        assertTrue(pages.contains("TAX INVOICE"), pages);
        assertTrue(pages.contains("Transaction type Continuous supply, E-commerce"), pages);
        assertTrue(pages.contains("Legal ID type Commercial/Trade license · Example Licensing Office"), pages);
        assertTrue(pages.contains("Legal ID type Passport · GB"), pages);
        assertTrue(pages(creditNote()).contains("TAX CREDIT NOTE"));

        assertFalse(pages(invoice().replace("00001010", "00000000")).contains("Transaction type"));
        String european = pages(invoice().replace("urn:peppol:pint:billing-1@ae-1", "urn:cen.eu:en16931:2017"));
        assertTrue(european.contains("COMMERCIAL INVOICE"), european);
        assertFalse(european.contains("Legal ID type"), european);
    }

    @Test
    void refusesConversionsToFormatsThatPintDoesNotHave(@TempDir Path folder) throws Exception {
        for (String specification : List.of("urn:peppol:pint:billing-1@ae-1", "urn:peppol:pint:billing-1@jp-1")) {
            byte[] xml = bytes(invoice().replace("urn:peppol:pint:billing-1@ae-1", specification));
            FacturxException cii = assertThrows(FacturxException.class,
                () -> service.convertUblToCiiContent(folder.resolve("invoice.xml"), xml));
            assertEquals(FacturxException.Code.PINT_TO_CII, cii.getCode());
            assertTrue(cii.getMessage().contains(specification), cii.getMessage());
            assertEquals(FacturxException.Code.FACTURX_PROFILE,
                assertThrows(FacturxException.class, () -> service.convertToFacturx(xml, folder)).getCode());
            assertEquals(FacturxException.Code.XRECHNUNG_PROFILE,
                assertThrows(FacturxException.class, () -> service.convertToZugferdXRechnung(xml, folder)).getCode());
        }
    }

    @Test
    void anAnonymizedCopyStaysValidAndCanBeAnonymizedAgain() throws Exception {
        byte[] copy = service.anonymizeXml(bytes(invoice()));
        String xml = new String(copy, StandardCharsets.UTF_8);
        for (String secret : List.of("Sample Dune", "Sample Palm", "Sample Oasis", "19999999", "EX-00000", "UAE-2027-0001",
            "Example Street", "SHJ", "DXB")) {
            assertFalse(xml.contains(secret), secret);
        }
        assertClean(service.validateXml(copy, "copy.xml"));
        assertClean(service.validateXml(service.anonymizeXml(copy), "copy.xml"));
    }

    @Test
    void theUaePlaceholdersAreNotUsedForOtherInvoices() throws Exception {
        String xml = new String(service.anonymizeXml(bytes(
            invoice().replace("urn:peppol:pint:billing-1@ae-1", "urn:cen.eu:en16931:2017"))), StandardCharsets.UTF_8);
        assertTrue(xml.contains(">ANONYMIZED-ENDPOINT<") && xml.contains(">ANONYMIZED-TAX-ID<")
            && xml.contains(">Anonymized Region<"), xml);
        assertFalse(xml.contains("10000000"), xml);
    }

    private void assertFinding(String rule, String xml) {
        ValidationReport report = service.validateXml(bytes(xml), "invoice.xml");
        assertTrue(report.issues().stream().anyMatch(issue -> issue.blocking() && issue.code().equals(rule)),
            rule + " " + report.issues());
    }

    private static void assertClean(ValidationReport report) {
        assertEquals(List.of(), report.issues().stream().filter(issue -> issue.blocking() || issue.warning()).toList());
    }

    private String ruleSet(String xml) {
        return RuleSetVersions.of(service.validateXml(bytes(xml), "invoice.xml")).orElseThrow().ruleSet();
    }

    private String pages(String xml) throws Exception {
        try (var document = Loader.loadPDF(service.visualizeXmlIntoPdf(bytes(xml)))) {
            return new PDFTextStripper().getText(document).replaceAll("\\s+", " ");
        }
    }

    private static String selfBilling(String xml) {
        return xml.replace("pint:billing-1@", "pint:selfbilling-1@");
    }

    private static String creditNote() throws Exception {
        return invoice().replace("xsd:Invoice-2", "xsd:CreditNote-2").replace("<Invoice ", "<CreditNote ")
            .replace("</Invoice>", "</CreditNote>").replaceFirst("<cbc:DueDate>.*?</cbc:DueDate>", "")
            .replace("<cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>", "<cbc:CreditNoteTypeCode>381</cbc:CreditNoteTypeCode>")
            .replace("cac:InvoiceLine>", "cac:CreditNoteLine>").replace("cbc:InvoicedQuantity", "cbc:CreditedQuantity");
    }

    private static byte[] bytes(String xml) {
        return xml.getBytes(StandardCharsets.UTF_8);
    }

    private static String invoice() throws Exception {
        try (var input = PintAeTest.class.getResourceAsStream("pint-ae-invoice.xml")) {
            return new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
    }
}
