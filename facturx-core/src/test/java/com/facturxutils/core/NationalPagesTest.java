package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Process;
import com.facturxutils.core.internal.XmlSupport;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/** Visualize from XML for ebInterface, FatturaPA and KSeF. */
class NationalPagesTest {
    private static final LocalDate DAY = LocalDate.of(2026, 12, 20);
    private static final List<String> LANGUAGES = List.of("en", "de", "fr", "es", "nl");
    /** The name of a country beside its code, which the page writes in its own language. */
    private static final Set<String> SAID_OTHERWISE = Set.of("Country");
    private final FacturxService service = new FacturxService();

    /** The fixtures hold every field of the schema once: each value must be on the pages, in every language. */
    @Test
    void noValueOfTheInvoiceIsLeftOut() throws Exception {
        List<String> missing = new ArrayList<>();
        int checked = 0;
        for (String format : List.of("ebinterface", "fatturapa", "ksef")) {
            byte[] xml;
            try (var input = getClass().getResourceAsStream("complete-" + format + "-invoice.xml")) {
                xml = input.readAllBytes();
            }
            NodeList elements = XmlSupport.parse(xml).getElementsByTagNameNS("*", "*");
            for (String language : LANGUAGES) {
                String pages = text(new FacturxService(Locale.forLanguageTag(language)).visualizeXmlIntoPdf(xml)).replaceAll("\\s", "");
                assertFalse(pages.contains("null"), pages);
                // Amounts are compared in English only, without the separators of thousands.
                String values = language.equals("en") ? "v\\d{3}x|\\d+\\.\\d+|\\d{4}" : "v\\d{3}x";
                String flat = language.equals("en") ? pages.replace(",", "") : pages;
                for (int index = 0; index < elements.getLength(); index++) {
                    for (String[] value : valuesOf((Element) elements.item(index))) {
                        if (value[1].matches(values) && !SAID_OTHERWISE.contains(value[0])) {
                            checked++;
                            if (!flat.contains(value[1])) {
                                missing.add(format + " " + language + " " + value[0] + " " + value[1]);
                            }
                        }
                    }
                }
            }
        }
        assertEquals(List.of(), missing);
        assertTrue(checked > 3000, "Only " + checked + " values were checked.");
    }

    private static List<String[]> valuesOf(Element element) {
        List<String[]> values = new ArrayList<>();
        for (int index = 0; index < element.getAttributes().getLength(); index++) {
            values.add(new String[] {element.getAttributes().item(index).getNodeName(),
                element.getAttributes().item(index).getNodeValue()});
        }
        if (element.getElementsByTagNameNS("*", "*").getLength() == 0) {
            values.add(new String[] {element.getLocalName(), element.getTextContent().strip()});
        }
        return values;
    }

    @Test
    void drawsTheInvoiceInTheLanguageOfThePages() throws Exception {
        Map<String, List<String>> austria = Map.of("en", List.of("INVOICE", "BILL TO", "€ 1,216.95", "Supplier number", "Visualized with"),
            "de", List.of("RECHNUNG", "1.216,95 €", "Lieferantennummer", "20.12.2026"),
            "fr", List.of("FACTURE", "N° fournisseur"), "es", List.of("FACTURA", "N.º de proveedor"),
            "nl", List.of("FACTUUR", "Leveranciersnummer"));
        Map<String, List<String>> italy = Map.of("en", List.of("INVOICE (TD01)", "€ 1,227.48", "Bank transfer (MP05)", "Fiscal code"),
            "de", List.of("RECHNUNG (TD01)", "Überweisung (MP05)", "Steuernummer"), "fr", List.of("FACTURE (TD01)", "Virement (MP05)"),
            "es", List.of("FACTURA (TD01)", "Transferencia (MP05)"), "nl", List.of("FACTUUR (TD01)", "Overschrijving (MP05)"));
        Map<String, List<String>> poland = Map.of("en", List.of("INVOICE (VAT)", "PLN 1,237.73", "Standard rate (23% or 22%)"),
            "de", List.of("RECHNUNG (VAT)", "Regelsatz (23 % oder 22 %)"), "fr", List.of("FACTURE (VAT)", "Virement (6)"),
            "es", List.of("FACTURA (VAT)", "Transferencia (6)"), "nl", List.of("FACTUUR (VAT)", "Overschrijving (6)"));
        for (String language : LANGUAGES) {
            FacturxService localized = new FacturxService(Locale.forLanguageTag(language));
            assertSays(austria.get(language), localized.visualizeXmlIntoPdf(invoice(Country.AUSTRIA, Format.EBINTERFACE, false)));
            assertSays(italy.get(language), localized.visualizeXmlIntoPdf(invoice(Country.ITALY, Format.FATTURAPA, false)));
            assertSays(poland.get(language), localized.visualizeXmlIntoPdf(invoice(Country.POLAND, Format.KSEF, false)));
        }
    }

    @Test
    void drawsCreditNotes() throws Exception {
        assertSays(List.of("CREDIT NOTE", "Related document T-0"), draw(invoice(Country.AUSTRIA, Format.EBINTERFACE, true)));
        assertSays(List.of("CREDIT NOTE (TD04)", "Related invoice T-0"), draw(invoice(Country.ITALY, Format.FATTURAPA, true)));
        assertSays(List.of("CORRECTION INVOICE (KOR)", "Corrected invoice T-0", "-PLN 1,237.73"),
            draw(invoice(Country.POLAND, Format.KSEF, true)));
    }

