package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.internal.XmlSupport;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/** Convert > To Factur-X PDF: CII and UBL, invoices and credit notes of every format the test invoices cover. */
class ConvertToFacturxTest {
    private static final String EN_16931 = "urn:cen.eu:en16931:2017";
    private static final String EXTENDED = EN_16931 + "#conformant#urn:factur-x.eu:1p0:extended";
    private static final FacturxService SERVICE = new FacturxService();

    @TempDir
    Path folder;

    @Test
    void everyFormatBecomesACleanFacturxPdfFromBothSyntaxes() throws Exception {
        List<String> problems = new ArrayList<>();
        for (LocalDate day : ReferenceDays.BOTH) {
            ReferenceDays.on(day, () -> convertEveryFormat(day, problems));
        }
        assertEquals(List.of(), problems);
    }

    private void convertEveryFormat(LocalDate day, List<String> problems) throws Exception {
        for (Country country : Country.values()) {
            for (Format format : country.formats()) {
                if (TestInvoice.processes(country, format, false).contains(TestInvoice.Process.NONE)) continue; // it has no conversion
                for (boolean creditNote : List.of(false, true)) {
                    byte[] ubl = ubl(country, format, creditNote);
                    byte[] cii = SERVICE.convertUblToCiiContent(Path.of("invoice.xml"), ubl).xml();
                    for (byte[] source : List.of(ubl, cii)) {
                        String name = day + " " + country + " " + format + (creditNote ? " credit note" : " invoice")
                            + (source == ubl ? " UBL" : " CII");
                        Path pdf = folder.resolve("invoice.pdf");
                        Files.write(pdf, SERVICE.convertToFacturx(source, folder));
                        byte[] attached = SERVICE.extractPrimaryXml(pdf);
                        String xmp = xmp(pdf);
                        boolean xrechnung = format.specification().contains("xrechnung");
                        assertTrue(xmp.contains(xrechnung ? "xrechnung.xml" : "factur-x.xml"), name);
                        // XRECHNUNG names the XRechnung version from ZUGFeRD 2.6 on (BR-HYBRID-10 before).
                        String version = xrechnung && !day.isBefore(ReferenceDays.FIRST_DAY_OF_2_6) ? "3\\.0" : "1\\.0";
                        assertTrue(xmp.matches("(?s).*Version[^>]*>\\s*" + version + "\\s*<.*")
                            || xmp.matches("(?s).*Version=\"" + version + "\".*"), name + " " + xmp);
                        assertEquals(FacturxService.facturxSpecification(format.specification()), bt24(attached), name);
                        // Only BT-24 differs from the CII of the source.
                        assertEquals(canonical(cii, ""), canonical(attached, ""), name);
                        for (String problem : ReferenceDays.problems(
                            SERVICE.validatePdf(pdf, ValidationProfile.DEFAULT), pdf)) {
                            problems.add(name + ": " + problem);
                        }
                    }
                }
            }
        }
    }

    /** MINIMUM and BASIC WL carry their XML as Data, the other profiles as Alternative (BR-HYBRID-11). */
    @Test
    void carriesTheXmlWithTheRelationshipItsProfileNeeds() throws Exception {
        byte[] cii = SERVICE.convertUblToCiiContent(Path.of("invoice.xml"),
            ubl(Country.FRANCE, Format.FACTURX_EN16931, false)).xml();
        for (String[] profile : new String[][] {{"urn:factur-x.eu:1p0:minimum", "Data"},
            {"urn:factur-x.eu:1p0:basicwl", "Data"}, {EN_16931, "Alternative"}, {EXTENDED, "Alternative"}}) {
            Path pdf = folder.resolve("relationship.pdf");
            Files.write(pdf, SERVICE.convertToFacturx(withBt24(cii, profile[0]), folder));
            assertEquals(List.of(profile[1]), relationships(pdf), profile[0]);
            ReferenceDays.on(ReferenceDays.FIRST_DAY_OF_2_6, () -> assertTrue(
                KaltblutHybridSupport.validate(pdf, false).issues().stream()
                    .noneMatch(issue -> issue.code().equals("BR-HYBRID-11")), profile[0]));
        }
    }

