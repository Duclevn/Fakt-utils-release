package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.ByteArrayOutputStream;
import java.io.ByteArrayInputStream;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.WritableByteChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSArray;
import org.apache.pdfbox.cos.COSBase;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSInteger;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.cos.COSObject;
import org.apache.pdfbox.cos.COSString;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.common.PDMetadata;
import org.apache.pdfbox.pdmodel.common.PDNameTreeNode;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.apache.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification;
import org.apache.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile;
import org.apache.pdfbox.pdmodel.font.PDTrueTypeFont;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.PDFont;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.graphics.form.PDFormXObject;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mustangproject.ZUGFeRD.ZUGFeRDExporterFromA3;

class FacturxServiceTest {
    private final FacturxService service = new FacturxService();
    @TempDir
    private Path junitTempDir;

    @Test
    void validatesMalformedXmlAsFatal() {
        ValidationReport report = service.validateXml("<broken>".getBytes(StandardCharsets.UTF_8), "broken.xml");

        assertTrue(report.hasFatalErrors());
    }

    @Test
    void summarizesCiiAndDeterminesVesid() {
        InvoiceSummary summary = service.summarize(validInvoiceXml("INV-1").getBytes(StandardCharsets.UTF_8));

        assertEquals("INV-1", summary.invoiceId());
        assertEquals("Seller", summary.sellerName());
        assertEquals("Buyer", summary.buyerName());
        assertEquals("EUR", summary.currency());
        assertFalse(summary.vesId().isBlank());
    }

    @Test
    void analyzesInteractiveXmlInOneConsistentSnapshot() {
        byte[] xml = validInvoiceXml("INV-ANALYSIS").getBytes(StandardCharsets.UTF_8);

        XmlInvoiceAnalysis analysis = service.analyzeXml(xml);

        assertEquals("INV-ANALYSIS", analysis.summary().invoiceId());
        assertEquals("Seller", analysis.summary().sellerName());
        assertTrue(analysis.cii());
        assertFalse(analysis.ubl());
        assertFalse(analysis.cdar());
        assertNotNull(analysis.peppolEndpoints());
        assertNotNull(analysis.peppolDocumentType());
    }