    /** The invoices of one FatturaPA file follow each other, each with its own pages and number. */
    @Test
    void drawsEveryInvoiceOfAFile() throws Exception {
        String invoice = new String(invoice(Country.ITALY, Format.FATTURAPA, false), StandardCharsets.UTF_8);
        String body = invoice.substring(invoice.indexOf("<FatturaElettronicaBody>"), invoice.indexOf("</p:FatturaElettronica>"));
        byte[] pdf = draw(invoice.replace("</p:FatturaElettronica>", body.replace("<Numero>T-1<", "<Numero>T-2<")
            + "</p:FatturaElettronica>"));
        try (var document = Loader.loadPDF(pdf)) {
            assertEquals(2, document.getNumberOfPages());
            for (int page = 1; page <= 2; page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document).replace('\u00a0', ' ');
                // The seller and the buyer are stated once for all of them.
                for (String expected : List.of("T-" + page + " · Page 1 of 1", "Test Seller S.r.l.", "Test Buyer S.r.l.")) {
                    assertTrue(text.contains(expected), text);
                }
            }
        }
    }

    @Test
    void theAmountDueOfAPolishInvoiceFollowsThePayment() throws Exception {
        String invoice = new String(invoice(Country.POLAND, Format.KSEF, false), StandardCharsets.UTF_8);
        String start = "(?s)<Platnosc>.*</Platnosc>";
        assertSays(List.of("Paid −PLN 1,237.73", "Amount due PLN 0.00"), draw(invoice.replaceFirst(start,
            "<Platnosc><Zaplacono>1</Zaplacono><DataZaplaty>2026-12-20</DataZaplaty></Platnosc>")));
        String partly = invoice.replaceFirst(start, "<Platnosc><ZnacznikZaplatyCzesciowej>1</ZnacznikZaplatyCzesciowej><ZaplataCzesciowa>"
            + "<KwotaZaplatyCzesciowej>237.73</KwotaZaplatyCzesciowej><DataZaplatyCzesciowej>2026-12-20</DataZaplatyCzesciowej>"
            + "</ZaplataCzesciowa></Platnosc>");
        assertSays(List.of("Paid −PLN 237.73", "Amount due PLN 1,000.00"), draw(partly));
        assertEquals("1000.00", service.summarize(partly.getBytes(StandardCharsets.UTF_8)).duePayable());
    }

    /** Signatures and values that are no numbers or dates do no harm. */
    @Test
    void drawsInvoicesThatAreNotValid() throws Exception {
        for (byte[] xml : List.of(invoice(Country.AUSTRIA, Format.EBINTERFACE, false), invoice(Country.ITALY, Format.FATTURAPA, false),
            invoice(Country.POLAND, Format.KSEF, false))) {
            String invoice = new String(xml, StandardCharsets.UTF_8);
            assertSays(List.of("T-1", "20 foo"), draw(invoice.replaceAll(">2026-12-20<", ">20 foo<")));
            assertSays(List.of("T-1"), draw(invoice.replaceAll(">[\\d.]+<", "><")));
            assertSays(List.of("T-1", "<b>"), draw(invoice.replaceAll("Consulting day", "&lt;b> **x** {{BT-1}}")));
            String root = invoice.substring(invoice.lastIndexOf("</"));
            assertFalse(text(draw(invoice.replace(root, "<s:Signature xmlns:s=\"http://www.w3.org/2000/09/xmldsig#\"><s:SignatureValue>"
                + "abcdef</s:SignatureValue></s:Signature>" + root))).contains("abcdef"));
            int first = invoice.indexOf('<', invoice.indexOf("?>"));
            draw(invoice.substring(0, invoice.indexOf('>', first) + 1) + root);
        }
    }

    /** Versions without a rule set here are not understood well enough to draw them. */
    @Test
    void refusesVersionsItDoesNotKnow() throws Exception {
        for (byte[] xml : List.of(
            new String(invoice(Country.AUSTRIA, Format.EBINTERFACE, false), StandardCharsets.UTF_8).replace("schema/6p1/", "schema/4p0/").getBytes(StandardCharsets.UTF_8),
            new String(invoice(Country.POLAND, Format.KSEF, false), StandardCharsets.UTF_8)
                .replace("http://crd.gov.pl/wzor/2025/06/25/13775/", "http://crd.gov.pl/wzor/2021/11/29/11089/").getBytes(StandardCharsets.UTF_8))) {
            assertEquals(FacturxException.Code.NO_VISUALIZATION,
                assertThrows(FacturxException.class, () -> service.visualizeXmlIntoPdf(xml)).getCode());
        }
    }

    @Test
    void everyLanguageNamesTheSameFields() {
        var english = NationalPageTexts.load("en");
        for (String language : LANGUAGES) {
            var texts = NationalPageTexts.load(language);
            assertEquals(english.keySet(), texts.keySet(), language);
            texts.forEach((key, text) -> assertFalse(text.toString().isBlank() || text.toString().contains("\ufffd"), language + " " + key));
        }
    }

    private byte[] invoice(Country country, Format format, boolean creditNote) {
        return service.createTestInvoice(new TestInvoice(country, format, Process.NONE, creditNote, "T-1", DAY, "T-0", DAY,
            country.sampleLines(), List.of()));
    }

    private byte[] draw(byte[] xml) {
        return service.visualizeXmlIntoPdf(xml);
    }

    private byte[] draw(String xml) {
        return draw(xml.getBytes(StandardCharsets.UTF_8));
    }

    private static void assertSays(List<String> expected, byte[] pdf) throws IOException {
        String text = text(pdf).replaceAll("\\s+", " ");
        expected.forEach(words -> assertTrue(text.contains(words), words + " in " + text));
    }

    private static String text(byte[] pdf) throws IOException {
        try (var document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document).replace('\u00a0', ' ').replace('\u202f', ' ');
        }
    }
}
