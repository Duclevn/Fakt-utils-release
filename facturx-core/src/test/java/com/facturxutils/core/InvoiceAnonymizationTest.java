package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class InvoiceAnonymizationTest {
    /** Every value here identifies a party, a person, an account or the document, and must not survive. */
    private static final List<String> SECRETS = List.of(
        "Ateliers Dupont SARL", "FR32123456789", "784301772", "12 rue des Lilas", "Lyon", "69003",
        "Claire Martin", "claire.martin@dupont.example", "+33 4 72 00 00 00", "FR7630006000011234567890189",
        "Boulangerie Moreau", "FR55987654321", "Jean Moreau", "INV-2026-0042", "PO-778899",
        "Livraison au quai 3 avant midi");

    private final FacturxService service = new FacturxService();

    @TempDir
    Path tempDir;

    @Test
    void anonymizesCiiAndKeepsAmountsDatesAndProfile() {
        byte[] result = service.anonymizeXml(cii().getBytes(StandardCharsets.UTF_8));
        String xml = new String(result, StandardCharsets.UTF_8);

        for (String secret : SECRETS) {
            assertFalse(xml.contains(secret), "still contains " + secret);
        }
        assertTrue(xml.contains("urn:cen.eu:en16931:2017"), xml);
        assertTrue(xml.contains(">FRANONYMIZED-TAX-ID<"), xml);
        assertTrue(xml.contains("20260622"), xml);
        assertTrue(xml.contains("120.00"), xml);
        assertTrue(xml.contains("Consulting service"), xml);
        assertTrue(xml.contains(">FR<"), xml);
        InvoiceSummary summary = service.summarize(result);
        assertEquals("EUR", summary.currency());
    }

    @Test
    void anonymizesUblAndKeepsAmountsDatesAndProfile() {
        byte[] result = service.anonymizeXml(ubl().getBytes(StandardCharsets.UTF_8));
        String xml = new String(result, StandardCharsets.UTF_8);

        for (String secret : SECRETS) {
            assertFalse(xml.contains(secret), "still contains " + secret);
        }
        assertTrue(xml.contains("urn:fdc:peppol.eu:2017:poacc:billing:3.0"), xml);
        assertTrue(xml.contains(">FRANONYMIZED-TAX-ID<"), xml);
        assertTrue(xml.contains("2026-06-22"), xml);
        assertTrue(xml.contains("120.00"), xml);
        assertTrue(xml.contains("Consulting service"), xml);
        assertTrue(service.isUblSyntax(result));
    }

    @Test
    void refusesACopyWithoutDisclosingAPartyNameThatSurvivesAsAnItemName() {
        String seller = "Ateliers Dupont SARL";
        for (String invoice : List.of(cii(), ubl())) {
            String xml = invoice.replace("Consulting service", seller);
            FacturxException error = assertThrows(FacturxException.class,
                () -> service.anonymizeXml(xml.getBytes(StandardCharsets.UTF_8)));
            assertTrue(error.getMessage().contains("no copy was made"));
            assertFalse(error.getMessage().contains(seller));
        }
    }

    @Test
    void anonymizesAnAnonymizedInvoiceAgainAndAllowsAnInvoiceNumberReusedAsALineId() {
        byte[] once = service.anonymizeXml(ubl().getBytes(StandardCharsets.UTF_8));
        byte[] twice = service.anonymizeXml(once);
        assertTrue(service.isUblSyntax(twice));

        // The line ID equals the invoice number; the rules keep line IDs, the invoice number is replaced.
        String reused = ubl().replace("<cbc:ID>1</cbc:ID>", "<cbc:ID>INV-2026-0042</cbc:ID>");
        assertTrue(reused.indexOf("INV-2026-0042") != reused.lastIndexOf("INV-2026-0042"), "fixture changed");
        String xml = new String(service.anonymizeXml(reused.getBytes(StandardCharsets.UTF_8)),
            StandardCharsets.UTF_8);
        assertFalse(xml.contains("Ateliers Dupont SARL"));
    }

    @Test
    void anonymizedInvoiceStaysValidWhereTheOriginalWas() {
        byte[] original = ubl().getBytes(StandardCharsets.UTF_8);
        ValidationReport before = service.validateXml(original, "invoice.xml");
        ValidationReport after = service.validateXml(service.anonymizeXml(original), "invoice.xml");

        System.out.println("ANONYMIZED-UBL-BEFORE " + before.summary());
        before.issues().forEach(issue -> System.out.println("ANONYMIZED-UBL-BEFORE-ISSUE " + issue.severity()
            + " | " + issue.code() + " | " + issue.message()));
        after.issues().forEach(issue -> System.out.println("ANONYMIZED-UBL-ISSUE " + issue.severity()
            + " | " + issue.code() + " | " + issue.message()));
        assertTrue(after.issues().stream().noneMatch(ValidationIssue::fatal), after.summary());
        assertEquals(before.summary(), after.summary());
    }

    @Test
    void anAnonymizedFacturxStagesInTheGivenDirectoryAndLeavesNothingBehind() throws Exception {
        Path staging = Files.createDirectory(tempDir.resolve("job"));

        byte[] pdf = service.anonymizeToFacturx(cii().getBytes(StandardCharsets.UTF_8), staging);

        assertTrue(pdf.length > 0);
        try (var left = Files.list(staging)) {
            assertEquals(List.of(), left.toList());
        }
    }

    @Test
    void buildsAnAnonymizedFacturxWithoutAnyOriginalText() throws Exception {
        byte[] pdf = service.anonymizeToFacturx(cii().getBytes(StandardCharsets.UTF_8));
        Path file = tempDir.resolve("anonymized.pdf");
        Files.write(file, pdf);

        String pages;
        try (PDDocument document = Loader.loadPDF(pdf)) {
            pages = new PDFTextStripper().getText(document);
        }
        for (String secret : SECRETS) {
            assertFalse(pages.contains(secret), "page text still contains " + secret);
        }
        String embedded = new String(service.extractPrimaryXml(file), StandardCharsets.UTF_8);
        for (String secret : SECRETS) {
            assertFalse(embedded.contains(secret), "attached XML still contains " + secret);
        }
        assertTrue(embedded.contains("CrossIndustryInvoice"));

        ValidationReport report = service.validatePdf(file);
        System.out.println("ANONYMIZED-FACTURX-REPORT " + report.summary());
        report.issues().forEach(issue -> System.out.println("ANONYMIZED-FACTURX-ISSUE " + issue.severity()
            + " | " + issue.layer() + " | " + issue.code() + " | " + issue.message()));
    }

    @Test
    void refusesAUblInvoiceForAFacturx() {
        FacturxException error = assertThrows(FacturxException.class,
            () -> service.anonymizeToFacturx(ubl().getBytes(StandardCharsets.UTF_8)));
        assertTrue(error.getMessage().contains("UBL"), error.getMessage());
    }

    @Test
    void refusesXmlThatIsNotAnInvoice() {
        FacturxException error = assertThrows(FacturxException.class,
            () -> service.anonymizeXml("<order xmlns=\"urn:example\"><id>1</id></order>"
                .getBytes(StandardCharsets.UTF_8)));
        assertTrue(error.getMessage().startsWith("Anonymize needs a CII invoice"), error.getMessage());
    }

    @Test
    void refusesADoctypeBeforeAnyTransformation() {
        String withDoctype = cii().replace("<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///c:/x\">]>");
        assertThrows(FacturxException.class,
            () -> service.anonymizeXml(withDoctype.getBytes(StandardCharsets.UTF_8)));
    }

    static String cii() {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <rsm:CrossIndustryInvoice
                xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100"
                xmlns:qdt="urn:un:unece:uncefact:data:standard:QualifiedDataType:100"
                xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">
              <rsm:ExchangedDocumentContext>
                <ram:GuidelineSpecifiedDocumentContextParameter>
                  <ram:ID>urn:cen.eu:en16931:2017</ram:ID>
                </ram:GuidelineSpecifiedDocumentContextParameter>
              </rsm:ExchangedDocumentContext>
              <rsm:ExchangedDocument>
                <ram:ID>INV-2026-0042</ram:ID>
                <ram:TypeCode>380</ram:TypeCode>
                <ram:IssueDateTime>
                  <udt:DateTimeString format="102">20260622</udt:DateTimeString>
                </ram:IssueDateTime>
                <ram:IncludedNote>
                  <ram:Content>Livraison au quai 3 avant midi</ram:Content>
                </ram:IncludedNote>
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
                      <ram:RateApplicablePercent>20</ram:RateApplicablePercent>
                    </ram:ApplicableTradeTax>
                    <ram:SpecifiedTradeSettlementLineMonetarySummation>
                      <ram:LineTotalAmount>100.00</ram:LineTotalAmount>
                    </ram:SpecifiedTradeSettlementLineMonetarySummation>
                  </ram:SpecifiedLineTradeSettlement>
                </ram:IncludedSupplyChainTradeLineItem>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:Name>Ateliers Dupont SARL</ram:Name>
                    <ram:SpecifiedLegalOrganization>
                      <ram:ID schemeID="0002">784301772</ram:ID>
                    </ram:SpecifiedLegalOrganization>
                    <ram:DefinedTradeContact>
                      <ram:PersonName>Claire Martin</ram:PersonName>
                      <ram:TelephoneUniversalCommunication>
                        <ram:CompleteNumber>+33 4 72 00 00 00</ram:CompleteNumber>
                      </ram:TelephoneUniversalCommunication>
                      <ram:EmailURIUniversalCommunication>
                        <ram:URIID>claire.martin@dupont.example</ram:URIID>
                      </ram:EmailURIUniversalCommunication>
                    </ram:DefinedTradeContact>
                    <ram:PostalTradeAddress>
                      <ram:PostcodeCode>69003</ram:PostcodeCode>
                      <ram:LineOne>12 rue des Lilas</ram:LineOne>
                      <ram:CityName>Lyon</ram:CityName>
                      <ram:CountryID>FR</ram:CountryID>
                    </ram:PostalTradeAddress>
                    <ram:URIUniversalCommunication>
                      <ram:URIID schemeID="0225">784301772</ram:URIID>
                    </ram:URIUniversalCommunication>
                    <ram:SpecifiedTaxRegistration>
                      <ram:ID schemeID="VA">FR32123456789</ram:ID>
                    </ram:SpecifiedTaxRegistration>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:Name>Boulangerie Moreau</ram:Name>
                    <ram:DefinedTradeContact>
                      <ram:PersonName>Jean Moreau</ram:PersonName>
                    </ram:DefinedTradeContact>
                    <ram:PostalTradeAddress>
                      <ram:CountryID>FR</ram:CountryID>
                    </ram:PostalTradeAddress>
                    <ram:SpecifiedTaxRegistration>
                      <ram:ID schemeID="VA">FR55987654321</ram:ID>
                    </ram:SpecifiedTaxRegistration>
                  </ram:BuyerTradeParty>
                  <ram:BuyerOrderReferencedDocument>
                    <ram:IssuerAssignedID>PO-778899</ram:IssuerAssignedID>
                  </ram:BuyerOrderReferencedDocument>
                </ram:ApplicableHeaderTradeAgreement>
                <ram:ApplicableHeaderTradeDelivery/>
                <ram:ApplicableHeaderTradeSettlement>
                  <ram:InvoiceCurrencyCode>EUR</ram:InvoiceCurrencyCode>
                  <ram:SpecifiedTradeSettlementPaymentMeans>
                    <ram:TypeCode>58</ram:TypeCode>
                    <ram:PayeePartyCreditorFinancialAccount>
                      <ram:IBANID>FR7630006000011234567890189</ram:IBANID>
                    </ram:PayeePartyCreditorFinancialAccount>
                  </ram:SpecifiedTradeSettlementPaymentMeans>
                  <ram:ApplicableTradeTax>
                    <ram:CalculatedAmount>20.00</ram:CalculatedAmount>
                    <ram:TypeCode>VAT</ram:TypeCode>
                    <ram:BasisAmount>100.00</ram:BasisAmount>
                    <ram:CategoryCode>S</ram:CategoryCode>
                    <ram:RateApplicablePercent>20</ram:RateApplicablePercent>
                  </ram:ApplicableTradeTax>
                  <ram:SpecifiedTradePaymentTerms>
                    <ram:DueDateDateTime>
                      <udt:DateTimeString format="102">20260722</udt:DateTimeString>
                    </ram:DueDateDateTime>
                  </ram:SpecifiedTradePaymentTerms>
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
            """;
    }

    static String ubl() {
        return """
            <?xml version="1.0" encoding="UTF-8"?>
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0</cbc:CustomizationID>
              <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
              <cbc:ID>INV-2026-0042</cbc:ID>
              <cbc:IssueDate>2026-06-22</cbc:IssueDate>
              <cbc:DueDate>2026-07-22</cbc:DueDate>
              <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:Note>Livraison au quai 3 avant midi</cbc:Note>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cbc:BuyerReference>PO-778899</cbc:BuyerReference>
              <cac:AccountingSupplierParty>
                <cac:Party>
                  <cbc:EndpointID schemeID="0009">784301772</cbc:EndpointID>
                  <cac:PartyName>
                    <cbc:Name>Ateliers Dupont SARL</cbc:Name>
                  </cac:PartyName>
                  <cac:PostalAddress>
                    <cbc:StreetName>12 rue des Lilas</cbc:StreetName>
                    <cbc:CityName>Lyon</cbc:CityName>
                    <cbc:PostalZone>69003</cbc:PostalZone>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyTaxScheme>
                    <cbc:CompanyID>FR32123456789</cbc:CompanyID>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:PartyTaxScheme>
                  <cac:PartyLegalEntity>
                    <cbc:RegistrationName>Ateliers Dupont SARL</cbc:RegistrationName>
                    <cbc:CompanyID schemeID="0002">784301772</cbc:CompanyID>
                  </cac:PartyLegalEntity>
                  <cac:Contact>
                    <cbc:Name>Claire Martin</cbc:Name>
                    <cbc:Telephone>+33 4 72 00 00 00</cbc:Telephone>
                    <cbc:ElectronicMail>claire.martin@dupont.example</cbc:ElectronicMail>
                  </cac:Contact>
                </cac:Party>
              </cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty>
                <cac:Party>
                  <cbc:EndpointID schemeID="0009">98765432100017</cbc:EndpointID>
                  <cac:PostalAddress>
                    <cac:Country>
                      <cbc:IdentificationCode>FR</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyTaxScheme>
                    <cbc:CompanyID>FR55987654321</cbc:CompanyID>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:PartyTaxScheme>
                  <cac:PartyLegalEntity>
                    <cbc:RegistrationName>Boulangerie Moreau</cbc:RegistrationName>
                  </cac:PartyLegalEntity>
                  <cac:Contact>
                    <cbc:Name>Jean Moreau</cbc:Name>
                  </cac:Contact>
                </cac:Party>
              </cac:AccountingCustomerParty>
              <cac:PaymentMeans>
                <cbc:PaymentMeansCode>58</cbc:PaymentMeansCode>
                <cac:PayeeFinancialAccount>
                  <cbc:ID>FR7630006000011234567890189</cbc:ID>
                </cac:PayeeFinancialAccount>
              </cac:PaymentMeans>
              <cac:TaxTotal>
                <cbc:TaxAmount currencyID="EUR">20.00</cbc:TaxAmount>
                <cac:TaxSubtotal>
                  <cbc:TaxableAmount currencyID="EUR">100.00</cbc:TaxableAmount>
                  <cbc:TaxAmount currencyID="EUR">20.00</cbc:TaxAmount>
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
                <cbc:LineExtensionAmount currencyID="EUR">100.00</cbc:LineExtensionAmount>
                <cbc:TaxExclusiveAmount currencyID="EUR">100.00</cbc:TaxExclusiveAmount>
                <cbc:TaxInclusiveAmount currencyID="EUR">120.00</cbc:TaxInclusiveAmount>
                <cbc:PayableAmount currencyID="EUR">120.00</cbc:PayableAmount>
              </cac:LegalMonetaryTotal>
              <cac:InvoiceLine>
                <cbc:ID>1</cbc:ID>
                <cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
                <cbc:LineExtensionAmount currencyID="EUR">100.00</cbc:LineExtensionAmount>
                <cac:Item>
                  <cbc:Name>Consulting service</cbc:Name>
                  <cac:ClassifiedTaxCategory>
                    <cbc:ID>S</cbc:ID>
                    <cbc:Percent>20</cbc:Percent>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:ClassifiedTaxCategory>
                </cac:Item>
                <cac:Price>
                  <cbc:PriceAmount currencyID="EUR">100.00</cbc:PriceAmount>
                </cac:Price>
              </cac:InvoiceLine>
            </Invoice>
            """;
    }
}
