package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Process;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The structured invoice of KSeF: which structure gets which schema, what the app reads, and the checks of KSeF. */
class KsefTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);
    private static final String FA2 = "http://crd.gov.pl/wzor/2023/06/29/12648/";
    private final FacturxService service = new FacturxService();

    private String invoice(boolean creditNote) {
        return new String(service.createTestInvoice(new TestInvoice(Country.POLAND, Format.KSEF, Process.NONE,
            creditNote, "T-1", DAY, "T-0", DAY, Country.POLAND.sampleLines(), List.of())), StandardCharsets.UTF_8);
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
        XmlInvoiceAnalysis analysis = service.analyzeXml(invoice(false).getBytes(StandardCharsets.UTF_8));
        assertEquals(new InvoiceSummary("T-1", "VAT", "2026-12-20", "Test Seller Sp. z o.o.", "Test Buyer Sp. z o.o.",
            "PLN", 2, "213.23", "1237.73", "1237.73", "http://crd.gov.pl/wzor/2025/06/25/13775/", "ksef", "KSeF FA(3)",
            "pl.ksef:ksef:3.0.0"), analysis.summary());
        assertFalse(analysis.cii() || analysis.ubl() || analysis.cdar());
        assertEquals(List.of(new InvoicePartyDetails(PeppolParty.SELLER, "9999999982", "", "PL"),
            new InvoicePartyDetails(PeppolParty.BUYER, "9999999976", "", "PL")), analysis.parties());
        assertTrue(analysis.peppolEndpoints().stream().noneMatch(PeppolEndpointCandidate::eligible));
    }

    @Test
    void theAmountToPayFollowsThePayment() {
        String paid = invoice(false).replaceFirst("(?s)<Platnosc>.*</Platnosc>",
            "<Platnosc><Zaplacono>1</Zaplacono><DataZaplaty>2026-12-20</DataZaplaty></Platnosc>");
        assertEquals(List.of(), problems(paid));
        assertEquals("0", service.summarize(paid.getBytes(StandardCharsets.UTF_8)).duePayable());
        String settled = invoice(false).replace("<Platnosc>", "<Rozliczenie><DoZaplaty>1000</DoZaplaty></Rozliczenie><Platnosc>");
        assertEquals(List.of(), problems(settled));
        assertEquals("1000", service.summarize(settled.getBytes(StandardCharsets.UTF_8)).duePayable());
    }

    /** A correcting invoice states the difference, so crediting everything turns every sign around. */
    @Test
    void aCreditNoteIsACorrectingInvoice() {
        String correction = invoice(true);
        InvoiceSummary summary = service.summarize(correction.getBytes(StandardCharsets.UTF_8));
        assertEquals(List.of("KOR", "-213.23", "-1237.73", "-1237.73"),
            List.of(summary.typeCode(), summary.taxTotal(), summary.grandTotal(), summary.duePayable()));
        assertTrue(correction.contains("<NrFaKorygowanej>T-0<"), correction);
        assertEquals(List.of(), problems(correction));
    }

    @Test
    void eachStructureRunsItsOwnSchema() {
        // FA(2) knows neither JST nor GV of the buyer, and has its own rate of zero.
        String old = invoice(false).replace(Format.KSEF.specification(), FA2).replace("FA (3)", "FA (2)")
            .replace("<WariantFormularza>3", "<WariantFormularza>2").replaceAll("\\s*<(JST|GV)>2</(JST|GV)>", "");
        for (ValidationProfile profile : ValidationProfile.values()) {
            ValidationReport report = service.validateXml(old.getBytes(StandardCharsets.UTF_8), "invoice.xml", profile);
            assertEquals("pl.ksef:ksef:2.0.0", report.issues().getFirst().message());
            assertEquals(List.of("KSEF-OLD-STRUCTURE"), report.issues().stream()
                .filter(issue -> issue.blocking() || issue.warning()).map(ValidationIssue::code).toList());
        }
        for (String other : List.of("http://crd.gov.pl/wzor/2021/11/29/11089/", "http://crd.gov.pl/wzor/2026/03/06/14189/")) {
            assertEquals(List.of("KSEF-VERSION"), problems(invoice(false).replace(Format.KSEF.specification(), other)));
        }
    }

    @Test
    void schemaErrorsNameTheirElement() {
        ValidationReport report = validate(invoice(false).replace("<P_1>2026-12-20<", "<P_1>today<"));
        ValidationIssue issue = report.issues().stream().filter(ValidationIssue::error).findFirst().orElseThrow();
        assertEquals("/fa:Faktura[1]/fa:Fa[1]/fa:P_1[1]", issue.location());
        assertTrue(report.issues().stream().anyMatch(found -> found.code().equals(ValidationIssue.RULES_NOT_RUN_CODE)
            && found.layer() == ValidationLayer.PL_KSEF));
    }

    @Test
    void checksWhatKsefChecksInTheFile() {
        String invoice = invoice(false);
        assertFinding("KSEF-ENCODING", true, "\uFEFF" + invoice);
        assertEquals(List.of("KSEF-ENCODING"), service.validateXml(invoice.replace("encoding=\"UTF-8\"", "encoding=\"ISO-8859-2\"")
            .getBytes(java.nio.charset.Charset.forName("ISO-8859-2")), "invoice.xml").issues().stream()
            .filter(ValidationIssue::error).map(ValidationIssue::code).toList());
        assertFinding("KSEF-INSTRUCTION", true, invoice.replaceFirst("<Faktura", "<?xml-stylesheet href=\"a.xsl\"?><Faktura"));
        assertFinding("KSEF-INSTRUCTION", true, invoice.replace("<Fa>", "<Fa><?note?>"));
        assertFinding("KSEF-CHARACTER", true, invoice.replace("Consulting day", "Consulting\u0080day"));
        assertEquals(List.of(), problems(invoice.replace("Consulting day", "Zażółć gęślą jaźń 😀")));
        assertFinding("KSEF-NIP", true, invoice.replace("<NIP>9999999982", "<NIP>9999999983"));
        assertFinding("KSEF-NIP", true, invoice.replace("<NIP>9999999976", "<NIP>9999999977"));
        assertFinding("KSEF-DATE", false, invoice.replace("<P_1>2026", "<P_1>2049"));
        assertFinding("KSEF-SIZE", false, invoice.replace("</Faktura>", "<!--" + "x".repeat(1_000_000) + "--></Faktura>"));
    }

    @Test
    void neverConvertsOrAnonymizes() {
        byte[] xml = invoice(false).getBytes(StandardCharsets.UTF_8);
        byte[] before = xml.clone();
        assertThrows(FacturxException.class, () -> service.anonymizeXml(xml));
        assertThrows(FacturxException.class, () -> service.convertToFacturx(xml, null));
        assertThrows(FacturxException.class, () -> service.convertUblToCiiContent(Path.of("a.xml"), xml));
        assertThrows(FacturxException.class, () -> service.convertCiiToUblContent(Path.of("a.xml"), xml));
        assertArrayEquals(before, xml);
    }

    @Test
    void aTestInvoiceKeepsToTheDatesOfTheSchema() {
        assertFalse(TestInvoice.isValidDate(Format.KSEF, LocalDate.of(2016, 12, 31)));
        assertFalse(TestInvoice.isValidDate(Format.KSEF, LocalDate.of(2049, 1, 1)));
        assertTrue(TestInvoice.isValidDate(Format.PEPPOL_BIS, LocalDate.of(2016, 12, 31)));
        for (LocalDate day : List.of(LocalDate.of(2017, 1, 1), LocalDate.of(2048, 12, 31))) {
            byte[] xml = service.createTestInvoice(new TestInvoice(Country.POLAND, Format.KSEF, Process.NONE, false, "T-1",
                day, "", null, Country.POLAND.sampleLines(), List.of()));
            assertFalse(service.validateXml(xml, "invoice.xml").hasBlockingErrors(), day.toString());
        }
    }

    private void assertFinding(String code, boolean blocking, String xml) {
        ValidationReport report = validate(xml);
        List<ValidationIssue> found = report.issues().stream().filter(issue -> issue.blocking() || issue.warning()).toList();
        assertEquals(List.of(code), found.stream().map(ValidationIssue::code).toList(), found.toString());
        assertEquals(ValidationLayer.PL_KSEF, found.getFirst().layer());
        assertTrue(found.getFirst().location().startsWith("/fa:Faktura[1]"), found.toString());
        assertEquals(blocking, report.hasBlockingErrors());
    }
}
