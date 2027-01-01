package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Process;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** ebInterface: which version gets which schema, what the app reads, and the rules of e-Rechnung.gv.at. */
class EbInterfaceTest {
    private static final LocalDate DAY = LocalDate.of(2027, 1, 1);
    private final FacturxService service = new FacturxService();

    private String invoice(boolean creditNote) {
        return new String(service.createTestInvoice(new TestInvoice(Country.AUSTRIA, Format.EBINTERFACE, Process.NONE,
            creditNote, "T-1", DAY, "T-0", DAY, Country.AUSTRIA.sampleLines(), List.of())), StandardCharsets.UTF_8);
    }

    private ValidationReport validate(String xml) {
        return service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "invoice.xml");
    }

    private List<String> problems(String xml) {
        return validate(xml).issues().stream().filter(issue -> issue.blocking() || issue.warning())
            .map(ValidationIssue::code).toList();
    }

    @Test
    void readsTheValuesOfTheInvoice() {
        byte[] xml = invoice(false).getBytes(StandardCharsets.UTF_8);
        XmlInvoiceAnalysis analysis = service.analyzeXml(xml);
        InvoiceSummary summary = analysis.summary();

        assertEquals(new InvoiceSummary("T-1", "Invoice", "2027-01-01", "Musterlieferant Test GmbH",
            "Mustereinkauf Test GmbH", "EUR", 2, "192.45", "1216.95", "1216.95",
            "http://www.ebinterface.at/schema/6p1/", "ebinterface", "ebInterface 6.1", "at.ebinterface:invoice:6.1"),
            summary);
        assertFalse(analysis.cii() || analysis.ubl() || analysis.cdar());
        assertEquals(List.of(new InvoicePartyDetails(PeppolParty.SELLER, "ATU99999993", "", "AT"),
            new InvoicePartyDetails(PeppolParty.BUYER, "ATU99999984", "", "AT")), analysis.parties());
        assertTrue(analysis.peppolEndpoints().stream().noneMatch(PeppolEndpointCandidate::eligible));
    }

    /** Version 6.0 has the elements the test invoice uses, and 5.0 too. The France profile changes nothing. */
    @Test
    void everyVersionRunsItsOwnSchema() {
        for (String version : List.of("5.0", "6.0", "6.1")) {
            String xml = invoice(false).replace("schema/6p1/", "schema/" + version.replace('.', 'p') + "/")
                // Version 5.0 names the language with three letters.
                .replace("Language=\"en\"", version.equals("5.0") ? "Language=\"eng\"" : "Language=\"en\"");
            for (ValidationProfile profile : ValidationProfile.values()) {
                ValidationReport report = service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "invoice.xml", profile);
                assertEquals("at.ebinterface:invoice:" + version, report.issues().getFirst().message());
                assertEquals(List.of(), report.issues().stream()
                    .filter(issue -> issue.blocking() || issue.warning()).toList());
            }
        }
        // Version 4.3 writes its attributes in the namespace of the format, so this is no valid invoice of it.
        ValidationReport old = validate(invoice(false).replace("schema/6p1/", "schema/4p3/"));
        assertEquals("at.ebinterface:invoice:4.3", old.issues().getFirst().message());
        assertTrue(old.issues().stream().anyMatch(issue -> issue.error() && issue.code().equals("XSD")));
        assertTrue(old.issues().stream().anyMatch(issue -> issue.code().equals(ValidationIssue.RULES_NOT_RUN_CODE)));
        assertEquals(List.of("EBINTERFACE-VERSION"), problems(invoice(false).replace("schema/6p1/", "schema/4p2/")));
    }

    @Test
    void schemaErrorsNameTheirElement() {
        ValidationIssue issue = validate(invoice(false).replace("<InvoiceDate>2027-01-01<", "<InvoiceDate>today<"))
            .issues().stream().filter(ValidationIssue::error).findFirst().orElseThrow();
        assertEquals("/eb:Invoice[1]/eb:InvoiceDate[1]", issue.location());
    }

    @Test
    void warnsAboutWhatThePublicSectorRefuses() {
        String invoice = invoice(false);
        assertRule("AT-GOV-DOCUMENT-TYPE", invoice.replace("DocumentType=\"Invoice\"", "DocumentType=\"SelfBilling\""));
        assertRule("AT-GOV-SUPPLIER-NUMBER", without(invoice, "InvoiceRecipientsBillerID"));
        assertRule("AT-GOV-EMAIL", without(invoice, "Email"));
        assertRule("AT-GOV-DELIVERY", without(invoice, "Delivery"));
        assertRule("AT-GOV-DELIVERY-TEXT", invoice.replace("</Date>", "</Date><Description>" + "x".repeat(501) + "</Description>"));
        assertRule("AT-GOV-ORDER", without(invoice, "OrderReference"));
        assertRule("AT-GOV-PAYMENT", without(invoice, "PaymentMethod"));
        assertRule("AT-GOV-IBAN", without(invoice, "IBAN"));
        assertRule("AT-GOV-ACCOUNT", without(invoice, "BeneficiaryAccount"));
        assertRule("AT-GOV-NO-PAYMENT", method(invoice, "<NoPayment/>"));
        assertRule("AT-GOV-PAYMENT-METHOD", method(invoice, "<OtherPayment/>"));
        assertRule("AT-GOV-DIRECT-DEBIT", method(invoice, "<SEPADirectDebit><Type>B2B</Type></SEPADirectDebit>"));
        String discount = "<Discount><PaymentDate>2027-01-10</PaymentDate><Percentage>3</Percentage></Discount>";
        assertEquals(List.of(), problems(invoice.replace("</DueDate>", "</DueDate>" + discount.repeat(2))));
        assertRule("AT-GOV-DISCOUNTS", invoice.replace("</DueDate>", "</DueDate>" + discount.repeat(3)));
        assertRule("AT-GOV-DISCOUNT", invoice.replace("</DueDate>", "</DueDate>" + discount.replace(">3<", ">100<")));
        assertRule("AT-GOV-BASE-QUANTITY", invoice.replace("<UnitPrice>24.90", "<UnitPrice BaseQuantity=\"7\">24.90"));
        assertEquals(List.of(), problems(invoice.replace("<UnitPrice>24.90", "<UnitPrice BaseQuantity=\"100\">24.90")));
    }

    @Test
    void aFederalOrderNumberNeedsItsPositions() {
        String invoice = invoice(false).replace("Z01:TEST-REFERENCE", "4700000001");
        assertEquals(List.of("AT-GOV-ORDER-POSITION", "AT-GOV-ORDER-POSITION"), problems(invoice));
        String position = "<InvoiceRecipientsOrderReference><OrderID>4700000001</OrderID>"
            + "<OrderPositionNumber>10</OrderPositionNumber></InvoiceRecipientsOrderReference><TaxItem>";
        String complete = invoice.replaceAll("(</UnitPrice>\\s*)<TaxItem>", "$1" + position);
        assertEquals(List.of(), problems(complete));
        assertEquals(List.of("AT-GOV-ONE-ORDER", "AT-GOV-ONE-ORDER"),
            problems(complete.replaceFirst("<OrderID>4700000001", "<OrderID>4700000002")));
    }

    @Test
    void aCreditNoteNeedsNoPayment() {
        String creditNote = invoice(true);
        assertTrue(creditNote.contains("DocumentType=\"CreditMemo\"") && creditNote.contains("<NoPayment/>"), creditNote);
        assertEquals(List.of(), problems(without(creditNote, "PaymentMethod")));
        // With a negative amount it asks for money.
        assertEquals(List.of("AT-GOV-NO-PAYMENT"),
            problems(creditNote.replace("<PayableAmount>", "<PayableAmount>-")));
    }

    @Test
    void neverConvertsDrawsOrAnonymizes() {
        byte[] xml = invoice(false).getBytes(StandardCharsets.UTF_8);
        byte[] before = xml.clone();
        assertThrows(FacturxException.class, () -> service.visualizeXmlIntoPdf(xml));
        assertThrows(FacturxException.class, () -> service.anonymizeXml(xml));
        assertThrows(FacturxException.class, () -> service.convertToFacturx(xml, null));
        assertThrows(FacturxException.class, () -> service.convertUblToCiiContent(java.nio.file.Path.of("a.xml"), xml));
        assertThrows(FacturxException.class, () -> service.convertCiiToUblContent(java.nio.file.Path.of("a.xml"), xml));
        assertArrayEquals(before, xml);
    }

    @Test
    void offersTheRateForStapleFoods() {
        assertTrue(Country.AUSTRIA.vatRates().contains(new BigDecimal("4.9")));
    }

    private static String without(String xml, String element) {
        String result = xml.replaceFirst("(?s)\\s*<" + element + "[ >].*?</" + element + ">", "");
        assertFalse(result.equals(xml), element);
        return result;
    }

    private static String method(String xml, String method) {
        return xml.replaceFirst("(?s)<UniversalBankTransaction>.*</UniversalBankTransaction>", method);
    }

    private void assertRule(String code, String xml) {
        ValidationReport report = validate(xml);
        List<ValidationIssue> found = report.issues().stream()
            .filter(issue -> issue.blocking() || issue.warning()).toList();
        assertEquals(List.of(code), found.stream().map(ValidationIssue::code).toList(), found.toString());
        assertEquals(ValidationLayer.AT_GOV, found.getFirst().layer());
        assertTrue(found.getFirst().location().startsWith("/eb:Invoice[1]"), found.toString());
        assertFalse(report.hasBlockingErrors());
    }
}
