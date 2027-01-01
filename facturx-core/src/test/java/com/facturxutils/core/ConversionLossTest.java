package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** What the conversions leave out is reported, and nothing else is. */
class ConversionLossTest {
    private static final FacturxService SERVICE = new FacturxService();

    @Test
    void reportsExactlyWhatAnInvoiceWithEveryBusinessTermLoses() throws Exception {
        // Invented values, each one unique: every EN 16931 business term, repeated where that is allowed.
        byte[] ubl = completeUbl();
        byte[] cii = toCii(ubl);
        assertEquals(List.of("InvoiceDocumentReference/ID: PREC-1", "InvoiceDocumentReference/IssueDate: 2025-11-01",
            "CardAccount/NetworkID: card-net"), SERVICE.contentLostByConversion(ubl, cii));
        assertEquals(List.of("SellerTradeParty/ID: seller-id-2",
            "ApplicableHeaderTradeSettlement/CreditorReferenceID: sepa-creditor"), SERVICE.contentLostByConversion(cii, toUbl(cii)));
    }

    @Test
    void reportsALostValueAlsoWhenTheSameTextWasKeptElsewhere() throws Exception {
        String ubl = new String(completeUbl(),
            StandardCharsets.UTF_8);
        // The earlier invoice has the order's number, which the conversion keeps.
        assertTrue(lostInCii(ubl.replace("PREC-1", "order-id")).contains("InvoiceDocumentReference/ID: order-id"));
        // The seller's second identifier is the buyer's, which the conversion keeps. Of two equal values, the one
        // named lost is the later one.
        byte[] cii = toCii(ubl.replace("seller-id-2", "buyer-id").getBytes(StandardCharsets.UTF_8));
        assertTrue(SERVICE.contentLostByConversion(cii, toUbl(cii)).contains("BuyerTradeParty/GlobalID: buyer-id"));
    }

    @Test
    void reportsNothingForTheTestInvoices() {
        LocalDate date = LocalDate.of(2026, 12, 8);
        for (TestInvoice.Country country : TestInvoice.Country.values()) {
            for (TestInvoice.Format format : country.formats()) {
                if (TestInvoice.processes(country, format, false).contains(TestInvoice.Process.NONE)) continue; // it has no conversion
                for (boolean creditNote : List.of(false, true)) {
                    byte[] ubl = SERVICE.createTestInvoice(new TestInvoice(country, format,
                        TestInvoice.processes(country, format, creditNote).getFirst(), creditNote, "TEST-1", date, "TEST-0",
                        date, country.sampleLines(),
                        List.of(new TestInvoice.Adjustment(false, 0, new BigDecimal("50.00"), null))));
                    byte[] cii = toCii(ubl);
                    String name = country + " " + format + " " + creditNote;
                    assertEquals(List.of(), SERVICE.contentLostByConversion(ubl, cii), name);
                    assertEquals(List.of(), SERVICE.contentLostByConversion(cii, toUbl(cii)), name);
                }
            }
        }
    }

    @Test
    void reportsGroupsByNameEvenWhenTheirValuesOccurElsewhere() throws Exception {
        String ubl = new String(completeUbl(),
            StandardCharsets.UTF_8);
        int start = ubl.indexOf("<cac:InvoiceLine>") + "<cac:InvoiceLine>".length();
        int end = ubl.indexOf("</cac:InvoiceLine>");
        byte[] nested = (ubl.substring(0, end) + "<cac:SubInvoiceLine>" + ubl.substring(start, end)
            + "</cac:SubInvoiceLine>" + ubl.substring(end)).getBytes(StandardCharsets.UTF_8);
        assertTrue(lostInCii(new String(nested, StandardCharsets.UTF_8)).contains("InvoiceLine/SubInvoiceLine"));
        // The same earlier invoice in the header and on a line: only the header's is kept.
        int item = ubl.indexOf("<cac:DocumentReference>", start);
        assertTrue(item > start && item < end);
        assertTrue(lostInCii(ubl.substring(0, item) + "<cac:BillingReference><cac:InvoiceDocumentReference><cbc:ID>PREC-2</cbc:ID>"
            + "</cac:InvoiceDocumentReference></cac:BillingReference>" + ubl.substring(item))
            .contains("InvoiceLine/BillingReference: PREC-2"));
    }

