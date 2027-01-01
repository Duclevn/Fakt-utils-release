package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Process;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.function.UnaryOperator;
import org.junit.jupiter.api.Test;

/** FatturaPA: which schema it gets, what the app reads, and the checks of the Sistema di Interscambio. */
class FatturaPaTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);
    private static final String SELLER = "99999990585";
    private static final String BUYER = "99999980156";
    private static final String BUYER_VAT = "(?s)(<CessionarioCommittente>\\s*<DatiAnagrafici>\\s*)<IdFiscaleIVA>.*?</IdFiscaleIVA>";
    private final FacturxService service = new FacturxService();

    private String invoice(boolean creditNote) {
        return invoice(creditNote, Country.ITALY.sampleLines(), List.of());
    }

    private String invoice(boolean creditNote, List<Line> lines, List<Adjustment> adjustments) {
        return new String(service.createTestInvoice(new TestInvoice(Country.ITALY, Format.FATTURAPA, Process.NONE,
            creditNote, "T-1", DAY, "T-0", DAY, lines, adjustments)), StandardCharsets.UTF_8);
    }

    private ValidationReport validate(String xml) {
        return service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "invoice.xml");
    }

    private List<String> problems(String xml) {
        return validate(xml).issues().stream().filter(issue -> issue.blocking() || issue.warning())
            .map(ValidationIssue::code).toList();
    }

    @Test
    void readsTheValuesOfTheInvoice() throws Exception {
        ReferenceDays.on(LocalDate.of(2027, 1, 10), () -> {
            XmlInvoiceAnalysis analysis = service.analyzeXml(invoice(false).getBytes(StandardCharsets.UTF_8));
            assertEquals(new InvoiceSummary("T-1", "TD01", "2026-12-20", "Test Seller S.r.l.", "Test Buyer S.r.l.", "EUR",
                2, "202.98", "1227.48", "1227.48", "http://ivaservizi.agenziaentrate.gov.it/docs/xsd/fatture/v1.2",
                "fatturapa", "FatturaPA 1.2", "it.fatturapa:invoice:1.2.3"), analysis.summary());
            assertFalse(analysis.cii() || analysis.ubl() || analysis.cdar());
            assertEquals(List.of(new InvoicePartyDetails(PeppolParty.SELLER, "IT" + SELLER, SELLER, "IT"),
                new InvoicePartyDetails(PeppolParty.BUYER, "IT" + BUYER, BUYER, "IT")), analysis.parties());
            assertTrue(analysis.peppolEndpoints().stream().noneMatch(PeppolEndpointCandidate::eligible));
        });
    }

    @Test
    void readsThePersonsName() {
        String xml = invoice(false).replace("<Denominazione>Test Buyer S.r.l.</Denominazione>",
            "<Nome>Anna</Nome><Cognome>Esempio</Cognome>");
        assertEquals("Anna Esempio", service.summarize(xml.getBytes(StandardCharsets.UTF_8)).buyerName());
        assertEquals(List.of(), problems(xml));
    }

    /** The files name no schema release, so the day decides, and the older and newer ones can be chosen. */
    @Test
    void theSchemaFollowsTheDay() throws Exception {
        byte[] xml = invoice(false).getBytes(StandardCharsets.UTF_8);
        for (var release : List.of(List.of("2027-01-10", "1.2.3"), List.of("2027-01-11", "1.2.4"))) {
            ReferenceDays.on(LocalDate.parse(release.getFirst()), () -> assertEquals(
                "it.fatturapa:invoice:" + release.getLast(),
                service.validateXml(xml, "invoice.xml").issues().getFirst().message()));
        }
        for (ValidationProfile profile : ValidationProfile.values()) {
            ValidationReport report = service.validateXml(xml, "invoice.xml", profile, "1.2.2");
            assertTrue(report.issues().stream().anyMatch(issue -> issue.code().equals("RULE-SET-VERSIONS")
                && issue.message().startsWith("Validated with fatturaPA 1.2.2")), report.issues().toString());
            assertFalse(report.hasBlockingErrors(), report.issues().toString());
        }
    }

    @Test
    void refusesTheVersionsItHasNoSchemaFor() {
        String invoice = invoice(false);
        String namespace = Format.FATTURAPA.specification();
        for (String old : List.of("http://www.fatturapa.gov.it/sdi/fatturapa/v1.1", "http://www.fatturapa.gov.it/sdi/fatturapa/v1.0")) {
            assertEquals(List.of("FATTURAPA-VERSION"), problems(invoice.replace(namespace, old)));
        }
        assertEquals(List.of("FATTURAPA-VERSION"), problems("<p:FatturaElettronicaSemplificata"
            + " xmlns:p=\"http://ivaservizi.agenziaentrate.gov.it/docs/xsd/fatture/v1.0\" versione=\"FSM10\"/>"));
    }

    @Test
    void schemaErrorsNameTheirElement() {
        ValidationReport report = validate(invoice(false).replace("<Data>2026-12-20<", "<Data>today<"));
        ValidationIssue issue = report.issues().stream().filter(ValidationIssue::error).findFirst().orElseThrow();
        assertEquals("/p:FatturaElettronica[1]/FatturaElettronicaBody[1]/DatiGenerali[1]/DatiGeneraliDocumento[1]/Data[1]",
            issue.location());
        assertTrue(report.issues().stream().anyMatch(found -> found.code().equals(ValidationIssue.RULES_NOT_RUN_CODE)
            && found.layer() == ValidationLayer.IT_SDI));
    }

    @Test
    void checksTheTransmissionData() {
        String invoice = invoice(false);
        assertError("SDI-00428", invoice.replace("versione=\"FPR12\"", "versione=\"FPA12\""));
        assertError("SDI-00427", invoice.replace(">0000000<", ">ABC123<"));
        assertError("SDI-00427", invoice.replace("FPR12", "FPA12"));
        assertEquals(List.of(), problems(invoice.replace("FPR12", "FPA12").replace(">0000000<", ">ABC123<")));
        assertError("SDI-00313", invoice.replace(">0000000<", ">XXXXXXX<"));
        assertError("SDI-00330", invoice.replace("</CodiceDestinatario>",
            "</CodiceDestinatario><PECDestinatario>sdi01@pec.fatturapa.it</PECDestinatario>"));
    }

    @Test
    void checksTheDocumentData() {
        String invoice = invoice(false);
        assertError("SDI-00425", invoice.replace("<Numero>T-1<", "<Numero>ABC<"));
        String future = invoice.replace("<Data>2026-12-20<", "<Data>2099-12-20<");
        assertEquals(List.of("SDI-00403"), problems(future));
        assertFalse(validate(future).hasBlockingErrors());
        assertEquals(List.of("SDI-00301"), problems(invoice.replace("<IdCodice>" + SELLER, "<IdCodice>99999990586")));
        assertEquals(List.of("SDI-00305"), problems(invoice.replace("<IdCodice>" + BUYER, "<IdCodice>123")));

        String creditNote = invoice(true);
        assertEquals(List.of(), problems(creditNote));
        assertError("SDI-00418", creditNote.replaceFirst("(?s)(<DatiFattureCollegate>.*?<Data>)2026-12-20", "$12026-12-21"));
        assertError("SDI-00437", invoice.replace("<ImportoTotaleDocumento>",
            "<ScontoMaggiorazione><Tipo>SC</Tipo></ScontoMaggiorazione><ImportoTotaleDocumento>"));
        assertError("SDI-00411", invoice.replaceFirst("</AliquotaIVA>", "</AliquotaIVA><Ritenuta>SI</Ritenuta>"));
    }

    @Test
    void checksTheContributionToAWelfareFund() {
        String fund = "<DatiCassaPrevidenziale><TipoCassa>TC01</TipoCassa><AlCassa>4.00</AlCassa>"
            + "<ImportoContributoCassa>10.00</ImportoContributoCassa><AliquotaIVA>22.00</AliquotaIVA>"
            + "</DatiCassaPrevidenziale><ImportoTotaleDocumento>";
        // The contribution is part of the taxable amount at its rate.
        String invoice = invoice(false).replace("<ImportoTotaleDocumento>", fund)
            .replace("<ImponibileImporto>900.00<", "<ImponibileImporto>910.00<").replace("<Imposta>198.00<", "<Imposta>200.20<");
        assertEquals(List.of(), problems(invoice));
        assertError("SDI-00414", invoice.replace("</AliquotaIVA></DatiCassa", "</AliquotaIVA><Natura>N4</Natura></DatiCassa"),
            "SDI-00444");
        assertError("SDI-00413", invoice(false).replace("<ImportoTotaleDocumento>", fund.replace("22.00", "0.00")), "SDI-00443");
        assertError("SDI-00415", invoice.replace("</AliquotaIVA></DatiCassa", "</AliquotaIVA><Ritenuta>SI</Ritenuta></DatiCassa"));
    }

    @Test
    void checksThePartiesOfEachDocumentType() {
        String invoice = invoice(false);
        String withoutVatNumber = change(invoice, xml -> xml.replaceFirst(BUYER_VAT, "$1"));
        assertEquals(List.of(), problems(withoutVatNumber));
        assertError("SDI-00417", withoutVatNumber.replace("<CodiceFiscale>" + BUYER + "</CodiceFiscale>", ""));
        assertError("SDI-00475", withoutVatNumber.replace("TD01", "TD20"));
        String sameParty = invoice.replace(BUYER, SELLER);
        assertEquals(List.of(), problems(sameParty));
        assertError("SDI-00471", sameParty.replace("TD01", "TD20"));
        assertError("SDI-00472", invoice.replace("TD01", "TD21"));
        assertEquals(List.of(), problems(sameParty.replace("TD01", "TD21")));
        assertError("SDI-00473", invoice.replace("TD01", "TD17"));
        String foreignSeller = invoice.replaceFirst("(?s)(<CedentePrestatore>.*?<IdPaese>)IT(</IdPaese>\\s*<IdCodice>)[0-9]+",
            "$1DE$2999999999");
        assertEquals(List.of(), problems(foreignSeller.replace("TD01", "TD17")));
        assertError("SDI-00473", foreignSeller.replace("TD01", "TD29"));
        assertError("SDI-00476", foreignSeller.replaceFirst("(?s)(<CessionarioCommittente>.*?<IdPaese>)IT", "$1FR"));
    }

    @Test
    void checksTheAmounts() {
        String invoice = invoice(false);
        assertError("SDI-00423", invoice.replace("<PrezzoTotale>900.00<", "<PrezzoTotale>900.02<"));
        assertEquals(List.of(), problems(invoice.replace("<PrezzoTotale>900.00<", "<PrezzoTotale>900.01<")));
        assertError("SDI-00421", invoice.replace("<Imposta>198.00<", "<Imposta>198.02<"));
        assertEquals(List.of(), problems(invoice.replace("<Imposta>198.00<", "<Imposta>198.01<")));
        String rounded = invoice.replace("<ImponibileImporto>900.00<", "<ImponibileImporto>901.00<")
            .replace("<Imposta>198.00<", "<Imposta>198.22<");
        assertEquals(List.of(), problems(rounded));
        String wrong = invoice.replace("<ImponibileImporto>900.00<", "<ImponibileImporto>901.01<")
            .replace("<Imposta>198.00<", "<Imposta>198.22<");
        assertError("SDI-00422", wrong);
        assertEquals(List.of(), problems(wrong.replaceFirst("<ImponibileImporto>", "<Arrotondamento>1.01</Arrotondamento><ImponibileImporto>")));
        assertError("SDI-00438", invoice.replaceFirst("<PrezzoTotale>",
            "<ScontoMaggiorazione><Tipo>SC</Tipo></ScontoMaggiorazione><PrezzoTotale>"));
    }

    /** 450 less 10 % is 405, and 5 more is 410, which is not 450 plus 5 less 10 %. An amount goes before a percentage. */
    @Test
    void discountsApplyOneAfterTheOther() {
        String changes = "<ScontoMaggiorazione><Tipo>SC</Tipo><Percentuale>10.00</Percentuale></ScontoMaggiorazione>"
            + "<ScontoMaggiorazione><Tipo>MG</Tipo><Percentuale>50.00</Percentuale><Importo>5.00</Importo></ScontoMaggiorazione>"
            + "<PrezzoTotale>820.00<";
        assertEquals(List.of(), problems(invoice(false).replace("<PrezzoTotale>900.00<", changes)
            .replace("<ImponibileImporto>900.00<", "<ImponibileImporto>820.00<").replace("<Imposta>198.00<", "<Imposta>180.40<")));
    }

    @Test
    void checksTheVatRatesAndTheirReasons() {
        List<Line> sample = Country.ITALY.sampleLines();
        String exempt = invoice(false, List.of(sample.getFirst(),
            new Line("Training", BigDecimal.ONE, new BigDecimal("100"), new BigDecimal("0"))), List.of());
        assertEquals(List.of(), problems(exempt));
        String line = "(?s)(<DettaglioLinee>\\s*<NumeroLinea>2.*?)";
        assertError("SDI-00400", exempt.replaceFirst(line + "<Natura>N4</Natura>", "$1"));
        assertError("SDI-00429", exempt.replaceFirst("(?s)(<DatiRiepilogo>\\s*<AliquotaIVA>0.00</AliquotaIVA>\\s*)<Natura>N4</Natura>",
            "$1"), "SDI-00444");
        assertError("SDI-00444", exempt.replaceFirst(line + "N4", "$1N1"));
        String retired = exempt.replace(">N4<", ">N3<");
        assertEquals(List.of("SDI-00445", "SDI-00445"), problems(retired));
        assertError("SDI-00420", exempt.replace(">N4<", ">N6.1<").replace("<RiferimentoNormativo>",
            "<EsigibilitaIVA>S</EsigibilitaIVA><RiferimentoNormativo>"));
        assertError("SDI-00474", exempt.replace(BUYER, SELLER).replace("TD01", "TD21"));

        String invoice = invoice(false);
        assertEquals(List.of("SDI-00401", "SDI-00430"), problems(invoice.replace("<AliquotaIVA>4.00</AliquotaIVA>",
            "<AliquotaIVA>4.00</AliquotaIVA><Natura>N4</Natura>")));
        assertError("SDI-00443", invoice.replaceFirst("<AliquotaIVA>4.00", "<AliquotaIVA>5.00"), "SDI-00422");
        // 4 % written as 0.04, in the line and in the summary.
        assertEquals(List.of("SDI-00424", "SDI-00424", "SDI-00421"), problems(invoice.replace("<AliquotaIVA>4.00", "<AliquotaIVA>0.04")));
    }

    @Test
    void aFileMayHoldSeveralInvoices() {
        String invoice = invoice(false);
        String body = invoice.substring(invoice.indexOf("<FatturaElettronicaBody>"), invoice.indexOf("</p:FatturaElettronica>"));
        String lot = invoice.replace("</p:FatturaElettronica>", body.replace("<Numero>T-1<", "<Numero>T-2<") + "</p:FatturaElettronica>");
        assertEquals(List.of(), problems(lot));
        assertTrue(validate(lot).issues().stream().anyMatch(issue -> issue.code().equals("SDI-LOT")));
        assertEquals("T-1", service.summarize(lot.getBytes(StandardCharsets.UTF_8)).invoiceId());

        String same = lot.replace("<Numero>T-2<", "<Numero>T-1<");
        assertEquals(List.of("SDI-00409", "SDI-00409"), problems(same));
        // A credit note has its own numbers, and under article 73 a number may return on another day.
        assertEquals(List.of(), problems(same.replaceFirst("TD01", "TD04")));
        String otherDay = same.replaceFirst("<Data>2026-12-20", "<Data>2026-12-19");
        assertEquals(List.of("SDI-00409", "SDI-00409"), problems(otherDay));
        assertEquals(List.of(), problems(otherDay.replace("</ImportoTotaleDocumento>", "</ImportoTotaleDocumento><Art73>SI</Art73>")));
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
    void aTestInvoiceKeepsToTheLimitsOfTheFormat() {
        assertFalse(TestInvoice.isValidNumber(Format.FATTURAPA, "ABC"));
        assertFalse(TestInvoice.isValidNumber(Format.FATTURAPA, "1".repeat(21)));
        assertTrue(TestInvoice.isValidNumber(Format.PEPPOL_BIS, "ABC"));
        List<Line> euro = List.of(new Line("Price in €", BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("22")));
        assertThrows(FacturxException.class, () -> invoice(false, euro, List.of()));
        List<Line> latin = List.of(new Line("Società & <Perù>", BigDecimal.ONE, BigDecimal.ONE, new BigDecimal("22")));
        assertEquals(List.of(), problems(invoice(false, latin, List.of())));
    }

    /** The errors that follow from the same mistake come after the one under test, in any order. */
    private void assertError(String code, String xml, String... others) {
        ValidationReport report = validate(xml);
        List<ValidationIssue> found = report.issues().stream().filter(issue -> issue.blocking() || issue.warning()).toList();
        List<String> expected = new java.util.ArrayList<>(List.of(others));
        expected.add(code);
        assertEquals(expected.stream().sorted().toList(), found.stream().map(ValidationIssue::code).sorted().toList(), found.toString());
        for (ValidationIssue issue : found) {
            assertEquals(ValidationLayer.IT_SDI, issue.layer());
            assertTrue(issue.location().startsWith("/p:FatturaElettronica[1]"), issue.toString());
        }
        assertTrue(report.hasBlockingErrors());
    }

    private static String change(String xml, UnaryOperator<String> edit) {
        String result = edit.apply(xml);
        assertFalse(result.equals(xml));
        return result;
    }
}