    /** Saving keeps that relationship, and corrects one that the profile does not allow. */
    @Test
    void savingGivesTheXmlTheRelationshipItsProfileNeeds() throws Exception {
        byte[] cii = withBt24(SERVICE.convertUblToCiiContent(Path.of("invoice.xml"),
            ubl(Country.FRANCE, Format.FACTURX_EN16931, false)).xml(), "urn:factur-x.eu:1p0:basicwl");
        Path pdf = folder.resolve("basicwl.pdf");
        Files.write(pdf, SERVICE.convertToFacturx(cii, folder));
        SERVICE.overwritePdf(pdf, cii, SaveOptions.ALLOW_INVALID_XML);
        assertEquals(List.of("Data"), relationships(pdf));

        try (var document = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) {
            var af = document.getDocumentCatalog().getCOSObject().getCOSArray(org.apache.pdfbox.cos.COSName.getPDFName("AF"));
            ((org.apache.pdfbox.cos.COSDictionary) af.getObject(0)).setName("AFRelationship", "Alternative");
            document.save(pdf.toFile());
        }
        assertEquals(List.of("Alternative"), relationships(pdf));
        SERVICE.overwritePdf(pdf, cii, SaveOptions.ALLOW_INVALID_XML);
        assertEquals(List.of("Data"), relationships(pdf));

        // A PDF whose catalog lists no associated file gets them from its embedded files, with that relationship.
        try (var document = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) {
            document.getDocumentCatalog().getCOSObject().removeItem(org.apache.pdfbox.cos.COSName.getPDFName("AF"));
            var names = new org.apache.pdfbox.pdmodel.PDDocumentNameDictionary(document.getDocumentCatalog());
            names.getEmbeddedFiles().getNames().values().forEach(spec -> spec.getCOSObject()
                .setName("AFRelationship", "Alternative"));
            document.save(pdf.toFile());
        }
        FacturxPdfInspectionSupport.normalizeAssociatedFacturxFiles(pdf);
        assertEquals(List.of("Data"), relationships(pdf));
    }

    static String xmp(Path pdf) throws Exception {
        try (var document = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) {
            return new String(document.getDocumentCatalog().getMetadata().toByteArray(), StandardCharsets.UTF_8);
        }
    }

    static byte[] withBt24(byte[] cii, String specification) {
        var document = XmlSupport.parse(cii);
        ((org.w3c.dom.Element) document.getElementsByTagNameNS("*", "GuidelineSpecifiedDocumentContextParameter").item(0))
            .getElementsByTagNameNS("*", "ID").item(0).setTextContent(specification);
        return XmlSupport.serializeAsIs(document).getBytes(StandardCharsets.UTF_8);
    }

    /** The AFRelationship of every invoice XML the PDF carries, in /AF and in the embedded files. */
    static List<String> relationships(Path pdf) throws Exception {
        List<String> found = new ArrayList<>();
        try (var document = org.apache.pdfbox.Loader.loadPDF(pdf.toFile())) {
            var af = document.getDocumentCatalog().getCOSObject().getCOSArray(org.apache.pdfbox.cos.COSName.getPDFName("AF"));
            for (int i = 0; af != null && i < af.size(); i++) {
                var spec = (org.apache.pdfbox.cos.COSDictionary) af.getObject(i);
                found.add(spec.getNameAsString(org.apache.pdfbox.cos.COSName.getPDFName("AFRelationship")));
            }
            var names = new org.apache.pdfbox.pdmodel.PDDocumentNameDictionary(document.getDocumentCatalog());
            var files = names.getEmbeddedFiles() == null ? null : names.getEmbeddedFiles().getNames();
            if (files != null) {
                files.forEach((name, spec) -> {
                    String relationship = spec.getCOSObject().getNameAsString(
                        org.apache.pdfbox.cos.COSName.getPDFName("AFRelationship"));
                    if (!found.contains(relationship)) {
                        found.add(relationship);
                    }
                });
            }
        }
        return found;
    }

    @Test
    void choosesTheFacturxSpecification() {
        for (String kept : List.of(EN_16931, EXTENDED, "urn:factur-x.eu:1p0:minimum", "urn:factur-x.eu:1p0:basicwl",
            EN_16931 + "#compliant#urn:factur-x.eu:1p0:basic", EN_16931 + ":compliant:factur-x.eu:1p0:basic",
            EN_16931 + "#compliant#urn:zugferd.de:2p0:basic", "urn:zugferd.de:2p0:minimum",
            EN_16931 + "#compliant#urn:xoev-de:kosit:standard:xrechnung_1.2",
            EN_16931 + "#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0")) {
            assertEquals(kept, FacturxService.facturxSpecification(kept));
        }
        assertEquals(EN_16931, FacturxService.facturxSpecification(
            EN_16931 + "#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0"));
        assertEquals(EXTENDED, FacturxService.facturxSpecification(Format.EXTENDED_CTC_FR.specification()));
        assertEquals(EXTENDED, FacturxService.facturxSpecification(EN_16931
            + "#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0#conformant#urn:xeinkauf.de:kosit:extension:xrechnung_3.0"));
        for (String refused : new String[] {null, " ", "urn:peppol:pint:billing-1@jp-1",
            "urn:factur-x.eu:1p0:unknown", "urn:zugferd.de:2p0:unknown", "urn:example:factur-x.eu:1p0:basic",
            "urn.cpro.gouv.fr:1p0:einvoicingextract#Full"}) {
            assertThrows(FacturxException.class, () -> FacturxService.facturxSpecification(refused));
        }
    }