    @Test
    void tellsInvoiceNumbersCodesAndSchemesApart() throws Exception {
        String ubl = new String(completeUbl(),
            StandardCharsets.UTF_8);
        for (String[] earlier : new String[][] {{"0004711", "4711"}, {"2026.10", "2026.1"}, {"INV 1042", "INV1042"}}) {
            String two = ubl.replace("PREC-1", earlier[0]).replace("PREC-2", earlier[1]);
            assertTrue(lostInCii(two).contains("InvoiceDocumentReference/ID: " + earlier[0]), earlier[0]);
            String undated = two.replaceAll("(<cbc:ID>" + earlier[0] + "</cbc:ID>|<cbc:ID>" + earlier[1]
                + "</cbc:ID>)\\s*<cbc:IssueDate>[^<]*</cbc:IssueDate>", "$1");
            FacturxException refused = assertThrows(FacturxException.class,
                () -> SERVICE.convertToFacturx(undated.getBytes(StandardCharsets.UTF_8), null));
            assertTrue(refused.getMessage().contains("several earlier invoices"), refused.getMessage());
        }
        assertTrue(lostInCii(ubl.replace("<cbc:ID>item-seller", "<cbc:ID schemeID=\"ZZ9\">item-seller"))
            .contains("SellersItemIdentification/ID schemeID: ZZ9"));
        assertTrue(lostInCii(ubl.replace("<cbc:IssueDate>2026-01-02", "<cbc:CopyIndicator>true</cbc:CopyIndicator>"
            + "<cbc:IssueDate>2026-01-02")).contains("CopyIndicator: true"));
        assertEquals(lostInCii(ubl), lostInCii(ubl.replaceFirst("(<cbc:InvoicedQuantity[^>]*>)(\\d+)(?:\\.0*)?<", "$100$2.<")));
        assertEquals(lostInCii(ubl), lostInCii(ubl.replace("<cbc:IssueDate>2026-01-02", "<cbc:CopyIndicator>0</cbc:CopyIndicator>"
            + "<cbc:IssueDate>2026-01-02")));
        assertTrue(lostInCii(ubl.replace("line-cost</cbc:AccountingCost>",
            "line-cost</cbc:AccountingCost><cbc:FreeOfChargeIndicator>true</cbc:FreeOfChargeIndicator>"))
            .contains("InvoiceLine/FreeOfChargeIndicator: true"));
        assertEquals(lostInCii(ubl), lostInCii(ubl.replace("#AAI#note-1", "#INFO#note-1")));
        assertFalse(lostInCii(ubl.replace("card-net", "mapped-from-cii")).toString().contains("NetworkID"));
        // BT-8: 35 in UBL is 29 in CII.
        String vatDate = ubl.replaceFirst("<cbc:TaxPointDate>.*</cbc:TaxPointDate>", "")
            .replaceFirst("<cbc:EndDate>2026-01-06</cbc:EndDate>", "$0<cbc:DescriptionCode>35</cbc:DescriptionCode>");
        byte[] cii = toCii(vatDate.getBytes(StandardCharsets.UTF_8));
        assertTrue(new String(cii, StandardCharsets.UTF_8).contains("DueDateTypeCode>29<"));
        assertEquals(lostInCii(ubl), lostInCii(vatDate));
        assertEquals(SERVICE.contentLostByConversion(toCii(ubl.getBytes(StandardCharsets.UTF_8)),
            toUbl(toCii(ubl.getBytes(StandardCharsets.UTF_8)))), SERVICE.contentLostByConversion(cii, toUbl(cii)));
    }

    @Test
    void saysWhyACiiWithoutLinesCannotBecomeUbl() throws Exception {
        String cii = new String(toCii(completeUbl()),
            StandardCharsets.UTF_8);
        byte[] minimum = cii.replaceAll("(?s)<(\\w+:)?IncludedSupplyChainTradeLineItem>.*</(\\w+:)?IncludedSupplyChainTradeLineItem>", "")
            .getBytes(StandardCharsets.UTF_8);
        FacturxException refused = assertThrows(FacturxException.class, () -> toUbl(minimum));
        assertTrue(refused.getMessage().startsWith("UBL needs at least one invoice line"), refused.getMessage());
    }

    private static List<String> lostInCii(String ubl) {
        byte[] source = ubl.getBytes(StandardCharsets.UTF_8);
        return SERVICE.contentLostByConversion(source, toCii(source)).stream()
            // A group is named with its text, which is long for a whole line.
            .map(value -> value.startsWith("InvoiceLine/SubInvoiceLine: ") ? "InvoiceLine/SubInvoiceLine" : value).toList();
    }

    private static byte[] toCii(byte[] ubl) {
        return SERVICE.convertUblToCiiContent(Path.of("invoice.xml"), ubl).xml();
    }

    private static byte[] toUbl(byte[] cii) {
        return SERVICE.convertCiiToUblContent(Path.of("target", "invoice.xml"), cii).xml();
    }

    /** The complete UBL fixture, read and closed, or a clear failure when it is missing. */
    private static byte[] completeUbl() throws IOException {
        try (InputStream fixture = ConversionLossTest.class.getResourceAsStream("complete-ubl-invoice.xml")) {
            if (fixture == null) {
                throw new IllegalStateException("The test fixture complete-ubl-invoice.xml is missing.");
            }
            return fixture.readAllBytes();
        }
    }
}