    @Test
    void visualizesXmlIntoPdf() throws IOException {
        String xml = validInvoiceXml("INV-PDF").replace(">Seller<", ">Sample\tSeller<");
        byte[] pdf = service.visualizeXmlIntoPdf(xml.getBytes(StandardCharsets.UTF_8));

        assertTrue(pdf.length > 0);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("22 Jun 2026"), text);
            assertTrue(text.contains("Sample Seller"), text);
        }
    }

    @Test
    void numbersEveryPageOfTheRendering() throws IOException {
        String xml;
        try (var input = getClass().getResourceAsStream("complete-ubl-invoice.xml")) {
            xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        int start = xml.indexOf("<cac:InvoiceLine>");
        int end = xml.lastIndexOf("</cac:InvoiceLine>") + "</cac:InvoiceLine>".length();
        xml = xml.substring(0, start) + xml.substring(start, end).repeat(20) + xml.substring(end);
        try (PDDocument document = Loader.loadPDF(service.visualizeXmlIntoPdf(xml.getBytes(StandardCharsets.UTF_8)))) {
            int pages = document.getNumberOfPages();
            assertTrue(pages > 1, "pages: " + pages);
            for (int page = 1; page <= pages; page++) {
                PDFTextStripper stripper = new PDFTextStripper();
                stripper.setStartPage(page);
                stripper.setEndPage(page);
                String text = stripper.getText(document);
                assertTrue(text.contains("Page " + page + " of " + pages), text);
            }
        }
    }

    @Test
    void onlyPagesThatAreLookedAtNameTheProgram() throws IOException {
        byte[] xml = validInvoiceXml("INV-MARK").getBytes(StandardCharsets.UTF_8);
        String seen = pageText(service.visualizeXmlIntoPdf(xml));
        assertTrue(seen.contains("Visualized with fakt-utils"), seen);
        assertTrue(seen.contains("Page 1 of 1"), seen);

        for (byte[] sent : List.of(service.convertToFacturx(xml, junitTempDir), service.anonymizeToFacturx(xml, junitTempDir))) {
            String text = pageText(sent);
            assertFalse(text.contains("Visualized with"), text);
            assertTrue(text.contains("Page 1 of 1"), text);
        }
    }

    @Test
    void thePagesAreDrawnInTheLanguageAskedFor() throws IOException {
        byte[] xml = validInvoiceXml("INV-LANG").getBytes(StandardCharsets.UTF_8);
        String english = pageText(service.visualizeXmlIntoPdf(xml));
        assertEquals(english, pageText(new FacturxService(Locale.JAPANESE).visualizeXmlIntoPdf(xml)));
        // Title, amount due, page number, and the footer's note.
        Map<String, List<String>> expected = Map.of(
            "de", List.of("HANDELSRECHNUNG", "FÄLLIGER BETRAG", "Seite 1 von 1", "Visualisiert mit fakt-utils"),
            "fr", List.of("FACTURE COMMERCIALE", "MONTANT À PAYER", "Page 1 sur 1", "Visualisé avec fakt-utils"),
            "es", List.of("FACTURA COMERCIAL", "IMPORTE A PAGAR", "Página 1 de 1", "Visualizado con fakt-utils"),
            "nl", List.of("HANDELSFACTUUR", "TE BETALEN", "Pagina 1 van 1", "Weergegeven met fakt-utils"));
        for (var language : expected.entrySet()) {
            FacturxService localized = new FacturxService(Locale.forLanguageTag(language.getKey()));
            String seen = pageText(localized.visualizeXmlIntoPdf(xml));
            language.getValue().forEach(text -> assertTrue(seen.contains(text), text + " in " + seen));
            for (String word : List.of("Issued", "BILL TO", "Description", "Total excl.", "Amount due", "Germany")) {
                if (!(word.equals("Description") && language.getKey().equals("fr"))) {
                    assertFalse(seen.contains(word), word + " in " + seen);
                }
            }
            for (byte[] sent : List.of(localized.convertToFacturx(xml, junitTempDir),
                localized.anonymizeToFacturx(xml, junitTempDir))) {
                String text = pageText(sent);
                assertTrue(text.contains(language.getValue().get(2)), text);
                assertFalse(text.contains("fakt-utils"), text);
            }
        }
    }

    @Test
    void quantitiesHaveTheDecimalSignAndTheUnitOfTheLanguage() throws IOException {
        byte[] xml;
        try (var input = getClass().getResourceAsStream("complete-ubl-invoice.xml")) {
            xml = input.readAllBytes();
        }
        Map.of("en", "7.5 day", "de", "7,5 Tag", "fr", "7,5 jour", "es", "7,5 día", "nl", "7,5 dag").forEach((language, quantity) -> {
            String text = assertDoesNotThrow(
                () -> pageText(new FacturxService(Locale.forLanguageTag(language)).visualizeXmlIntoPdf(xml)));
            assertTrue(text.contains(quantity), quantity + " in " + text);
        });
    }

    @Test
    void smallNumbersAreWrittenInFull() throws IOException {
        String complete;
        try (var input = getClass().getResourceAsStream("complete-ubl-invoice.xml")) {
            complete = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        FacturxService german = new FacturxService(Locale.GERMAN);
        for (String number : List.of("0.0000001", "0.00000000", "1.10000000000", "1000.000", "-0.00000025")) {
            // The quantity, the base quantity of the price, and a taxable amount in another currency.
            byte[] xml = complete.replace(">7.5</cbc:InvoicedQuantity>", ">" + number + "</cbc:InvoicedQuantity>")
                .replace(">3</cbc:BaseQuantity>", ">" + number + "</cbc:BaseQuantity>")
                .replace("<cbc:TaxableAmount currencyID=\"EUR\">101.01<",
                    "<cbc:TaxableAmount currencyID=\"USD\">" + number + "<")
                .getBytes(StandardCharsets.UTF_8);
            String english = pageText(service.visualizeXmlIntoPdf(xml));
            for (String text : List.of(number + " day", "per " + number + " hour", number + " USD")) {
                assertTrue(english.contains(text), text + " in " + english);
            }
            String comma = number.replace('.', ',');
            String seen = pageText(german.visualizeXmlIntoPdf(xml));
            for (String text : List.of(comma + " Tag", "pro " + comma + " Stunde", comma + " USD")) {
                assertTrue(seen.contains(text), text + " in " + seen);
            }
        }
    }

    @Test
    void aTradingNameThatIsTheNameIsShownOnce() throws IOException {
        String xml;
        try (var input = getClass().getResourceAsStream("complete-ubl-invoice.xml")) {
            xml = new String(input.readAllBytes(), StandardCharsets.UTF_8);
        }
        String different = pageText(service.visualizeXmlIntoPdf(xml.getBytes(StandardCharsets.UTF_8)));
        String same = pageText(service.visualizeXmlIntoPdf(xml.replace("seller-trade", "seller-name")
            .replace("buyer-trade", "buyer-name").getBytes(StandardCharsets.UTF_8)));
        for (String party : List.of("seller", "buyer")) {
            assertTrue(different.contains(party + "-trade"), different);
            assertEquals(different.split(party + "-name", -1).length, same.split(party + "-name", -1).length, same);
        }
    }

    /** The font has one glyph for a space and a no-break space, so the text may come back with either. */
    private static String pageText(byte[] pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf)) {
            return new PDFTextStripper().getText(document).replace('\u00a0', ' ');
        }
    }

    @Test
    void visualizesSupportingDocumentReferencesEvenWhenTheLinkSchemeIsBlocked() throws IOException {
        String xml;
        try (var input = getClass().getResourceAsStream("complete-ubl-invoice.xml")) {
            xml = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                .replace("http://uri-2.example", "ftp://uri-2.example");
        }
        byte[] pdf = service.visualizeXmlIntoPdf(xml.getBytes(StandardCharsets.UTF_8));
        try (PDDocument document = Loader.loadPDF(pdf)) {
            String text = new PDFTextStripper().getText(document);
            assertTrue(text.contains("ftp://uri-2.example"), text);
            List<String> targets = new ArrayList<>();
            for (PDPage page : document.getPages()) {
                for (var annotation : page.getAnnotations()) {
                    if (annotation instanceof PDAnnotationLink link && link.getAction() instanceof PDActionURI uri) {
                        targets.add(uri.getURI());
                    }
                }
            }
            assertTrue(targets.contains("http://uri-1.example"), targets.toString());
            assertFalse(targets.contains("ftp://uri-2.example"), targets.toString());
        }
    }

    @Test
    void reportsXmlTheVisualizerCannotRenderWithAStableMessage() {
        FacturxException error = assertThrows(FacturxException.class,
            () -> service.visualizeXmlIntoPdf("<root/>".getBytes(StandardCharsets.UTF_8)));

        assertEquals("Could not visualize XML into PDF: the visualizer produced no output for this XML. "
            + "It may not be a CII or UBL invoice that it supports.", error.getMessage());
    }

    @Test
    void visualizesUtf16XmlAccordingToItsDeclaredEncoding() {
        byte[] utf16 = withBom(
            validInvoiceXml("INV-UTF16-VISUALIZE").replace("UTF-8", "UTF-16"),
            StandardCharsets.UTF_16LE,
            true);

        byte[] pdf = service.visualizeXmlIntoPdf(utf16);

        assertTrue(pdf.length > 0);
        assertEquals("%PDF", new String(pdf, 0, 4, StandardCharsets.US_ASCII));
    }

    @Test
    void detectsCiiSyntax() {
        assertTrue(service.isCiiSyntax(validInvoiceXml("INV-CII").getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isCiiSyntax("""
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"/>
            """.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void detectsUblSyntax() {
        assertTrue(service.isUblSyntax(convertibleUblInvoiceXml("INV-UBL").getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isUblSyntax(validInvoiceXml("INV-CII").getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isUblSyntax("<broken>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void detectsCdarSyntax() {
        assertTrue(service.isCdarSyntax(cdarXml().getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isCdarSyntax(validInvoiceXml("INV-CII").getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isCdarSyntax("""
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"/>
            """.getBytes(StandardCharsets.UTF_8)));
        assertFalse(service.isCdarSyntax("<broken>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void convertsUblToCiiContentWithoutCreatingTheSuggestedFile() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.ubl.xml");
        byte[] ublXml = ublInvoiceXml(
            "INV-CII-TAB",
            "380",
            "",
            defaultUblTaxSubtotal("S", "20", "", ""),
            defaultUblLine("INV-CII-TAB", "1", "", "", "", "Consulting service", "100.00", ""))
            .getBytes(StandardCharsets.UTF_8);
        Files.write(source, ublXml);

        UblToCiiResult result = service.convertUblToCiiContent(source, ublXml);

        assertEquals(tempDir.resolve("invoice.cii.xml"), result.suggestedOutputPath());
        assertFalse(Files.exists(result.suggestedOutputPath()));
        String cii = new String(result.xml(), StandardCharsets.UTF_8);
        assertTrue(cii.contains("CrossIndustryInvoice"));
        assertTrue(cii.contains("urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"));
        assertTrue(cii.contains("INV-CII-TAB"));
        byte[] mutatedCopy = result.xml();
        mutatedCopy[0] = 0;
        assertTrue(new String(result.xml(), StandardCharsets.UTF_8).startsWith("<?xml"));
    }

    @Test
    void keepsAZeroTaxTotalThroughUblToCiiAndBack() throws Exception {
        // en16931-ubl2cii leaves BT-110 out when it is zero (exempt or reverse charge); the Overview of
        // the converted CII then showed no tax total, and the way back to UBL gave "0" without decimals.
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("exempt.ubl.xml");
        String ubl = ublInvoiceXml(
            "INV-ZERO-TAX",
            "380",
            "",
            defaultUblTaxSubtotal("E", "0", "Exempt", ""),
            defaultUblLine("INV-ZERO-TAX", "1", "", "", "", "Exempt service", "100.00", ""))
            .replaceFirst("<cbc:TaxAmount currencyID=\"EUR\">20.00</cbc:TaxAmount>",
                "<cbc:TaxAmount currencyID=\"EUR\">0.00</cbc:TaxAmount>")
            .replace(">120.00<", ">100.00<");
        byte[] ublXml = ubl.getBytes(StandardCharsets.UTF_8);
        Files.write(source, ublXml);

        String cii = new String(service.convertUblToCiiContent(source, ublXml).xml(), StandardCharsets.UTF_8);
        assertTrue(cii.matches("(?s).*<ram:TaxTotalAmount currencyID=\"EUR\">0\\.00</ram:TaxTotalAmount>.*"), cii);

        Path ciiSource = tempDir.resolve("exempt.cii.xml");
        Files.writeString(ciiSource, cii, StandardCharsets.UTF_8);
        String back = new String(service.convertCiiToUblContent(ciiSource, cii.getBytes(StandardCharsets.UTF_8)).xml(),
            StandardCharsets.UTF_8);
        // The CII-to-UBL converter writes every amount without trailing zeros; what matters is that the total is there.
        assertTrue(back.matches("(?s).*<cac:TaxTotal>\\s*<cbc:TaxAmount currencyID=\"EUR\">0(\\.0+)?</cbc:TaxAmount>.*"), back);

        // A CII that leaves the zero total out still gives a UBL with one.
        String withoutTotal = cii.replaceFirst("\\s*<ram:TaxTotalAmount[^>]*>0\\.00</ram:TaxTotalAmount>", "");
        assertTrue(!withoutTotal.contains("TaxTotalAmount"), withoutTotal);
        String fromBare = new String(service.convertCiiToUblContent(ciiSource,
            withoutTotal.getBytes(StandardCharsets.UTF_8)).xml(), StandardCharsets.UTF_8);
        assertTrue(fromBare.matches("(?s).*<cac:TaxTotal>\\s*<cbc:TaxAmount currencyID=\"EUR\">0(\\.0+)?</cbc:TaxAmount>.*"), fromBare);
    }

    @Test
    void rejectsNonUblInputForUblToCiiConversion() {
        byte[] ciiXml = validInvoiceXml("INV-NOT-UBL").getBytes(StandardCharsets.UTF_8);

        FacturxException exception = assertThrows(FacturxException.class,
            () -> service.convertUblToCiiContent(Path.of("invoice.xml"), ciiXml));

        assertTrue(exception.getMessage().contains("not UBL"));
    }

    @Test
    void convertsCiiToUblNextToSourceInvoice() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.cii");
        byte[] ciiXml = convertibleInvoiceXml("INV-UBL").getBytes(StandardCharsets.UTF_8);
        Files.write(source, ciiXml);

        Path output = service.convertCiiToUbl(source, ciiXml);

        assertEquals(tempDir.resolve("invoice.ubl.xml"), output);
        assertTrue(Files.exists(output));
        String ubl = Files.readString(output, StandardCharsets.UTF_8);
        assertTrue(ubl.contains("Invoice"));
        assertTrue(ubl.contains("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"));
        assertFalse(ubl.contains("SELLER-PRIVATE"));
        assertFalse(ubl.contains("BUYER-PRIVATE"));
        assertFalse(ubl.contains("PAYEE-PRIVATE"));
        assertFalse(ubl.contains("DELIVERY-PRIVATE"));
        ValidationReport report = service.validateXml(Files.readAllBytes(output), output.getFileName().toString(),
            ValidationProfile.FRANCE_CTC);
        assertFalse(report.issues().stream()
            .anyMatch(issue -> issue.code().startsWith("BR-FR-CO-10_")));
    }

    @Test
    void aNonFrenchCiiKeepsEveryIdentifierThroughTheUblConversion() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.cii");
        byte[] ciiXml = convertibleInvoiceXml("INV-NON-FRENCH")
            .replace("<ram:CountryID>FR</ram:CountryID>", "<ram:CountryID>DE</ram:CountryID>")
            .getBytes(StandardCharsets.UTF_8);
        Files.write(source, ciiXml);

        assertFalse(FacturxConversionSupport.isFranceCtcSource(ciiXml));
        String ubl = new String(service.convertCiiToUblContent(source, ciiXml).xml(), StandardCharsets.UTF_8);

        // The France CTC cleaning would drop these unschemed identifiers; nothing French asks for it.
        assertTrue(ubl.contains("SELLER-PRIVATE"), ubl);
        assertTrue(ubl.contains("BUYER-PRIVATE"), ubl);
        assertTrue(ubl.contains("PAYEE-PRIVATE"), ubl);
        assertTrue(ubl.contains("DELIVERY-PRIVATE"), ubl);
        // The UBL goes back to CII with the same invoice and the same identifiers.
        String back = new String(service.convertUblToCiiContent(source, ubl.getBytes(StandardCharsets.UTF_8)).xml(),
            StandardCharsets.UTF_8);
        assertTrue(back.contains("INV-NON-FRENCH"), back);
        assertTrue(back.contains("SELLER-PRIVATE"), back);
        assertTrue(back.contains("BUYER-PRIVATE"), back);
    }

    @Test
    void theFranceCtcCleaningRunsOnlyForAFrenchSource() {
        String plain = convertibleInvoiceXml("INV-MARKERS").replace("FR</ram:CountryID>", "DE</ram:CountryID>");
        assertFalse(FacturxConversionSupport.isFranceCtcSource(plain.getBytes(StandardCharsets.UTF_8)));
        assertFalse(FacturxConversionSupport.isFranceCtcSource("not xml".getBytes(StandardCharsets.UTF_8)));

        // The guideline names France.
        String cius = plain.replace("urn:factur-x.eu:1p0:en16931",
            "urn:cen.eu:en16931:2017#compliant#urn:peppol:france:billing:cius:1.0");
        assertTrue(FacturxConversionSupport.isFranceCtcSource(cius.getBytes(StandardCharsets.UTF_8)));
        String extendedCtc = plain.replace("urn:factur-x.eu:1p0:en16931", "urn:factur-x.eu:1p0:extended-ctc-fr");
        assertTrue(FacturxConversionSupport.isFranceCtcSource(extendedCtc.getBytes(StandardCharsets.UTF_8)));
        // A French party, a French VAT number, a French identifier scheme.
        assertTrue(FacturxConversionSupport.isFranceCtcSource(
            convertibleInvoiceXml("INV-FR-PARTY").getBytes(StandardCharsets.UTF_8)));
        String siren = plain.replace("<ram:ID>SELLER-PRIVATE</ram:ID>", "<ram:ID schemeID=\"0002\">123456789</ram:ID>");
        assertTrue(FacturxConversionSupport.isFranceCtcSource(siren.getBytes(StandardCharsets.UTF_8)));
        String vat = plain.replace("<ram:Name>Seller</ram:Name>",
            "<ram:Name>Seller</ram:Name><ram:SpecifiedTaxRegistration><ram:ID schemeID=\"VA\">FR12345678901"
                + "</ram:ID></ram:SpecifiedTaxRegistration>");
        assertTrue(FacturxConversionSupport.isFranceCtcSource(vat.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void convertsCiiToUblContentWithoutCreatingTheSuggestedFile() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.cii");
        byte[] ciiXml = convertibleInvoiceXml("INV-UBL-TAB").getBytes(StandardCharsets.UTF_8);
        Files.write(source, ciiXml);

        CiiToUblResult result = service.convertCiiToUblContent(source, ciiXml);

        assertEquals(tempDir.resolve("invoice.ubl.xml"), result.suggestedOutputPath());
        assertFalse(Files.exists(result.suggestedOutputPath()));
        String ubl = new String(result.xml(), StandardCharsets.UTF_8);
        assertTrue(ubl.contains("Invoice"));
        assertTrue(ubl.contains("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"));
    }

    @Test
    void rejectsTypedCiiToUblOutputWhenConverterReportsErrors() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice-with-converter-error.cii");
        String paymentCard = "      <ram:SpecifiedTradeSettlementPaymentMeans>\n"
            + "        <ram:TypeCode>48</ram:TypeCode>\n"
            + "        <ram:ApplicableTradeSettlementFinancialCard/>\n"
            + "      </ram:SpecifiedTradeSettlementPaymentMeans>\n";
        String headerTax = "      <ram:ApplicableTradeTax>\n"
            + "        <ram:CalculatedAmount>20.00</ram:CalculatedAmount>\n";
        byte[] ciiXml = convertibleInvoiceXml("INV-CONVERTER-ERROR")
            .replace(headerTax, paymentCard + headerTax)
            .getBytes(StandardCharsets.UTF_8);
        Files.write(source, ciiXml);

        FacturxException failure = assertThrows(
            FacturxException.class,
            () -> service.convertCiiToUblContent(source, ciiXml));

        assertTrue(failure.getMessage().contains("converter reported errors"), failure.getMessage());
        assertFalse(Files.exists(tempDir.resolve("invoice-with-converter-error.ubl.xml")));
    }

    @Test
    void ublSummaryKeepsTheGrandTotalApartFromTheAmountDue() {
        // A 120.00 invoice with 20.00 already paid: BT-112 stays 120.00, BT-115 is 100.00.
        for (String typeCode : new String[] {"380", "381"}) {
            String ubl = ublInvoiceXml(
                "INV-PREPAID-" + typeCode,
                typeCode,
                "",
                defaultUblTaxSubtotal("S", "20", "", ""),
                defaultUblLine("INV-PREPAID-" + typeCode, "1", "", "", "", "Consulting service", "100.00", ""))
                .replace("<cbc:PayableAmount currencyID=\"EUR\">120.00</cbc:PayableAmount>",
                    "<cbc:PrepaidAmount currencyID=\"EUR\">20.00</cbc:PrepaidAmount>"
                        + "<cbc:PayableAmount currencyID=\"EUR\">100.00</cbc:PayableAmount>");

            InvoiceSummary summary = service.summarize(ubl.getBytes(StandardCharsets.UTF_8));

            assertEquals("120.00", summary.grandTotal(), typeCode);
            assertEquals("100.00", summary.duePayable(), typeCode);
        }
    }

    @Test
    void createsSaveTempPdfNextToSourceInvoice() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.pdf");

        Path temp = FacturxPdfContainerSupport.createSaveTempPdf(source);

        try {
            assertEquals(tempDir, temp.getParent());
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    @Test
    void replaceFileOverwritesExistingTarget() throws Exception {
        Path tempDir = testTempDir();
        Path temp = tempDir.resolve("invoice-updated.pdf");
        Path target = tempDir.resolve("invoice.pdf");
        Files.writeString(temp, "updated", StandardCharsets.UTF_8);
        Files.writeString(target, "original", StandardCharsets.UTF_8);

        FacturxService.replaceFile(temp, target);

        assertFalse(Files.exists(temp));
        assertEquals("updated", Files.readString(target, StandardCharsets.UTF_8));
    }

    @Test
    void replaceFileRestoresOriginalWhenReplacementFails() throws Exception {
        Path tempDir = testTempDir();
        Path missingTemp = tempDir.resolve("missing.pdf");
        Path target = tempDir.resolve("invoice.pdf");
        Files.writeString(target, "original", StandardCharsets.UTF_8);

        assertThrows(Exception.class, () -> FacturxService.replaceFile(missingTemp, target));

        assertEquals("original", Files.readString(target, StandardCharsets.UTF_8));
        try (var files = Files.list(tempDir)) {
            assertEquals(1L, files.count());
        }
    }

    @Test
    void publishStagedFileReplacesOrCreatesTheTargetAndKeepsItWhenPublishingFails() throws Exception {
        Path tempDir = testTempDir();
        Path staged = tempDir.resolve("staged.xml");
        Path existing = tempDir.resolve("existing.xml");
        Path created = tempDir.resolve("created.xml");
        Files.writeString(staged, "new", StandardCharsets.UTF_8);
        Files.writeString(existing, "old", StandardCharsets.UTF_8);

        assertThrows(FacturxException.class,
            () -> service.publishStagedFile(tempDir.resolve("missing.xml"), existing));
        assertEquals("old", Files.readString(existing, StandardCharsets.UTF_8));

        service.publishStagedFile(staged, existing);
        assertEquals("new", Files.readString(existing, StandardCharsets.UTF_8));
        assertFalse(Files.exists(staged));

        Files.writeString(staged, "fresh", StandardCharsets.UTF_8);
        service.publishStagedFile(staged, created);
        assertEquals("fresh", Files.readString(created, StandardCharsets.UTF_8));
    }

    @Test
    void overwriteXmlStagesAndReplacesAnExistingInvoice() throws Exception {
        Path invoice = testTempDir().resolve("invoice.xml");
        Files.writeString(invoice, validInvoiceXml("INV-ORIGINAL"), StandardCharsets.UTF_8);

        SaveResult result = service.overwriteXml(
            invoice,
            validInvoiceXml("INV-UPDATED").getBytes(StandardCharsets.UTF_8),
            SaveOptions.ALLOW_INVALID_XML);

        assertEquals(invoice.toAbsolutePath(), result.outputPath());
        assertTrue(Files.readString(invoice, StandardCharsets.UTF_8).contains("INV-UPDATED"));
        try (var files = Files.list(invoice.getParent())) {
            assertFalse(files.anyMatch(path -> path.getFileName().toString().startsWith(".facturx-save-")));
        }
    }

    @Test
    void saveXmlWithoutValidationAtomicallyReplacesExistingOutput() throws Exception {
        Path output = testTempDir().resolve("generated.xml");
        Files.writeString(output, "old output", StandardCharsets.UTF_8);

        service.saveXmlWithoutValidation(output, "new output".getBytes(StandardCharsets.UTF_8));

        assertEquals("new output", Files.readString(output, StandardCharsets.UTF_8));
    }

    @Test
    void writeFullyHandlesPartialChannelWrites() throws Exception {
        byte[] expected = "partial writes are permitted".getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream written = new ByteArrayOutputStream();
        WritableByteChannel channel = new WritableByteChannel() {
            private boolean open = true;

            @Override
            public int write(ByteBuffer source) {
                int count = Math.min(3, source.remaining());
                byte[] chunk = new byte[count];
                source.get(chunk);
                written.writeBytes(chunk);
                return count;
            }

            @Override
            public boolean isOpen() {
                return open;
            }

            @Override
            public void close() {
                open = false;
            }
        };

        FacturxService.writeFully(channel, ByteBuffer.wrap(expected));

        assertArrayEquals(expected, written.toByteArray());
    }

    @Test
    void rejectsPdfOverPageLimitBeforeExtractionOrValidation() throws Exception {
        Path pdf = testTempDir().resolve("too-many-pages.pdf");
        try (PDDocument document = new PDDocument()) {
            for (int index = 0; index <= FacturxService.MAX_PDF_PAGES; index++) {
                document.addPage(new PDPage());
            }
            document.save(pdf.toFile());
        }

        FacturxException openFailure = assertThrows(
            FacturxException.class, () -> service.openWithoutValidation(pdf));
        assertTrue(openFailure.getMessage().contains("page limit"));

        ValidationReport report = service.validatePdf(pdf);
        assertTrue(report.hasFatalErrors());
        assertTrue(report.issues().stream().anyMatch(
            issue -> issue.message().contains("page limit")));
    }

    @Test
    void overwritePdfEnforcesPageLimitBeforeValidatingEditedXml() throws Exception {
        Path pdf = testTempDir().resolve("too-many-pages-before-save.pdf");
        try (PDDocument document = new PDDocument()) {
            for (int index = 0; index <= FacturxService.MAX_PDF_PAGES; index++) {
                document.addPage(new PDPage());
            }
            document.save(pdf.toFile());
        }

        FacturxException failure = assertThrows(
            FacturxException.class,
            () -> service.overwritePdf(pdf, "<broken>".getBytes(StandardCharsets.UTF_8)));

        assertTrue(failure.getMessage().contains("page limit"), failure.getMessage());
    }

    @Test
    void overwritePdfEnforcesSourceSizeBeforeValidatingEditedXml() throws Exception {
        Path pdf = testTempDir().resolve("over-sized-before-save.pdf");
        try (FileChannel channel = FileChannel.open(
            pdf,
            java.nio.file.StandardOpenOption.CREATE,
            java.nio.file.StandardOpenOption.WRITE)) {
            channel.position(FacturxService.MAX_SOURCE_FILE_BYTES);
            channel.write(ByteBuffer.wrap(new byte[] {0}));
        }

        FacturxException failure = assertThrows(
            FacturxException.class,
            () -> service.overwritePdf(pdf, "<broken>".getBytes(StandardCharsets.UTF_8)));

        assertTrue(failure.getMessage().contains("100 MiB limit"), failure.getMessage());
    }

    @Test
    void allowInvalidXmlNeverBypassesAnUnreadablePdfAttachment() throws Exception {
        Path pdf = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-BROKEN-ATTACHMENT"));
        byte[] original = Files.readAllBytes(pdf);

        FacturxException failure = assertThrows(
            FacturxException.class,
            () -> service.overwritePdf(
                pdf,
                "<broken>".getBytes(StandardCharsets.UTF_8),
                SaveOptions.ALLOW_INVALID_XML));

        assertTrue(failure.getMessage().contains("re-embedded PDF")
            || failure.getMessage().contains("embedded Factur-X XML"), failure.getMessage());
        assertArrayEquals(original, Files.readAllBytes(pdf));
    }

    @Test
    void validationRejectsXmlThatExceedsTheConfiguredLimit() {
        byte[] oversizedXml = new byte[(int) FacturxService.MAX_XML_BYTES + 1];

        ValidationReport report = service.validateXml(oversizedXml, "oversized.xml");

        assertTrue(report.hasFatalErrors());
        assertTrue(report.issues().stream().anyMatch(issue -> issue.code().equals("XML-LIMIT")));
    }

    @Test
    void mapsDddEn16931LatestVesidToRegisteredPhiveRules() {
        String xml = validInvoiceXml("CEN-1")
            .replace("urn:factur-x.eu:1p0:en16931", "urn:cen.eu:en16931:2017");

        ValidationReport report = service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "cen-cii.xml");

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && issue.code().equals("VESID")
                && issue.message().equals("eu.cen.en16931:cii:latest")));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().equals("VESID-NOT-REGISTERED")));
    }

    @Test
    void detectsFacturxHybridPdfAndSelectsFacturxValidationRules() throws Exception {
        String xml = mustangInvoiceXml("INV-HYBRID");
        Path pdf = createNonCompliantFacturxPdf(xml);

        FacturxDocument document = service.openWithoutValidation(pdf);
        ValidationReport defaultReport = service.validatePdf(pdf);
        ValidationReport franceCtcReport = service.validatePdf(pdf, ValidationProfile.FRANCE_CTC);
        ValidationReport editedXmlReport = service.validateXmlWithFacturxFormat(
            xml.getBytes(StandardCharsets.UTF_8),
            pdf.getFileName().toString(),
            pdf,
            ValidationProfile.FRANCE_CTC);

        assertEquals(InvoiceSourceType.PDF, document.sourceType());
        assertEquals("cii", document.summary().syntaxId());
        assertEquals("Factur-X EN 16931", document.summary().profileName());
        assertEquals("fr.factur-x:en16931:1.0.9-2", document.summary().vesId());
        assertEquals("Factur-X / ZUGFeRD hybrid PDF", document.formatName());
        assertTrue(defaultReport.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && issue.code().equals("VESID")
                && issue.message().equals("fr.factur-x:en16931:1.0.9-2")), defaultReport.issues().toString());
        assertTrue(franceCtcReport.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE
                && issue.code().equals("COMPLIANCE-VESID")
                && issue.message().equals("fr.factur-x:en16931:1.0.9-2")), franceCtcReport.issues().toString());
        assertTrue(franceCtcReport.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.FR_CTC
                && issue.code().equals("FR-CTC-VESID")
                && issue.message().startsWith("fr.ctc:facturx-en16931:")), franceCtcReport.issues().toString());
        assertFalse(franceCtcReport.issues().stream().anyMatch(issue ->
            issue.message().equals("fr.ctc:cii:1.3.1")), franceCtcReport.issues().toString());
        assertTrue(editedXmlReport.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.FR_CTC
                && issue.artefact().contains("BR-FR-Flux2-Schematron-CII")), editedXmlReport.issues().toString());
        assertFalse(editedXmlReport.issues().stream().anyMatch(issue ->
            issue.artefact().contains("V1.3.1")), editedXmlReport.issues().toString());
    }

    @Test
    void validatesCiiWithFranceCtcProfile() {
        ValidationReport report = service.validateXml(
            validInvoiceXml("FR-CTC-1").getBytes(StandardCharsets.UTF_8),
            "fr-ctc.xml",
            ValidationProfile.FRANCE_CTC);

        assertEquals(1, report.issues().stream()
            .filter(issue -> issue.layer() == ValidationLayer.DDD)
            .count());
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && (issue.code().equals("VESID") || issue.code().equals("DOCUMENT-DETAILS"))));
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && issue.code().startsWith("FR-RFE-")));
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE
                && issue.code().equals("COMPLIANCE-VESID")
                && issue.message().equals("fr.factur-x:en16931:1.0.9-2")));
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.FR_CTC
                && issue.code().equals("FR-CTC-VESID")
                && issue.message().startsWith("fr.ctc:facturx-en16931:")));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.message().equals("fr.ctc:cii:1.3.1")));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().equals("VESID-NOT-REGISTERED")));
    }

    @Test
    void validatesStandaloneXmlWithPhiveWithoutRunningHybridPdfChecks() {
        ValidationReport report = service.validateXmlWithFacturxFormat(
            validInvoiceXml("INV-PHIVE").getBytes(StandardCharsets.UTF_8),
            "factur-x.xml",
            ValidationProfile.DEFAULT);

        assertTrue(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.PHIVE));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.KALTBLUT));
    }

    @Test
    void preservesPhiveFindingsWhenUsingFacturxFormatEntryPoint() {
        String xml = withEmptyHeaderDelivery(mustangInvoiceXml("INV-PHIVE-FINDING"));

        ValidationReport report = service.validateXmlWithFacturxFormat(
            xml.getBytes(StandardCharsets.UTF_8),
            "factur-x.xml",
            ValidationProfile.DEFAULT);

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE
                && issue.code().equals("BR-S-02")), report.issues().toString());
    }

    @Test
    void reportsPdfA3ConformanceFailuresFromKaltblut() throws Exception {
        Path pdf = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-PDFA"));

        ValidationReport report = service.validatePdf(pdf);
        ValidationReport franceCtcReport = service.validatePdf(pdf, ValidationProfile.FRANCE_CTC);

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT
                && issue.blocking()
                && issue.code().startsWith("VERAPDF-")),
            report.issues().toString());
        assertTrue(franceCtcReport.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT
                && issue.blocking()
                && issue.code().startsWith("VERAPDF-")),
            franceCtcReport.issues().toString());
    }

    @Test
    void reportsMissingFacturxXmpMetadata() throws Exception {
        Path pdf = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-XMP"));
        Path withoutXmp = pdf.resolveSibling("invoice-without-xmp.pdf");
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            document.getDocumentCatalog().getCOSObject().removeItem(COSName.METADATA);
            document.save(withoutXmp.toFile());
        }

        ValidationReport report = service.validatePdf(withoutXmp);
        FacturxDocument opened = service.openWithoutValidation(withoutXmp);

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT
            && issue.blocking()
            && issue.code().equals("BR-HYBRID-03")), report.issues().toString());
        assertEquals("Factur-X EN 16931", opened.summary().profileName());
        assertEquals("fr.factur-x:en16931:1.0.9-2", opened.summary().vesId());
    }

    @Test
    void runsKaltblutChecksWhenEmbeddedXmlExtractionFails() throws Exception {
        Path source = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-MALFORMED-XML"));
        Path malformed = source.resolveSibling("invoice-malformed-xml.pdf");
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            PDEmbeddedFilesNameTreeNode embeddedFiles = names.getEmbeddedFiles();
            PDComplexFileSpecification specification = embeddedFiles.getNames().values().stream()
                .findFirst()
                .orElseThrow();
            PDEmbeddedFile replacement = new PDEmbeddedFile(document,
                new ByteArrayInputStream("<broken>".getBytes(StandardCharsets.UTF_8)));
            replacement.setSubtype("text/xml");
            specification.setEmbeddedFile(replacement);
            specification.setEmbeddedFileUnicode(replacement);
            document.save(malformed.toFile());
        }

        ValidationReport report = service.validatePdf(malformed);

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT && issue.code().equals("PDF-XML")),
            report.issues().toString());
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT && issue.code().startsWith("VERAPDF-")),
            report.issues().toString());
    }

    @Test
    void savingUnchangedXmlRepairsMalformedHybridPdfMetadata() throws Exception {
        Path pdf = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-REPAIR"));
        Path malformedXmp = pdf.resolveSibling("invoice-to-repair.pdf");
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            PDMetadata metadata = new PDMetadata(document);
            metadata.importXMPMetadata("<x:xmpmeta><broken>".getBytes(StandardCharsets.UTF_8));
            document.getDocumentCatalog().setMetadata(metadata);
            document.save(malformedXmp.toFile());
        }

        ValidationReport before = service.validatePdf(malformedXmp);
        Path stagedCopy = malformedXmp.resolveSibling(".peppol-utils-copy-repair.pdf");
        Files.copy(malformedXmp, stagedCopy, StandardCopyOption.REPLACE_EXISTING);
        FacturxDocument opened = service.openWithoutValidation(stagedCopy);
        SaveResult result;
        try (PDDocument preview = Loader.loadPDF(malformedXmp.toFile())) {
            result = service.saveInvoice(
                opened,
                opened.originalXml(),
                SaveOptions.ALLOW_INVALID_XML);
        }

        assertTrue(before.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT
                && issue.code().equals("BR-HYBRID-03")), before.issues().toString());
        assertFalse(result.validationReport().issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT && issue.blocking()),
            result.validationReport().issues().toString());
        try (PDDocument repaired = Loader.loadPDF(stagedCopy.toFile())) {
            assertNotNull(repaired.getDocumentCatalog().getMetadata());
            assertFalse(repaired.getDocumentCatalog().getOutputIntents().isEmpty());
            assertNotNull(repaired.getDocument().getTrailer().getDictionaryObject(COSName.ID));
        }
    }

    @Test
    void saveAnywayReembedsWellFormedEmailUriidDespiteXmlFindings() throws Exception {
        String originalXml = mustangInvoiceXml("INV-URIID-EM");
        Path pdf = createNonCompliantFacturxPdf(originalXml);
        String editedXml = withEmptyHeaderDelivery(originalXml.replace(
            "<ram:ID>SELLER-PRIVATE</ram:ID>",
            "<ram:URIUniversalCommunication>"
                + "<ram:URIID schemeID=\"EM\">billing@example.com</ram:URIID>"
                + "</ram:URIUniversalCommunication>"));

        ValidationReport editedReport = service.validateXml(
            editedXml.getBytes(StandardCharsets.UTF_8), "edited.xml");
        assertTrue(editedReport.hasBlockingErrors(), editedReport.summary());

        SaveResult result = service.overwritePdf(
            pdf,
            editedXml.getBytes(StandardCharsets.UTF_8),
            SaveOptions.ALLOW_INVALID_XML);

        String embedded = new String(service.extractPrimaryXml(pdf), StandardCharsets.UTF_8);
        assertTrue(embedded.contains("schemeID=\"EM\""), embedded);
        assertTrue(embedded.contains("billing@example.com"), embedded);
        assertFalse(result.validationReport().issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT && issue.blocking()),
            result.validationReport().issues().toString());
    }

    @Test
    void sanitizesEmptyAcroFormAndUnembeddedStandard14FontsInNestedForms() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("unembedded-fonts.pdf");
        Path sanitized = tempDir.resolve("sanitized-fonts.pdf");
        String sourceText;
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources pageResources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            helvetica.getCOSObject().setItem(COSName.ENCODING, COSName.STANDARD_ENCODING);
            COSArray widths = new COSArray();
            widths.add(COSInteger.get(600));
            helvetica.getCOSObject().setInt(COSName.FIRST_CHAR, 32);
            helvetica.getCOSObject().setInt(COSName.LAST_CHAR, 32);
            helvetica.getCOSObject().setItem(COSName.WIDTHS, widths);
            pageResources.put(COSName.getPDFName("Helv"), helvetica);
            page.setResources(pageResources);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.beginText();
                content.setFont(helvetica, 12);
                content.newLineAtOffset(20, 700);
                content.showText("Page Helvetica");
                content.endText();
            }

            PDFormXObject nestedForm = new PDFormXObject(document);
            PDResources nestedResources = new PDResources();
            PDType1Font timesRoman = new PDType1Font(Standard14Fonts.FontName.TIMES_ROMAN);
            timesRoman.getCOSObject().setItem(COSName.ENCODING, COSName.STANDARD_ENCODING);
            nestedResources.put(COSName.getPDFName("Times"), timesRoman);
            nestedForm.setResources(nestedResources);
            try (var content = nestedForm.getContentStream().createOutputStream()) {
                content.write("BT /Times 12 Tf 20 20 Td (Nested Times) Tj ET"
                    .getBytes(StandardCharsets.US_ASCII));
            }
            pageResources.put(COSName.getPDFName("Nested"), nestedForm);
            try (PDPageContentStream content = new PDPageContentStream(
                document,
                page,
                PDPageContentStream.AppendMode.APPEND,
                true,
                true)) {
                content.drawForm(nestedForm);
            }

            COSDictionary acroForm = new COSDictionary();
            acroForm.setItem(COSName.FIELDS, new COSArray());
            acroForm.setBoolean(COSName.NEED_APPEARANCES, true);
            document.getDocumentCatalog().getCOSObject().setItem(COSName.ACRO_FORM, acroForm);

            PDComplexFileSpecification facturx = new PDComplexFileSpecification();
            facturx.setFile("factur-x.xml");
            facturx.setFileUnicode("factur-x.xml");
            PDEmbeddedFile facturxData = new PDEmbeddedFile(
                document,
                new ByteArrayInputStream("<invoice/>".getBytes(StandardCharsets.UTF_8)));
            facturxData.setSubtype("text/xml");
            facturx.setEmbeddedFile(facturxData);
            facturx.setEmbeddedFileUnicode(facturxData);

            PDComplexFileSpecification unrelated = new PDComplexFileSpecification();
            unrelated.setFile("supporting.bin");
            unrelated.setFileUnicode("supporting.bin");
            PDEmbeddedFile unrelatedData = new PDEmbeddedFile(
                document,
                new ByteArrayInputStream(new byte[] {1, 2, 3}));
            unrelatedData.setSubtype("application/octet-stream");
            unrelated.setEmbeddedFile(unrelatedData);
            unrelated.setEmbeddedFileUnicode(unrelatedData);

            COSArray associatedFiles = new COSArray();
            associatedFiles.add(facturx);
            associatedFiles.add(unrelated);
            document.getDocumentCatalog().getCOSObject().setItem(
                COSName.getPDFName("AF"), associatedFiles);

            PDEmbeddedFilesNameTreeNode embeddedFiles = new PDEmbeddedFilesNameTreeNode();
            PDEmbeddedFilesNameTreeNode child = new PDEmbeddedFilesNameTreeNode();
            Map<String, PDComplexFileSpecification> childNames = new LinkedHashMap<>();
            childNames.put("factur-x.xml", facturx);
            childNames.put("supporting.bin", unrelated);
            child.setNames(childNames);
            List<PDNameTreeNode<PDComplexFileSpecification>> kids = new ArrayList<>();
            kids.add(child);
            embeddedFiles.setKids(kids);
            PDDocumentNameDictionary nameDictionary = new PDDocumentNameDictionary(
                document.getDocumentCatalog());
            nameDictionary.setEmbeddedFiles(embeddedFiles);
            COSDictionary names = nameDictionary.getCOSObject();
            COSDictionary destinations = new COSDictionary();
            COSArray destinationNames = new COSArray();
            destinationNames.add(new COSString("keep-destination"));
            destinationNames.add(COSInteger.get(0));
            destinations.setItem(COSName.NAMES, destinationNames);
            names.setItem(COSName.DESTS, destinations);
            COSDictionary otherNameTree = new COSDictionary();
            otherNameTree.setString("Marker", "preserve");
            names.setItem(COSName.getPDFName("Other"), otherNameTree);

            document.save(source.toFile());
        }

        try (PDDocument before = Loader.loadPDF(source.toFile())) {
            sourceText = new PDFTextStripper().getText(before);
        }

        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);
            document.save(sanitized.toFile());
        }

        try (PDDocument reopened = Loader.loadPDF(sanitized.toFile())) {
            String sanitizedText = new PDFTextStripper().getText(reopened);
            assertEquals(sourceText.trim(), sanitizedText.trim());

            COSDictionary catalog = reopened.getDocumentCatalog().getCOSObject();
            assertNull(catalog.getDictionaryObject(COSName.ACRO_FORM));
            PDFont pageFont = reopened.getPage(0).getResources().getFont(COSName.getPDFName("Helv"));
            assertTrue(pageFont instanceof PDTrueTypeFont);
            PDTrueTypeFont embedded = (PDTrueTypeFont) pageFont;
            assertTrue(embedded.isEmbedded());
            assertEquals(32, embedded.getCOSObject().getInt(COSName.FIRST_CHAR));
            assertEquals(32, embedded.getCOSObject().getInt(COSName.LAST_CHAR));
            assertEquals(
                600,
                asArrayForTest(embedded.getCOSObject().getDictionaryObject(COSName.WIDTHS)).getInt(0));

            PDFormXObject reopenedForm = (PDFormXObject) reopened.getPage(0).getResources()
                .getXObject(COSName.getPDFName("Nested"));
            PDFont nestedFont = reopenedForm.getResources().getFont(COSName.getPDFName("Times"));
            assertTrue(nestedFont instanceof PDTrueTypeFont);
            assertTrue(((PDTrueTypeFont) nestedFont).isEmbedded());

            COSArray retainedAssociatedFiles = asArrayForTest(catalog.getDictionaryObject(COSName.getPDFName("AF")));
            assertNotNull(retainedAssociatedFiles);
            assertEquals(1, retainedAssociatedFiles.size());
            assertEquals(
                "supporting.bin",
                asDictionaryForTest(retainedAssociatedFiles.getObject(0)).getString(COSName.F));

            COSDictionary retainedNames = asDictionaryForTest(catalog.getDictionaryObject(COSName.NAMES));
            assertNotNull(retainedNames);
            assertNotNull(retainedNames.getDictionaryObject(COSName.DESTS));
            assertEquals(
                "preserve",
                asDictionaryForTest(retainedNames.getDictionaryObject(COSName.getPDFName("Other")))
                    .getString("Marker"));
            COSDictionary retainedEmbeddedFilesDictionary = asDictionaryForTest(
                retainedNames.getDictionaryObject(COSName.EMBEDDED_FILES));
            assertNotNull(retainedEmbeddedFilesDictionary);
            PDEmbeddedFilesNameTreeNode retainedEmbeddedFiles = new PDEmbeddedFilesNameTreeNode(
                retainedEmbeddedFilesDictionary);
            Map<String, PDComplexFileSpecification> retainedNamesMap = retainedEmbeddedFiles
                .getKids().get(0).getNames();
            assertFalse(retainedNamesMap.containsKey("factur-x.xml"));
            assertTrue(retainedNamesMap.containsKey("supporting.bin"));
        }
    }

    @Test
    void normalizesUsedPdfDocEncodingToWinAnsiAcrossNestedForms() throws Exception {
        Path source = testTempDir().resolve("pdfdoc-font.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources pageResources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            setPdfDocDegreeAndEacuteEncoding(helvetica);
            pageResources.put(COSName.getPDFName("F"), helvetica);
            page.setResources(pageResources);
            document.addPage(page);

            PDFormXObject nestedForm = new PDFormXObject(document);
            PDResources nestedResources = new PDResources();
            // Share the same source dictionary from the page and the form.
            nestedResources.put(COSName.getPDFName("F"), helvetica);
            nestedForm.setResources(nestedResources);
            try (var content = nestedForm.getContentStream().createOutputStream()) {
                content.write(pdfTextContent("Nested ", (byte) 176, (byte) 233));
            }
            pageResources.put(COSName.getPDFName("Nested"), nestedForm);
            page.setContents(new PDStream(document, new ByteArrayInputStream(
                concatPdfContent(
                    pdfTextContent("Page ", (byte) 176, (byte) 233),
                    "q /Nested Do Q".getBytes(StandardCharsets.US_ASCII))
            )));
            document.save(source.toFile());
        }

        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            String before = new PDFTextStripper().getText(document).trim();

            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            String after = new PDFTextStripper().getText(document).trim();
            assertEquals(before, after);

            PDFont pageFont = document.getPage(0).getResources().getFont(COSName.getPDFName("F"));
            assertTrue(pageFont instanceof PDTrueTypeFont);
            assertTrue(((PDTrueTypeFont) pageFont).isEmbedded());
            assertEquals("WinAnsiEncoding", ((PDTrueTypeFont) pageFont).getEncoding().getEncodingName());
            assertEquals(
                COSName.WIN_ANSI_ENCODING,
                pageFont.getCOSObject().getItem(COSName.ENCODING));

            PDFormXObject nestedForm = (PDFormXObject) document.getPage(0).getResources()
                .getXObject(COSName.getPDFName("Nested"));
            PDFont nestedFont = nestedForm.getResources().getFont(COSName.getPDFName("F"));
            assertTrue(nestedFont instanceof PDTrueTypeFont);
            assertTrue(((PDTrueTypeFont) nestedFont).isEmbedded());
            assertEquals("WinAnsiEncoding", ((PDTrueTypeFont) nestedFont).getEncoding().getEncodingName());
        }
    }

    @Test
    void leavesPdfDocFontUntouchedWhenUsedCodeDiffersFromWinAnsi() throws Exception {
        Path source = testTempDir().resolve("unsafe-pdfdoc-font.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources resources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            COSDictionary encoding = new COSDictionary();
            COSArray differences = new COSArray();
            differences.add(COSInteger.get(24));
            differences.add(COSName.getPDFName("breve"));
            encoding.setItem(COSName.TYPE, COSName.ENCODING);
            encoding.setItem(COSName.DIFFERENCES, differences);
            helvetica.getCOSObject().setItem(COSName.ENCODING, encoding);
            resources.put(COSName.getPDFName("F"), helvetica);
            page.setResources(resources);
            document.addPage(page);
            page.setContents(new PDStream(document, new ByteArrayInputStream(
                pdfTextContent("Unsafe ", (byte) 24))));
            document.save(source.toFile());
        }

        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            PDFont before = document.getPage(0).getResources().getFont(COSName.getPDFName("F"));
            assertTrue(before instanceof PDType1Font);

            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            PDFont after = document.getPage(0).getResources().getFont(COSName.getPDFName("F"));
            assertTrue(after instanceof PDType1Font);
            assertNotNull(asDictionaryForTest(after.getCOSObject().getItem(COSName.ENCODING)));
        }
    }

    @Test
    void inheritsActiveFontIntoFormWithoutLeakingFormState() throws Exception {
        Path source = testTempDir().resolve("inherited-pdfdoc-font.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources pageResources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            COSDictionary encoding = new COSDictionary();
            COSArray differences = new COSArray();
            differences.add(COSInteger.get(24));
            differences.add(COSName.getPDFName("breve"));
            encoding.setItem(COSName.TYPE, COSName.ENCODING);
            encoding.setItem(COSName.DIFFERENCES, differences);
            helvetica.getCOSObject().setItem(COSName.ENCODING, encoding);
            pageResources.put(COSName.getPDFName("F"), helvetica);
            page.setResources(pageResources);
            document.addPage(page);

            PDFormXObject inheritedFontForm = new PDFormXObject(document);
            inheritedFontForm.setResources(new PDResources());
            try (var content = inheritedFontForm.getContentStream().createOutputStream()) {
                content.write(inheritedFormTextContent((byte) 24));
            }
            pageResources.put(COSName.getPDFName("Inherited"), inheritedFontForm);
            page.setContents(new PDStream(document, new ByteArrayInputStream(
                concatPdfContent(
                    "BT /F 12 Tf 20 700 Td (Caller) Tj ET q /Inherited Do Q"
                        .getBytes(StandardCharsets.US_ASCII),
                    new byte[0])
            )));
            document.save(source.toFile());
        }

        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            PDFont pageFont = document.getPage(0).getResources().getFont(COSName.getPDFName("F"));
            assertTrue(pageFont instanceof PDType1Font);
            assertNotNull(asDictionaryForTest(pageFont.getCOSObject().getItem(COSName.ENCODING)));
        }
    }

    @Test
    void rescansSharedFormForEachInheritedFontContext() throws Exception {
        Path source = testTempDir().resolve("shared-inherited-fonts.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources pageResources = new PDResources();

            PDType1Font safeFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            setPdfDocDegreeAndEacuteEncoding(safeFont);
            pageResources.put(COSName.getPDFName("Safe"), safeFont);

            PDType1Font unsafeFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            COSDictionary unsafeEncoding = new COSDictionary();
            COSArray unsafeDifferences = new COSArray();
            unsafeDifferences.add(COSInteger.get(24));
            unsafeDifferences.add(COSName.getPDFName("breve"));
            unsafeEncoding.setItem(COSName.TYPE, COSName.ENCODING);
            unsafeEncoding.setItem(COSName.DIFFERENCES, unsafeDifferences);
            unsafeFont.getCOSObject().setItem(COSName.ENCODING, unsafeEncoding);
            pageResources.put(COSName.getPDFName("Unsafe"), unsafeFont);

            PDFormXObject sharedForm = new PDFormXObject(document);
            sharedForm.setResources(new PDResources());
            try (var content = sharedForm.getContentStream().createOutputStream()) {
                content.write(inheritedFormTextContent((byte) 24));
            }
            pageResources.put(COSName.getPDFName("Shared"), sharedForm);
            page.setResources(pageResources);
            document.addPage(page);

            page.setContents(new PDStream(document, new ByteArrayInputStream(
                sharedFormInvocationContent())));
            document.save(source.toFile());
        }

        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            PDFont safeAfter = document.getPage(0).getResources().getFont(COSName.getPDFName("Safe"));
            PDFont unsafeAfter = document.getPage(0).getResources().getFont(COSName.getPDFName("Unsafe"));
            assertTrue(safeAfter instanceof PDTrueTypeFont);
            assertTrue(unsafeAfter instanceof PDType1Font);
        }
    }

    @Test
    void leavesFontsUntouchedWhenExtGStateFontCannotBeResolved() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources resources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            setPdfDocDegreeAndEacuteEncoding(helvetica);
            resources.put(COSName.getPDFName("F"), helvetica);
            page.setResources(resources);
            document.addPage(page);
            page.setContents(new PDStream(document, new ByteArrayInputStream(
                "BT /F 12 Tf 20 700 Td (Safe) Tj ET /Missing gs"
                    .getBytes(StandardCharsets.US_ASCII))));

            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            assertTrue(page.getResources().getFont(COSName.getPDFName("F")) instanceof PDType1Font);
        }
    }

    @Test
    void leavesFontsUntouchedWhenTextFontStateCannotBeResolved() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            PDResources resources = new PDResources();
            PDType1Font helvetica = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            setPdfDocDegreeAndEacuteEncoding(helvetica);
            resources.put(COSName.getPDFName("Safe"), helvetica);
            page.setResources(resources);
            document.addPage(page);
            page.setContents(new PDStream(document, new ByteArrayInputStream(
                ("BT /Safe 12 Tf 20 700 Td (Safe) Tj ET "
                    + "BT /Missing 12 Tf 20 650 Td (Unknown) Tj ET")
                    .getBytes(StandardCharsets.US_ASCII))));

            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            assertTrue(page.getResources().getFont(COSName.getPDFName("Safe")) instanceof PDType1Font);
        }
    }

    @Test
    void doesNotRemoveAcroFormWhenWidgetAnnotationExists() throws Exception {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            COSArray annotations = new COSArray();
            COSDictionary widget = new COSDictionary();
            widget.setItem(COSName.SUBTYPE, COSName.getPDFName("Widget"));
            annotations.add(widget);
            page.getCOSObject().setItem(COSName.ANNOTS, annotations);
            document.addPage(page);

            COSDictionary acroForm = new COSDictionary();
            acroForm.setItem(COSName.FIELDS, new COSArray());
            acroForm.setBoolean(COSName.NEED_APPEARANCES, true);
            document.getDocumentCatalog().getCOSObject().setItem(COSName.ACRO_FORM, acroForm);

            FacturxPdfRepairSupport.sanitizePdfForReembedding(document);

            assertNotNull(document.getDocumentCatalog().getCOSObject()
                .getDictionaryObject(COSName.ACRO_FORM));
        }
    }

    @Test
    void skipsKaltblutWhenValidatingStandaloneXmlWithFranceCtcProfile() {
        ValidationReport report = service.validateXmlWithFacturxFormat(
            validInvoiceXml("INV-FRANCE-CTC").getBytes(StandardCharsets.UTF_8),
            "factur-x.xml",
            ValidationProfile.FRANCE_CTC);

        assertTrue(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.FR_CTC));
        assertFalse(report.issues().stream().anyMatch(issue -> issue.layer() == ValidationLayer.KALTBLUT));
    }

    @Test
    void displaysKaltblutSourceFilenameAsValidationContext() {
        ValidationIssue issue = new ValidationIssue(
            Severity.FATAL,
            ValidationLayer.KALTBLUT,
            "KALTBLUT-ERROR",
            "PDF validation failed.",
            "ZUGFeRD-Example.pdf");

        assertEquals("PDF / embedded XML check", issue.displayLocation());
    }

    @Test
    void preservesSpecificXmlValidationLocationForDisplay() {
        ValidationIssue issue = new ValidationIssue(
            Severity.FATAL,
            ValidationLayer.PHIVE,
            "BR-CO-10",
            "Business rule failed.",
            "/rsm:CrossIndustryInvoice/ram:SupplyChainTradeTransaction");

        assertEquals("/rsm:CrossIndustryInvoice/ram:SupplyChainTradeTransaction", issue.displayLocation());
    }

    @Test
    void preservesPhiveSchematronElementXPathTestSourceAndArtefact() {
        String xml = convertibleInvoiceXml("INV-DETAILS");

        ValidationReport report = service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "invoice.xml");
        ValidationIssue issue = report.issues().stream()
            .filter(candidate -> candidate.layer() == ValidationLayer.PHIVE)
            .filter(candidate -> !report.detailsFor(candidate).test().isBlank())
            .findFirst()
            .orElseThrow(() -> new AssertionError(report.issues().toString()));
        ValidationIssueDetails details = report.detailsFor(issue);

        assertTrue(issue.location().startsWith("/rsm:CrossIndustryInvoice"), issue.location());
        assertFalse(issue.artefact().isBlank());
        assertTrue(details.sourceLocation().contains("invoice.xml"), details.sourceLocation());
        assertFalse(details.test().isBlank());
    }

    @Test
    void displaysPhiveSourceFilenameAsRuleContext() {
        ValidationIssue countryCodeIssue = new ValidationIssue(
            Severity.FATAL,
            ValidationLayer.PHIVE,
            "BR-CL-14",
            "[BR-CL-14]-Country codes in an invoice MUST be coded using ISO code list 3166-1",
            "facturx_BR_FR_error.xml");
        ValidationIssue franceBusinessTermIssue = new ValidationIssue(
            Severity.WARNING,
            ValidationLayer.PHIVE,
            "BR-FR-05_BT-22_PMD",
            "BR-FR-05/BT-22 : La mention relative aux penalites de retard (code PMD) est absente.",
            "facturx_BR_FR_error.xml");

        assertEquals("Code list ISO 3166-1", countryCodeIssue.displayLocation());
        assertEquals("Business term BT-22", franceBusinessTermIssue.displayLocation());
    }

    @Test
    void opensStandaloneXmlInvoice() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        Files.writeString(xml, validInvoiceXml("XML-1"), StandardCharsets.UTF_8);

        FacturxDocument document = service.open(xml);

        assertEquals(InvoiceSourceType.XML, document.sourceType());
        assertEquals("XML-1", document.summary().invoiceId());
        assertFalse(document.hasPdfView());
    }

    @Test
    void opensStandaloneXmlInvoiceWithoutValidation() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        Files.writeString(xml, validInvoiceXml("XML-NOVAL"), StandardCharsets.UTF_8);

        FacturxDocument document = service.openWithoutValidation(xml);

        assertEquals(InvoiceSourceType.XML, document.sourceType());
        assertEquals("XML-NOVAL", document.summary().invoiceId());
        assertTrue(document.validationReport().issues().isEmpty());
    }

    @Test
    void opensStandaloneXmlWithItsAnalysisFromOneParse() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        Files.writeString(xml, validInvoiceXml("XML-ANALYZED"), StandardCharsets.UTF_8);

        OpenedXmlInvoice opened = service.openXmlWithAnalysis(xml);
        FacturxDocument expected = service.openWithoutValidation(xml);

        FacturxDocument document = opened.document();
        assertEquals(expected.sourcePath(), document.sourcePath());
        assertEquals(InvoiceSourceType.XML, document.sourceType());
        assertArrayEquals(expected.originalXml(), document.originalXml());
        assertEquals(expected.originalXmlText(), document.originalXmlText());
        assertEquals(expected.summary(), document.summary());
        assertEquals(expected.vesId(), document.vesId());
        assertTrue(document.validationReport().issues().isEmpty());
        assertEquals(service.analyzeXml(Files.readAllBytes(xml)), opened.analysis());
        assertSame(document.summary(), opened.analysis().summary());

        Path pdf = tempDir.resolve("invoice.pdf");
        Files.write(pdf, new byte[] {1});
        assertThrows(FacturxException.class, () -> service.openXmlWithAnalysis(pdf));
    }

    @Test
    void normalizesUtf16AndSingleByteEditorXmlToUtf8() throws Exception {
        Path tempDir = testTempDir();
        String unicodeInvoice = validInvoiceXml("INV-É").replace("<ram:Name>Seller</ram:Name>",
            "<ram:Name>Société Éclair</ram:Name>").replace("<ram:Name>Buyer</ram:Name>",
                "<ram:Name>München Käufer</ram:Name>");
        byte[] utf16le = withBom(unicodeInvoice.replace("UTF-8", "UTF-16"), StandardCharsets.UTF_16LE, true);
        Path utf16File = tempDir.resolve("invoice.cii.xml");
        Files.write(utf16File, utf16le);

        FacturxDocument document = service.openWithoutValidation(utf16File);

        assertArrayEquals(utf16le, document.originalXml());
        assertTrue(document.originalXmlText().contains("Société Éclair"));
        assertTrue(document.originalXmlText().contains("encoding=\"UTF-8\""));
        assertEquals("INV-É", service.summarize(document.originalXmlText().getBytes(StandardCharsets.UTF_8)).invoiceId());

        Path utf16BeFile = tempDir.resolve("invoice-be.xml");
        Files.write(utf16BeFile, withBom(unicodeInvoice.replace("UTF-8", "UTF-16"), StandardCharsets.UTF_16BE, false));
        assertTrue(service.openWithoutValidation(utf16BeFile).originalXmlText().contains("München Käufer"));

        Path latinFile = tempDir.resolve("invoice.ubl.xml");
        String latin = validInvoiceXml("INV-À").replace("UTF-8", "ISO-8859-1")
            .replace("<ram:Name>Seller</ram:Name>", "<ram:Name>Société À</ram:Name>");
        Files.write(latinFile, latin.getBytes(StandardCharsets.ISO_8859_1));
        assertTrue(service.openWithoutValidation(latinFile).originalXmlText().contains("Société À"));
    }

    @Test
    void openingAPdfReportsTheSameFindingsAsValidatingItAgain() throws Exception {
        Path pdf = testTempDir().resolve("open-validates-once.pdf");
        byte[] xml = mustangInvoiceXml("INV-OPEN-ONCE").getBytes(StandardCharsets.UTF_8);
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PDComplexFileSpecification specification = new PDComplexFileSpecification();
            specification.setFile("factur-x.xml");
            specification.setFileUnicode("factur-x.xml");
            try (ByteArrayInputStream input = new ByteArrayInputStream(xml)) {
                PDEmbeddedFile embeddedFile = new PDEmbeddedFile(document, input);
                embeddedFile.setSubtype("text/xml");
                specification.setEmbeddedFile(embeddedFile);
                specification.setEmbeddedFileUnicode(embeddedFile);
            }
            PDEmbeddedFilesNameTreeNode embeddedFiles = new PDEmbeddedFilesNameTreeNode();
            embeddedFiles.setNames(java.util.Map.of("factur-x.xml", specification));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(embeddedFiles);
            document.getDocumentCatalog().setNames(names);
            document.save(pdf.toFile());
        }

        FacturxDocument opened = service.open(pdf);
        ValidationReport again = service.validatePdf(pdf);

        assertEquals(InvoiceSourceType.PDF, opened.sourceType());
        assertEquals("INV-OPEN-ONCE", opened.summary().invoiceId());
        assertFalse(opened.validationReport().issues().isEmpty());
        assertEquals(again.issues().toString(), opened.validationReport().issues().toString());
    }

    @Test
    void extractsUtf16XmlFromCanonicalAssociatedFileFallback() throws Exception {
        Path pdf = testTempDir().resolve("utf16-associated-file.pdf");
        byte[] xml = withBom(
            mustangInvoiceXml("INV-UTF16-AF").replace("UTF-8", "UTF-16"),
            StandardCharsets.UTF_16LE,
            true);
        try (PDDocument document = new PDDocument()) {
            document.addPage(new PDPage());
            PDComplexFileSpecification specification = new PDComplexFileSpecification();
            specification.setFile("factur-x.xml");
            specification.setFileUnicode("factur-x.xml");
            try (ByteArrayInputStream input = new ByteArrayInputStream(xml)) {
                PDEmbeddedFile embeddedFile = new PDEmbeddedFile(document, input);
                embeddedFile.setSubtype("text/xml");
                specification.setEmbeddedFile(embeddedFile);
                specification.setEmbeddedFileUnicode(embeddedFile);
            }
            PDEmbeddedFilesNameTreeNode embeddedFiles = new PDEmbeddedFilesNameTreeNode();
            embeddedFiles.setNames(java.util.Map.of("factur-x.xml", specification));
            PDDocumentNameDictionary names = new PDDocumentNameDictionary(document.getDocumentCatalog());
            names.setEmbeddedFiles(embeddedFiles);
            document.getDocumentCatalog().setNames(names);
            org.apache.pdfbox.cos.COSArray associatedFiles = new org.apache.pdfbox.cos.COSArray();
            associatedFiles.add(specification.getCOSObject());
            document.getDocumentCatalog().getCOSObject().setItem(
                org.apache.pdfbox.cos.COSName.getPDFName("AF"), associatedFiles);
            document.save(pdf.toFile());
        }

        assertArrayEquals(xml, service.extractPrimaryXml(pdf));
    }

    @Test
    void acceptsCompoundXmlNamesAndRejectsBareSyntaxSuffixes() throws Exception {
        Path tempDir = testTempDir();
        Path accepted = tempDir.resolve("invoice.ubl.xml");
        Files.writeString(accepted, validInvoiceXml("XML-COMPOUND"), StandardCharsets.UTF_8);
        assertEquals("XML-COMPOUND", service.openWithoutValidation(accepted).summary().invoiceId());

        Path rejected = tempDir.resolve("invoice.cii");
        Files.writeString(rejected, validInvoiceXml("XML-REJECT"), StandardCharsets.UTF_8);
        FacturxException exception = assertThrows(FacturxException.class, () -> service.open(rejected));
        assertTrue(exception.getMessage().contains("standalone .xml"));
    }

    @Test
    void blocksInvalidStandaloneXmlSaveByDefault() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        String original = validInvoiceXml("XML-STRICT");
        byte[] invalidXml = "<broken>".getBytes(StandardCharsets.UTF_8);
        Files.writeString(xml, original, StandardCharsets.UTF_8);
        FacturxDocument document = service.open(xml);

        assertThrows(FacturxException.class, () -> service.saveInvoice(document, invalidXml));

        assertEquals(original, Files.readString(xml, StandardCharsets.UTF_8));
    }

    @Test
    void validatorBackedXmlSaveWritesExactlyTheBytesItValidated() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        String original = validInvoiceXml("XML-VALIDATOR-ORIGINAL");
        Files.writeString(xml, original, StandardCharsets.UTF_8);
        byte[] edited = validInvoiceXml("XML-VALIDATOR-EDITED").getBytes(StandardCharsets.UTF_8);
        byte[] expected = edited.clone();
        List<String> systemIds = new ArrayList<>();
        ValidationReport clean = new ValidationReport();

        SaveResult saved = service.overwriteXml(xml, edited, SaveOptions.STRICT, (candidate, systemId) -> {
            assertArrayEquals(expected, candidate);
            systemIds.add(systemId);
            // Neither the validator nor the caller can change what is written.
            candidate[0] = 'X';
            edited[0] = 'Y';
            return clean;
        });

        assertSame(clean, saved.validationReport());
        assertEquals(List.of("invoice.xml"), systemIds);
        assertArrayEquals(expected, Files.readAllBytes(xml));

        ValidationReport blocking = new ValidationReport();
        blocking.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-01", "Blocked.", "/Invoice");
        byte[] next = validInvoiceXml("XML-VALIDATOR-BLOCKED").getBytes(StandardCharsets.UTF_8);
        assertThrows(FacturxException.class,
            () -> service.overwriteXml(xml, next, SaveOptions.STRICT, (candidate, systemId) -> blocking));
        assertThrows(FacturxException.class,
            () -> service.overwriteXml(xml, next, SaveOptions.STRICT, (candidate, systemId) -> null));
        assertThrows(FacturxException.class,
            () -> service.overwriteXml(xml, next, SaveOptions.STRICT, null));
        assertArrayEquals(expected, Files.readAllBytes(xml));

        service.overwriteXml(xml, next, SaveOptions.ALLOW_INVALID_XML, (candidate, systemId) -> blocking);
        assertArrayEquals(next, Files.readAllBytes(xml));
    }

    @Test
    void savesInvalidStandaloneXmlWhenExplicitlyAllowed() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        byte[] invalidXml = "<broken>".getBytes(StandardCharsets.UTF_8);
        Files.writeString(xml, validInvoiceXml("XML-ALLOW-INVALID"), StandardCharsets.UTF_8);
        FacturxDocument document = service.open(xml);

        SaveResult result = service.saveInvoice(document, invalidXml, SaveOptions.ALLOW_INVALID_XML);

        assertEquals(xml, result.outputPath());
        assertTrue(result.validationReport().hasFatalErrors());
        assertEquals("<broken>", Files.readString(xml, StandardCharsets.UTF_8));
    }

    @Test
    void allowsWellFormedXmlWithSchemaOrBusinessRuleFindingsWhenExplicitlyAllowed() throws Exception {
        Path tempDir = testTempDir();
        Path xml = tempDir.resolve("invoice.xml");
        String original = validInvoiceXml("XML-ALLOW-FINDINGS");
        String edited = withEmptyHeaderDelivery(mustangInvoiceXml("XML-ALLOW-FINDINGS-EDITED"));
        Files.writeString(xml, original, StandardCharsets.UTF_8);
        FacturxDocument document = service.open(xml);

        SaveResult result = service.saveInvoice(
            document,
            edited.getBytes(StandardCharsets.UTF_8),
            SaveOptions.ALLOW_INVALID_XML);

        assertEquals(xml.toAbsolutePath(), result.outputPath());
        assertTrue(result.validationReport().hasBlockingErrors(), result.validationReport().summary());
        assertTrue(Files.readString(xml, StandardCharsets.UTF_8).contains("XML-ALLOW-FINDINGS-EDITED"));
    }

    @Test
    void classifiesPdfaAndHybridContainerFindingsForMetadataRepairRetry() {
        ValidationIssue pdfa = new ValidationIssue(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "VERAPDF-6.2.11-1",
            "Output intent is missing.",
            "/root/document[0]/Catalog[0]",
            "Kaltblut veraPDF PDF/A");
        ValidationIssue hybrid = new ValidationIssue(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "BR-HYBRID-03",
            "Factur-X XMP metadata is invalid.",
            "/root/document[0]/Catalog[0]",
            "Kaltblut BR-HYBRID");
        ValidationIssue signature = new ValidationIssue(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "VERAPDF-6.4.3-1",
            "Signature digest is invalid.",
            "/root/document[0]/AcroForm[0]/formFields[0]",
            "Kaltblut veraPDF PDF/A");

        assertTrue(FacturxPdfContainerSupport.isRepairableContainerFinding(pdfa));
        assertTrue(FacturxPdfContainerSupport.isRepairableContainerFinding(hybrid));
        assertFalse(FacturxPdfContainerSupport.isRepairableContainerFinding(signature));
    }

    @Test
    void allowsSchematronOnlySaveButStillRejectsMalformedXml() throws Exception {
        Path tempDir = testTempDir();
        Path source = tempDir.resolve("invoice.xml");
        Path output = tempDir.resolve("invoice-copy.xml");
        String schematronInvalid = withEmptyHeaderDelivery(mustangInvoiceXml("XML-SCHEMATRON-ONLY"));
        Files.writeString(source, validInvoiceXml("XML-SCHEMATRON-SOURCE"), StandardCharsets.UTF_8);

        SaveResult overwritten = service.overwriteXml(
            source,
            schematronInvalid.getBytes(StandardCharsets.UTF_8),
            SaveOptions.ALLOW_INVALID_SCHEMATRON);
        assertTrue(overwritten.validationReport().issues().stream().anyMatch(issue ->
            !overwritten.validationReport().detailsFor(issue).test().isBlank()));
        assertEquals(schematronInvalid, Files.readString(source, StandardCharsets.UTF_8));

        SaveResult copied = service.saveXml(
            output,
            schematronInvalid.getBytes(StandardCharsets.UTF_8),
            SaveOptions.ALLOW_INVALID_SCHEMATRON,
            ValidationProfile.DEFAULT);
        assertTrue(copied.validationReport().issues().stream().anyMatch(issue ->
            !copied.validationReport().detailsFor(issue).test().isBlank()));

        byte[] malformed = "<broken>".getBytes(StandardCharsets.UTF_8);
        assertThrows(FacturxException.class, () -> service.overwriteXml(
            source, malformed, SaveOptions.ALLOW_INVALID_SCHEMATRON));
        assertThrows(FacturxException.class, () -> service.saveXml(
            output, malformed, SaveOptions.ALLOW_INVALID_SCHEMATRON, ValidationProfile.DEFAULT));
    }

    @Test
    void unsignedFacturxRecoveryRemovesSignaturesAndPreservesSource() throws Exception {
        String originalXml = mustangInvoiceXml("INV-UNSIGNED-RECOVERY");
        Path signed = addPlaceholderSignature(createNonCompliantFacturxPdf(originalXml));
        byte[] originalPdf = Files.readAllBytes(signed);
        assertTrue(service.hasPdfDigitalSignature(signed));

        Path output = signed.resolveSibling("invoice-invalid.pdf");
        String editedXml = originalXml.replace("INV-UNSIGNED-RECOVERY", "INV-UNSIGNED-EDITED");
        SaveResult result = service.saveUnsignedFacturxCopy(
            signed,
            editedXml.getBytes(StandardCharsets.UTF_8),
            output,
            SaveOptions.ALLOW_INVALID_SCHEMATRON);

        assertEquals(output.toAbsolutePath().normalize(), result.outputPath());
        assertFalse(service.hasPdfDigitalSignature(output));
        assertArrayEquals(originalPdf, Files.readAllBytes(signed));
        assertTrue(new String(service.extractPrimaryXml(output), StandardCharsets.UTF_8)
            .contains("INV-UNSIGNED-EDITED"));
        try (PDDocument document = Loader.loadPDF(output.toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            assertNull(catalog.getDictionaryObject(COSName.getPDFName("Perms")));
            COSDictionary acroForm = asDictionaryForTest(
                catalog.getDictionaryObject(COSName.getPDFName("AcroForm")));
            assertTrue(acroForm == null
                || asArrayForTest(acroForm.getDictionaryObject(COSName.getPDFName("Fields"))) == null
                || asArrayForTest(acroForm.getDictionaryObject(COSName.getPDFName("Fields"))).size() == 0);
        }
    }

    @Test
    void unsignedRecoveryRejectsMalformedXmlAndPreservesExistingTarget() throws Exception {
        Path signed = addPlaceholderSignature(
            createNonCompliantFacturxPdf(mustangInvoiceXml("INV-UNSIGNED-MALFORMED")));
        Path output = signed.resolveSibling("pre-existing-invalid.pdf");
        byte[] sentinel = "pre-existing output".getBytes(StandardCharsets.UTF_8);
        Files.write(output, sentinel);

        assertThrows(
            FacturxException.class,
            () -> service.saveUnsignedFacturxCopy(
                signed,
                "<broken>".getBytes(StandardCharsets.UTF_8),
                output,
                SaveOptions.ALLOW_INVALID_SCHEMATRON));

        assertArrayEquals(sentinel, Files.readAllBytes(output));
    }

    @Test
    void unsignedRecoveryRejectsSameFileWithoutChangingSignedSource() throws Exception {
        Path signed = addPlaceholderSignature(
            createNonCompliantFacturxPdf(mustangInvoiceXml("INV-UNSIGNED-SAME-FILE")));
        byte[] original = Files.readAllBytes(signed);

        assertThrows(
            FacturxException.class,
            () -> service.saveUnsignedFacturxCopy(
                signed,
                mustangInvoiceXml("INV-UNSIGNED-SAME-FILE-EDITED").getBytes(StandardCharsets.UTF_8),
                signed,
                SaveOptions.ALLOW_INVALID_SCHEMATRON));

        assertArrayEquals(original, Files.readAllBytes(signed));
    }

    @Test
    void signedRecoveryClassifierRejectsMixedUnrelatedBlockers() {
        ValidationReport eligible = new ValidationReport();
        eligible.add(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "VERAPDF-6.4.3-1",
            "signature digest failure",
            "/root/document[0]/AcroForm[0]/formFields[0]");
        eligible.add(
            Severity.ERROR,
            ValidationLayer.FR_CTC,
            "BR-FR-CO-03",
            "business rule",
            "invoice.xml",
            "",
            new ValidationIssueDetails("invoice.xml", "not($typeCode = '262')", "fatal"));
        assertTrue(FacturxPdfContainerSupport.isEligibleSignedRecovery(eligible));

        ValidationReport mixed = new ValidationReport();
        mixed.add(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "VERAPDF-6.4.3-1",
            "signature digest failure",
            "/root/document[0]/AcroForm[0]/formFields[0]");
        mixed.add(
            Severity.ERROR,
            ValidationLayer.KALTBLUT,
            "BR-HYBRID-03",
            "unrelated container failure",
            "/root/document[0]/Catalog[0]");
        assertFalse(FacturxPdfContainerSupport.isEligibleSignedRecovery(mixed));
    }

    @Test
    void unsignedSourceFailureDoesNotBecomeSignedPdfRecoveryFailure() throws Exception {
        Path pdf = createNonCompliantFacturxPdf(mustangInvoiceXml("INV-UNSIGNED-FAILURE"));

        FacturxException failure = assertThrows(
            FacturxException.class,
            () -> service.overwritePdf(
                pdf,
                "<broken>".getBytes(StandardCharsets.UTF_8),
                SaveOptions.ALLOW_INVALID_XML));

        assertFalse(failure instanceof SignedPdfSaveException);
    }

    @Test
    void validatesOfficialFacturxSampleWithKaltblutWhenAvailable() {
        Path sample = samplePdf();
        Assumptions.assumeTrue(Files.exists(sample),
            "Set -Dfacturx.sample.pdf=<path> to run the official sample test.");

        byte[] extracted = service.extractPrimaryXml(sample);
        ValidationReport report = service.validatePdf(sample);

        assertTrue(extracted.length > 0);
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT
                && issue.code().equals("BR-HYBRID-01")), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.KALTBLUT && issue.blocking()), report.issues().toString());
    }

    @Test
    void reembedsEditedXmlInOfficialSampleCopyWhenAvailable() throws Exception {
        Path sample = samplePdf();
        Assumptions.assumeTrue(Files.exists(sample),
            "Set -Dfacturx.sample.pdf=<path> to run the official sample test.");

        Path tempDir = testTempDir();
        Path copy = tempDir.resolve("sample.pdf");
        Files.copy(sample, copy);
        FacturxDocument document = service.open(copy);
        String edited = document.originalXmlText().replace(document.summary().invoiceId(), "INV-EDITED");

        SaveResult result = service.saveInvoice(document, edited.getBytes(StandardCharsets.UTF_8));

        assertEquals(copy, result.outputPath());
        String extracted = new String(service.extractPrimaryXml(copy), StandardCharsets.UTF_8);
        assertTrue(extracted.contains("INV-EDITED"));
        assertFalse(result.validationReport().hasFatalErrors(), result.validationReport().summary());
    }

    @Test
    void savesEditedXmlInFrenchPilotSampleWhenMustangCannotRewritePdf() throws Exception {
        Path sample = frenchPilotSamplePdf();
        Assumptions.assumeTrue(Files.exists(sample),
            "Set -Dfacturx.french-pilot.sample.pdf=<path> to run the French pilot sample test.");

        Path tempDir = testTempDir();
        Path copy = tempDir.resolve("french-pilot-sample.pdf");
        Files.copy(sample, copy);
        FacturxDocument document = service.open(copy);
        String editedId = document.summary().invoiceId() + "-EDIT";
        String edited = document.originalXmlText().replace(
            "<ram:ID>" + document.summary().invoiceId() + "</ram:ID>",
            "<ram:ID>" + editedId + "</ram:ID>");

        SaveResult result = service.saveInvoice(document, edited.getBytes(StandardCharsets.UTF_8));

        assertEquals(copy, result.outputPath());
        assertFalse(result.validationReport().hasFatalErrors(), result.validationReport().summary());
        String extracted = new String(service.extractPrimaryXml(copy), StandardCharsets.UTF_8);
        assertTrue(extracted.contains("<ram:ID>" + editedId + "</ram:ID>"));
    }

    @Test
    void reembedsEditedXmlInExtendedSampleCopyWhenAvailable() throws Exception {
        Path sample = extendedSamplePdf();
        Assumptions.assumeTrue(Files.exists(sample),
            "Set -Dfacturx.extended.sample.pdf=<path> to run the Extended sample test.");

        Path tempDir = testTempDir();
        Path copy = tempDir.resolve("extended-sample.pdf");
        Files.copy(sample, copy);
        FacturxDocument document = service.open(copy);
        String editedId = document.summary().invoiceId() + "-EDIT";
        String edited = document.originalXmlText().replace(
            "<ram:ID>" + document.summary().invoiceId() + "</ram:ID>",
            "<ram:ID>" + editedId + "</ram:ID>");

        SaveResult result = service.saveInvoice(document, edited.getBytes(StandardCharsets.UTF_8));

        assertEquals(copy, result.outputPath());
        assertFalse(result.validationReport().hasFatalErrors(), result.validationReport().summary());
        String extracted = new String(service.extractPrimaryXml(copy), StandardCharsets.UTF_8);
        assertTrue(extracted.contains("<ram:ID>" + editedId + "</ram:ID>"));
    }

    private Path samplePdf() {
        return configuredSample("facturx.sample.pdf", "official-en16931-sample.pdf");
    }

    private Path frenchPilotSamplePdf() {
        return configuredSample("facturx.french-pilot.sample.pdf", "french-pilot-sample.pdf");
    }

    private Path extendedSamplePdf() {
        return configuredSample("facturx.extended.sample.pdf", "official-extended-sample.pdf");
    }

    private Path configuredSample(String propertyName, String placeholderName) {
        String configuredPath = System.getProperty(propertyName);
        return configuredPath == null || configuredPath.isBlank()
            ? Path.of("local-test-fixtures", placeholderName)
            : Path.of(configuredPath);
    }

    private Path testTempDir() throws IOException {
        return Files.createTempDirectory(junitTempDir, "facturx-");
    }

    private void setPdfDocDegreeAndEacuteEncoding(PDType1Font font) {
        COSDictionary encoding = new COSDictionary();
        COSArray differences = new COSArray();
        differences.add(COSInteger.get(176));
        differences.add(COSName.getPDFName("degree"));
        differences.add(COSInteger.get(233));
        differences.add(COSName.getPDFName("eacute"));
        encoding.setItem(COSName.TYPE, COSName.ENCODING);
        encoding.setItem(COSName.DIFFERENCES, differences);
        font.getCOSObject().setItem(COSName.ENCODING, encoding);
    }

    private byte[] pdfTextContent(String prefix, byte... codes) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.writeBytes("BT /F 12 Tf 20 700 Td (".getBytes(StandardCharsets.US_ASCII));
        content.writeBytes(prefix.getBytes(StandardCharsets.US_ASCII));
        content.writeBytes(codes);
        content.writeBytes(") Tj ET".getBytes(StandardCharsets.US_ASCII));
        return content.toByteArray();
    }

    private byte[] inheritedFormTextContent(byte code) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.writeBytes("BT 20 20 Td (".getBytes(StandardCharsets.US_ASCII));
        content.write(code);
        content.writeBytes(") Tj ET".getBytes(StandardCharsets.US_ASCII));
        return content.toByteArray();
    }

    private byte[] sharedFormInvocationContent() {
        return "BT /Safe 12 Tf 20 700 Td (Safe) Tj ET q /Shared Do Q "
            .concat("BT /Unsafe 12 Tf 20 650 Td (Unsafe) Tj ET q /Shared Do Q")
            .getBytes(StandardCharsets.US_ASCII);
    }

    private byte[] concatPdfContent(byte[] first, byte[] second) {
        ByteArrayOutputStream content = new ByteArrayOutputStream();
        content.writeBytes(first);
        content.write(' ');
        content.writeBytes(second);
        return content.toByteArray();
    }

    private Path createNonCompliantFacturxPdf(String xml) throws Exception {
        Path tempDir = testTempDir();
        Path sourcePdf = tempDir.resolve("source.pdf");
        Path exportedPdf = tempDir.resolve("exported.pdf");
        Path facturxPdf = tempDir.resolve("invoice.pdf");
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage();
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.setNonStrokingColor(0.5f);
                content.addRect(10, 10, 20, 20);
                content.fill();
            }
            document.save(sourcePdf.toFile());
        }
        try (ZUGFeRDExporterFromA3 exporter = new ZUGFeRDExporterFromA3()) {
            exporter.load(sourcePdf.toString())
                .setProfile("EN16931")
                .setXML(xml.getBytes(StandardCharsets.UTF_8))
                .export(exportedPdf.toString());
        }
        try (PDDocument document = Loader.loadPDF(exportedPdf.toFile())) {
            document.getDocumentCatalog().getCOSObject().removeItem(COSName.OUTPUT_INTENTS);
            document.save(facturxPdf.toFile());
        }
        return facturxPdf;
    }

    private Path addPlaceholderSignature(Path source) throws Exception {
        Path signed = source.resolveSibling("signed-" + source.getFileName());
        try (PDDocument document = Loader.loadPDF(source.toFile())) {
            COSDictionary catalog = document.getDocumentCatalog().getCOSObject();
            COSDictionary acroForm = new COSDictionary();
            COSArray fields = new COSArray();
            COSDictionary parentField = new COSDictionary();
            parentField.setString(COSName.getPDFName("T"), "SignatureContainer");
            COSArray kids = new COSArray();
            COSDictionary signatureField = new COSDictionary();
            signatureField.setName(COSName.getPDFName("FT"), "Sig");
            signatureField.setString(COSName.getPDFName("T"), "Signature1");
            COSDictionary signatureValue = new COSDictionary();
            signatureValue.setName(COSName.getPDFName("Type"), "Sig");
            COSArray byteRange = new COSArray();
            byteRange.add(COSInteger.get(0));
            byteRange.add(COSInteger.get(100));
            byteRange.add(COSInteger.get(200));
            byteRange.add(COSInteger.get(300));
            signatureValue.setItem(COSName.getPDFName("ByteRange"), byteRange);
            signatureField.setItem(COSName.getPDFName("V"), signatureValue);
            kids.add(signatureField);
            parentField.setItem(COSName.getPDFName("Kids"), kids);
            fields.add(parentField);
            acroForm.setItem(COSName.getPDFName("Fields"), fields);
            catalog.setItem(COSName.getPDFName("AcroForm"), acroForm);

            COSDictionary permissions = new COSDictionary();
            permissions.setItem(COSName.getPDFName("DocMDP"), signatureValue);
            catalog.setItem(COSName.getPDFName("Perms"), permissions);

            COSArray annotations = new COSArray();
            signatureField.setName(COSName.getPDFName("Subtype"), "Widget");
            annotations.add(signatureField);
            document.getPage(0).getCOSObject().setItem(COSName.getPDFName("Annots"), annotations);
            document.save(signed.toFile());
        }
        return signed;
    }

    private COSDictionary asDictionaryForTest(COSBase base) {
        COSBase unwrapped = base instanceof COSObject object ? object.getObject() : base;
        return unwrapped instanceof COSDictionary dictionary ? dictionary : null;
    }

    private COSArray asArrayForTest(COSBase base) {
        COSBase unwrapped = base instanceof COSObject object ? object.getObject() : base;
        return unwrapped instanceof COSArray array ? array : null;
    }

    private String mustangInvoiceXml(String invoiceId) {
        return convertibleInvoiceXml(invoiceId)
            .replace("urn:factur-x.eu:1p0:en16931", "urn:cen.eu:en16931:2017");
    }

    private String withEmptyHeaderDelivery(String xml) {
        String openingTag = "<ram:ApplicableHeaderTradeDelivery>";
        String closingTag = "</ram:ApplicableHeaderTradeDelivery>";
        int start = xml.indexOf(openingTag);
        int end = xml.indexOf(closingTag, start);
        assertTrue(start >= 0 && end > start);
        return xml.substring(0, start)
            + "<ram:ApplicableHeaderTradeDelivery/>"
            + xml.substring(end + closingTag.length());
    }

    private String validInvoiceXml(String invoiceId) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:factur-x.eu:1p0:en16931</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>%s</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime>
                  <udt:DateTimeString format="102">20260622</udt:DateTimeString>
                </ram:IssueDateTime>
              </rsm:ExchangedDocument>
              <rsm:SupplyChainTradeTransaction>
                <ram:IncludedSupplyChainTradeLineItem>
                  <ram:AssociatedDocumentLineDocument>
                    <ram:LineID>1</ram:LineID>
                  </ram:AssociatedDocumentLineDocument>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:Name>Seller</ram:Name>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:Name>Buyer</ram:Name>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                    <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
                    <ram:GrandTotalAmount currencyID="EUR">120.00</ram:GrandTotalAmount>
                    <ram:DuePayableAmount currencyID="EUR">120.00</ram:DuePayableAmount>
                  </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                </ram:ApplicableHeaderTradeSettlement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """.formatted(invoiceId);
    }

    private static byte[] withBom(String value, java.nio.charset.Charset charset, boolean littleEndian) {
        byte[] encoded = value.getBytes(charset);
        byte[] result = new byte[encoded.length + 2];
        result[0] = littleEndian ? (byte) 0xFF : (byte) 0xFE;
        result[1] = littleEndian ? (byte) 0xFE : (byte) 0xFF;
        System.arraycopy(encoded, 0, result, 2, encoded.length);
        return result;
    }

    private String convertibleInvoiceXml(String invoiceId) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:factur-x.eu:1p0:en16931</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>%s</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime>
                  <udt:DateTimeString format="102">20260622</udt:DateTimeString>
                </ram:IssueDateTime>
              </rsm:ExchangedDocument>
              <rsm:SupplyChainTradeTransaction>
                <ram:IncludedSupplyChainTradeLineItem>
                  <ram:AssociatedDocumentLineDocument>
                    <ram:LineID>1</ram:LineID>
                  </ram:AssociatedDocumentLineDocument>
                  <ram:SpecifiedTradeProduct>
                    <ram:Name>Consulting service</ram:Name>
                  </ram:SpecifiedTradeProduct>
                  <ram:SpecifiedLineTradeAgreement>
                    <ram:GrossPriceProductTradePrice>
                      <ram:ChargeAmount>100.00</ram:ChargeAmount>
                    </ram:GrossPriceProductTradePrice>
                    <ram:NetPriceProductTradePrice>
                      <ram:ChargeAmount>100.00</ram:ChargeAmount>
                    </ram:NetPriceProductTradePrice>
                  </ram:SpecifiedLineTradeAgreement>
                  <ram:SpecifiedLineTradeDelivery>
                    <ram:BilledQuantity unitCode="C62">1</ram:BilledQuantity>
                  </ram:SpecifiedLineTradeDelivery>
                  <ram:SpecifiedLineTradeSettlement>
                    <ram:ApplicableTradeTax>
                      <ram:TypeCode>VAT</ram:TypeCode>
                      <ram:CategoryCode>S</ram:CategoryCode>
                      <ram:RateApplicablePercent>20.00</ram:RateApplicablePercent>
                    </ram:ApplicableTradeTax>
                    <ram:SpecifiedTradeSettlementLineMonetarySummation>
                      <ram:LineTotalAmount>100.00</ram:LineTotalAmount>
                    </ram:SpecifiedTradeSettlementLineMonetarySummation>
                  </ram:SpecifiedLineTradeSettlement>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:ID>SELLER-PRIVATE</ram:ID>
                    <ram:Name>Seller</ram:Name>
                    <ram:PostalTradeAddress>
                      <ram:PostcodeCode>10000</ram:PostcodeCode>
                      <ram:LineOne>Seller Street 1</ram:LineOne>
                      <ram:CityName>Berlin</ram:CityName>
                      <ram:CountryID>DE</ram:CountryID>
                    </ram:PostalTradeAddress>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:ID>BUYER-PRIVATE</ram:ID>
                    <ram:Name>Buyer</ram:Name>
                    <ram:PostalTradeAddress>
                      <ram:PostcodeCode>75001</ram:PostcodeCode>
                      <ram:LineOne>Buyer Street 2</ram:LineOne>
                      <ram:CityName>Paris</ram:CityName>
                      <ram:CountryID>FR</ram:CountryID>
                    </ram:PostalTradeAddress>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeDelivery>
                  <ram:ShipToTradeParty>
                    <ram:ID>DELIVERY-PRIVATE</ram:ID>
                    <ram:Name>Delivery location</ram:Name>
                    <ram:PostalTradeAddress>
                      <ram:PostcodeCode>75002</ram:PostcodeCode>
                      <ram:LineOne>Delivery Street 3</ram:LineOne>
                      <ram:CityName>Paris</ram:CityName>
                      <ram:CountryID>FR</ram:CountryID>
                    </ram:PostalTradeAddress>
                  </ram:ShipToTradeParty>
                  <ram:ActualDeliverySupplyChainEvent>
                    <ram:OccurrenceDateTime>
                      <udt:DateTimeString format="102">20260622</udt:DateTimeString>
                    </ram:OccurrenceDateTime>
                  </ram:ActualDeliverySupplyChainEvent>
                </ram:ApplicableHeaderTradeDelivery>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:PayeeTradeParty>
                    <ram:ID>PAYEE-PRIVATE</ram:ID>
                    <ram:Name>Payee</ram:Name>
                  </ram:PayeeTradeParty>
                  <ram:ApplicableTradeTax>
                    <ram:CalculatedAmount>20.00</ram:CalculatedAmount>
                    <ram:TypeCode>VAT</ram:TypeCode>
                    <ram:BasisAmount>100.00</ram:BasisAmount>
                    <ram:CategoryCode>S</ram:CategoryCode>
                    <ram:RateApplicablePercent>20.00</ram:RateApplicablePercent>
                  </ram:ApplicableTradeTax>
                  <ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                    <ram:LineTotalAmount>100.00</ram:LineTotalAmount>
                    <ram:TaxBasisTotalAmount>100.00</ram:TaxBasisTotalAmount>
                    <ram:TaxTotalAmount currencyID="EUR">20.00</ram:TaxTotalAmount>
                    <ram:GrandTotalAmount>120.00</ram:GrandTotalAmount>
                    <ram:DuePayableAmount>120.00</ram:DuePayableAmount>
                  </ram:SpecifiedTradeSettlementHeaderMonetarySummation>
                </ram:ApplicableHeaderTradeSettlement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """.formatted(invoiceId);
    }

    private String cdarXml() {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossDomainAcknowledgementAndResponse
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossDomainAcknowledgementAndResponse:100"/>
            """;
    }

    private String convertibleUblInvoiceXml(String invoiceId) {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice
                xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017</cbc:CustomizationID>
              <cbc:ProfileID>FR1</cbc:ProfileID>
              <cbc:ID>%s</cbc:ID>
              <cbc:IssueDate>2026-06-22</cbc:IssueDate>
              <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cac:AccountingSupplierParty>
                <cac:Party>
                  <cac:PostalAddress>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyLegalEntity>
                    <cbc:CompanyID schemeID="0002">123456789</cbc:CompanyID>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty>
                <cac:Party>
                  <cac:PostalAddress>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyLegalEntity>
                    <cbc:CompanyID schemeID="0002">987654321</cbc:CompanyID>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingCustomerParty>
              <cac:TaxTotal>
                <cbc:TaxAmount currencyID="EUR">20.00</cbc:TaxAmount>
                <cac:TaxSubtotal>
                  <cbc:TaxableAmount>100.00</cbc:TaxableAmount>
                  <cbc:TaxAmount>20.00</cbc:TaxAmount>
                  <cac:TaxCategory>
                    <cbc:ID>S</cbc:ID>
                    <cbc:Percent>20</cbc:Percent>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:TaxCategory>
                </cac:TaxSubtotal>
              </cac:TaxTotal>
              <cac:LegalMonetaryTotal>
                <cbc:TaxExclusiveAmount>100.00</cbc:TaxExclusiveAmount>
              </cac:LegalMonetaryTotal>
              <cac:InvoiceLine>
                <cbc:ID>1</cbc:ID>
                <cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
                <cac:Item>
                  <cbc:Name>Consulting service</cbc:Name>
                </cac:Item>
                <cac:Price>
                  <cbc:PriceAmount>100.00</cbc:PriceAmount>
                </cac:Price>
              </cac:InvoiceLine>
            </Invoice>
            """.formatted(invoiceId);
    }

    private String ublInvoiceXml(
        String invoiceId,
        String invoiceTypeCode,
        String headerExtraXml,
        String taxSubtotalXml,
        String invoiceLinesXml
    ) {
        String extra = headerExtraXml == null ? "" : headerExtraXml.trim();
        String taxSubtotal = taxSubtotalXml == null ? "" : taxSubtotalXml.trim();
        String lines = invoiceLinesXml == null ? "" : invoiceLinesXml.trim();
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice
                xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017</cbc:CustomizationID>
              <cbc:ProfileID>FR1</cbc:ProfileID>
              <cbc:ID>%s</cbc:ID>
              <cbc:IssueDate>2026-06-22</cbc:IssueDate>
              <cbc:InvoiceTypeCode>%s</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              %s
              <cac:AccountingSupplierParty>
                <cac:Party>
                  <cac:PartyIdentification>
                    <cbc:ID schemeID="0088">SELLER-GLN</cbc:ID>
                  </cac:PartyIdentification>
                  <cac:PartyName>
                    <cbc:Name>Seller</cbc:Name>
                  </cac:PartyName>
                  <cac:PostalAddress>
                    <cbc:StreetName>Seller Street 1</cbc:StreetName>
                    <cbc:CityName>Paris</cbc:CityName>
                    <cbc:PostalZone>75001</cbc:PostalZone>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyLegalEntity>
                    <cbc:CompanyID schemeID="0002">123456789</cbc:CompanyID>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty>
                <cac:Party>
                  <cac:PartyName>
                    <cbc:Name>Buyer</cbc:Name>
                  </cac:PartyName>
                  <cac:PostalAddress>
                    <cbc:StreetName>Buyer Street 2</cbc:StreetName>
                    <cbc:CityName>Paris</cbc:CityName>
                    <cbc:PostalZone>75002</cbc:PostalZone>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyLegalEntity>
                    <cbc:CompanyID schemeID="0002">987654321</cbc:CompanyID>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingCustomerParty>
              <cac:TaxTotal>
                <cbc:TaxAmount currencyID="EUR">20.00</cbc:TaxAmount>
                %s
              </cac:TaxTotal>
              <cac:LegalMonetaryTotal>
                <cbc:LineExtensionAmount currencyID="EUR">100.00</cbc:LineExtensionAmount>
                <cbc:TaxExclusiveAmount currencyID="EUR">100.00</cbc:TaxExclusiveAmount>
                <cbc:TaxInclusiveAmount currencyID="EUR">120.00</cbc:TaxInclusiveAmount>
                <cbc:PayableAmount currencyID="EUR">120.00</cbc:PayableAmount>
              </cac:LegalMonetaryTotal>
              %s
            </Invoice>
            """.formatted(invoiceId, invoiceTypeCode, extra, taxSubtotal, lines);
    }

    private String defaultUblTaxSubtotal(
        String categoryCode,
        String percent,
        String exemptionReason,
        String exemptionReasonCode
    ) {
        String normalizedPercent = percent == null ? "" : percent.trim();
        String reason = exemptionReason == null || exemptionReason.isBlank()
            ? ""
            : """
                <cbc:TaxExemptionReason>%s</cbc:TaxExemptionReason>
                """.formatted(exemptionReason);
        String reasonCode = exemptionReasonCode == null || exemptionReasonCode.isBlank()
            ? ""
            : """
                <cbc:TaxExemptionReasonCode>%s</cbc:TaxExemptionReasonCode>
                """.formatted(exemptionReasonCode);
        String taxAmount = normalizedPercent.startsWith("0") || normalizedPercent.isBlank() ? "0.00" : "20.00";
        return """
            <cac:TaxSubtotal>
              <cbc:TaxableAmount currencyID="EUR">100.00</cbc:TaxableAmount>
              <cbc:TaxAmount currencyID="EUR">%s</cbc:TaxAmount>
              <cac:TaxCategory>
                <cbc:ID>%s</cbc:ID>
                <cbc:Percent>%s</cbc:Percent>
                %s
                %s
                <cac:TaxScheme>
                  <cbc:ID>VAT</cbc:ID>
                </cac:TaxScheme>
              </cac:TaxCategory>
            </cac:TaxSubtotal>
            """.formatted(taxAmount, categoryCode, normalizedPercent, reason, reasonCode);
    }

    private String defaultUblLine(
        String invoiceId,
        String lineId,
        String lineSubtype,
        String lineExtraXml,
        String lineDeliveryXml,
        String itemName,
        String priceAmount,
        String lineNote
    ) {
        String subtype = lineSubtype == null || lineSubtype.isBlank()
            ? ""
            : """
                <cac:BillingReference>
                  <cac:InvoiceDocumentReference>
                    <cbc:ID>%s</cbc:ID>
                    <cbc:DocumentStatusCode>%s</cbc:DocumentStatusCode>
                  </cac:InvoiceDocumentReference>
                </cac:BillingReference>
                """.formatted(invoiceId, lineSubtype);
        String extra = lineExtraXml == null ? "" : lineExtraXml.trim();
        String delivery = lineDeliveryXml == null ? "" : lineDeliveryXml.trim();
        String note = lineNote == null || lineNote.isBlank()
            ? ""
            : """
                <cbc:Note>%s</cbc:Note>
                """.formatted(lineNote);
        return """
            <cac:InvoiceLine>
              <cbc:ID>%s</cbc:ID>
              %s
              <cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
              <cbc:LineExtensionAmount currencyID="EUR">%s</cbc:LineExtensionAmount>
              %s
              %s
              <cac:Item>
                <cbc:Name>%s</cbc:Name>
                <cac:ClassifiedTaxCategory>
                  <cbc:ID>S</cbc:ID>
                  <cbc:Percent>20</cbc:Percent>
                  <cac:TaxScheme>
                    <cbc:ID>VAT</cbc:ID>
                  </cac:TaxScheme>
                </cac:ClassifiedTaxCategory>
              </cac:Item>
              <cac:Price>
                <cbc:PriceAmount currencyID="EUR">%s</cbc:PriceAmount>
              </cac:Price>
            </cac:InvoiceLine>
            """.formatted(lineId, note, priceAmount, subtype + extra, delivery, itemName, priceAmount);
    }

}