    @Test
    void attachesUtf8WhateverTheSourceEncoding() throws Exception {
        String cii = new String(SERVICE.convertUblToCiiContent(Path.of("invoice.xml"),
            ubl(Country.POLAND, Format.PEPPOL_BIS, false)).xml(), StandardCharsets.UTF_8);
        byte[] utf16 = cii.replaceFirst("(?i)encoding=\"utf-8\"", "encoding=\"UTF-16\"").getBytes(StandardCharsets.UTF_16);
        // The desktop reads the XML back before the file is named .pdf.
        Path pdf = folder.resolve("invoice.tmp");
        Files.write(pdf, SERVICE.convertToFacturx(utf16, folder));
        assertTrue(new String(SERVICE.extractPrimaryXml(pdf), StandardCharsets.UTF_8).contains("Kraków"));
    }

    @Test
    void refusesUblWhoseContentTheCiiWouldLose() {
        for (boolean creditNote : List.of(false, true)) {
            String ubl = new String(ubl(Country.GERMANY, Format.XRECHNUNG_UBL, creditNote), StandardCharsets.UTF_8);
            String line = creditNote ? "CreditNoteLine" : "InvoiceLine";
            int start = ubl.indexOf("<cac:" + line + ">") + line.length() + 6;
            int end = ubl.indexOf("</cac:" + line + ">");
            String nested = ubl.substring(0, end) + "<cac:Sub" + line + ">" + ubl.substring(start, end)
                + "</cac:Sub" + line + ">" + ubl.substring(end);
            assertRefused(nested, "cac:Sub" + line);
            // EXTENDED-CTC-FR names the parent line this way.
            String reference = "<cac:BillingReference><cac:InvoiceDocumentReference><cbc:ID>TEST-1</cbc:ID>"
                + "</cac:InvoiceDocumentReference><cac:BillingReferenceLine><cbc:ID>1</cbc:ID></cac:BillingReferenceLine>"
                + "</cac:BillingReference>";
            assertRefused(ubl.substring(0, end) + reference + ubl.substring(end), "cac:BillingReferenceLine");
            assertRefused(ubl.substring(0, end) + reference.replaceFirst("<cac:BillingReferenceLine>.*</cac:BillingReferenceLine>", "")
                + ubl.substring(end), "a line that refers to an earlier invoice");
            if (creditNote) {
                // One preceding invoice is kept (everyFormatBecomesACleanFacturxPdfFromBothSyntaxes), two are not.
                int second = ubl.indexOf("</cac:BillingReference>") + "</cac:BillingReference>".length();
                assertRefused(ubl.substring(0, second) + "<cac:BillingReference><cac:InvoiceDocumentReference><cbc:ID>TEST-00</cbc:ID>"
                    + "</cac:InvoiceDocumentReference></cac:BillingReference>" + ubl.substring(second), "several earlier invoices");
            } else {
                assertRefused(ubl.replaceFirst("<cac:TaxTotal>", "<cac:PrepaidPayment><cbc:PaidAmount currencyID=\"EUR\">1.00"
                    + "</cbc:PaidAmount></cac:PrepaidPayment><cac:TaxTotal>"), "cac:PrepaidPayment");
            }
        }
    }

    private void assertRefused(String ubl, String element) {
        FacturxException refused = assertThrows(FacturxException.class,
            () -> SERVICE.convertToFacturx(ubl.getBytes(StandardCharsets.UTF_8), folder));
        assertTrue(refused.getMessage().contains(element), refused.getMessage());
    }

    @Test
    void refusesOtherXml() {
        for (String xml : List.of("<broken>", "<root/>", "")) {
            assertThrows(FacturxException.class,
                () -> SERVICE.convertToFacturx(xml.getBytes(StandardCharsets.UTF_8), folder));
        }
    }

    private static byte[] ubl(Country country, Format format, boolean creditNote) {
        LocalDate date = LocalDate.of(2026, 12, 8);
        return SERVICE.createTestInvoice(new TestInvoice(country, format,
            TestInvoice.processes(country, format, creditNote).getFirst(), creditNote, "TEST-1", date, "TEST-0", date,
            country.sampleLines(), List.of(new TestInvoice.Adjustment(false, 0, new BigDecimal("50.00"), null))));
    }

    private static String bt24(byte[] cii) {
        return XmlSupport.text(XmlSupport.parse(cii),
            "//*[local-name()='GuidelineSpecifiedDocumentContextParameter']/*[local-name()='ID']");
    }

    private static String canonical(byte[] cii, String specification) {
        var document = XmlSupport.parse(cii);
        document.getElementsByTagNameNS("*", "GuidelineSpecifiedDocumentContextParameter").item(0)
            .setTextContent(specification);
        return XmlSupport.serializeAsIs(document);
    }
}
