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

/** Convert > To ZUGFeRD XRECHNUNG PDF: a whole EN 16931 invoice as the German hybrid, never with made-up data. */
class ConvertToZugferdXRechnungTest {
    private static final String EN_16931 = "urn:cen.eu:en16931:2017";
    private static final String XRECHNUNG_3_0 = EN_16931 + "#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";
    private static final FacturxService SERVICE = new FacturxService();

    @TempDir
    Path folder;

    @Test
    void aGermanPeppolInvoiceBecomesACleanZugferdXRechnungPdf() throws Exception {
        List<String> problems = new ArrayList<>();
        for (Format format : List.of(Format.PEPPOL_BIS, Format.XRECHNUNG_UBL, Format.XRECHNUNG_CII,
            Format.ZUGFERD_EN16931)) {
            for (boolean creditNote : List.of(false, true)) {
                byte[] ubl = ubl(Country.GERMANY, format, creditNote);
                byte[] cii = SERVICE.convertUblToCiiContent(Path.of("invoice.xml"), ubl).xml();
                for (byte[] source : List.of(ubl, cii)) {
                    for (java.time.LocalDate day : ReferenceDays.BOTH) {
                        String name = day + " " + format + (creditNote ? " credit note" : " invoice")
                            + (source == ubl ? " UBL" : " CII");
                        ReferenceDays.on(day, () -> {
                            Path pdf = folder.resolve("invoice.pdf");
                            Files.write(pdf, SERVICE.convertToZugferdXRechnung(source, folder));
                            byte[] attached = SERVICE.extractPrimaryXml(pdf);
                            assertEquals(XRECHNUNG_3_0, bt24(attached), name);
                            // Only BT-24 differs from the CII of the source.
                            assertEquals(new String(ConvertToFacturxTest.withBt24(cii, ""), StandardCharsets.UTF_8),
                                new String(ConvertToFacturxTest.withBt24(attached, ""), StandardCharsets.UTF_8), name);
                            assertTrue(ConvertToFacturxTest.xmp(pdf).contains("xrechnung.xml"), name);
                            assertEquals(List.of("Alternative"), ConvertToFacturxTest.relationships(pdf), name);
                            assertEquals("XRechnung hybrid PDF", SERVICE.openWithoutValidation(pdf).formatName(), name);
                            for (String problem : ReferenceDays.problems(
                                SERVICE.validatePdf(pdf, ValidationProfile.DEFAULT), pdf)) {
                                problems.add(name + ": " + problem);
                            }
                        });
                    }
                }
            }
        }
        assertEquals(List.of(), problems);
    }

    /** A Belgian Peppol invoice lacks what XRechnung requires of a German one; the refusal names the rules. */
    @Test
    void refusesAnInvoiceThatDoesNotMeetXRechnungAndInventsNothing() {
        byte[] ubl = ubl(Country.BELGIUM, Format.PEPPOL_BIS, false);
        String withoutReference = new String(ubl, StandardCharsets.UTF_8)
            .replaceFirst("<cbc:BuyerReference>[^<]*</cbc:BuyerReference>", "");
        FacturxException refused = assertThrows(FacturxException.class, () -> SERVICE.convertToZugferdXRechnung(
            withoutReference.getBytes(StandardCharsets.UTF_8), folder));
        assertTrue(refused.getMessage().startsWith("This invoice does not meet XRechnung 3.0"), refused.getMessage());
        assertTrue(refused.getMessage().contains("BR-DE-"), refused.getMessage());
    }

    @Test
    void choosesTheXRechnungSpecification() {
        // An older XRechnung becomes 3.0 too: the PDF promises 3.0 and is checked against its rules.
        for (String restriction : List.of(XRECHNUNG_3_0, EN_16931 + "#compliant#urn:xoev-de:kosit:standard:xrechnung_2.3",
            EN_16931 + "#compliant#urn:xeinkauf.de:kosit:xrechnung_2.3", EN_16931, EN_16931 + "#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0",
            EN_16931 + "#compliant#urn:factur-x.eu:1p0:basic", EN_16931 + "#compliant#urn:peppol:france:billing:cius:1.0")) {
            assertEquals(XRECHNUNG_3_0, FacturxService.xrechnungSpecification(restriction), restriction);
        }
        for (String refused : new String[] {null, " ", "urn:factur-x.eu:1p0:minimum", "urn:factur-x.eu:1p0:basicwl",
            EN_16931 + "#conformant#urn:factur-x.eu:1p0:extended", Format.EXTENDED_CTC_FR.specification(),
            XRECHNUNG_3_0 + "#conformant#urn:xeinkauf.de:kosit:extension:xrechnung_3.0",
            "urn:peppol:pint:billing-1@jp-1"}) {
            assertThrows(FacturxException.class, () -> FacturxService.xrechnungSpecification(refused), refused);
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
}
