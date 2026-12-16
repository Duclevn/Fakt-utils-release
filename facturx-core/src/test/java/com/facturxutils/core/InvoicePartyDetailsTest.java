package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class InvoicePartyDetailsTest {
    private final FacturxService service = new FacturxService();

    private XmlInvoiceAnalysis analyze(String xml) {
        return service.analyzeXml(xml.getBytes(StandardCharsets.UTF_8));
    }

    @Test
    void ciiGivesTheVatIdTaxNumberAndCountryOfBothParties() {
        XmlInvoiceAnalysis analysis = analyze("""
            <rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100"
                xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100">
              <rsm:SupplyChainTradeTransaction>
                <ram:ApplicableHeaderTradeAgreement>
                  <ram:SellerTradeParty>
                    <ram:Name>Seller SAS</ram:Name>
                    <ram:PostalTradeAddress><ram:CountryID>FR</ram:CountryID></ram:PostalTradeAddress>
                    <ram:SpecifiedTaxRegistration><ram:ID schemeID="FC">12/345/67890</ram:ID></ram:SpecifiedTaxRegistration>
                    <ram:SpecifiedTaxRegistration><ram:ID schemeID="VA"> FR12345678901 </ram:ID></ram:SpecifiedTaxRegistration>
                  </ram:SellerTradeParty>
                  <ram:BuyerTradeParty>
                    <ram:Name>Buyer GmbH</ram:Name>
                    <ram:PostalTradeAddress><ram:CountryID>DE</ram:CountryID></ram:PostalTradeAddress>
                  </ram:BuyerTradeParty>
                </ram:ApplicableHeaderTradeAgreement>
              </rsm:SupplyChainTradeTransaction>
            </rsm:CrossIndustryInvoice>
            """);
        assertEquals(new InvoicePartyDetails(PeppolParty.SELLER, "FR12345678901", "12/345/67890", "FR"),
            analysis.party(PeppolParty.SELLER));
        assertEquals(new InvoicePartyDetails(PeppolParty.BUYER, "", "", "DE"), analysis.party(PeppolParty.BUYER));
    }

    @Test
    void ublTellsTheVatSchemeFromAnotherTaxScheme() {
        XmlInvoiceAnalysis analysis = analyze("""
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cac:AccountingSupplierParty><cac:Party>
                <cac:PostalAddress><cac:Country><cbc:IdentificationCode>NO</cbc:IdentificationCode></cac:Country></cac:PostalAddress>
                <cac:PartyTaxScheme><cbc:CompanyID>Foretaksregisteret</cbc:CompanyID><cac:TaxScheme><cbc:ID>TAX</cbc:ID></cac:TaxScheme></cac:PartyTaxScheme>
                <cac:PartyTaxScheme><cbc:CompanyID>NO999999999MVA</cbc:CompanyID><cac:TaxScheme><cbc:ID>VAT</cbc:ID></cac:TaxScheme></cac:PartyTaxScheme>
              </cac:Party></cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty><cac:Party>
                <cac:PostalAddress><cac:Country><cbc:IdentificationCode>SE</cbc:IdentificationCode></cac:Country></cac:PostalAddress>
                <cac:PartyTaxScheme><cbc:CompanyID>SE556677889901</cbc:CompanyID><cac:TaxScheme><cbc:ID>VAT</cbc:ID></cac:TaxScheme></cac:PartyTaxScheme>
              </cac:Party></cac:AccountingCustomerParty>
            </Invoice>
            """);
        assertEquals(new InvoicePartyDetails(PeppolParty.SELLER, "NO999999999MVA", "Foretaksregisteret", "NO"),
            analysis.party(PeppolParty.SELLER));
        assertEquals(new InvoicePartyDetails(PeppolParty.BUYER, "SE556677889901", "", "SE"),
            analysis.party(PeppolParty.BUYER));
    }

    @Test
    void anXmlWithoutPartiesGivesEmptyDetails() {
        XmlInvoiceAnalysis analysis = analyze("<other/>");
        assertEquals(InvoicePartyDetails.empty(PeppolParty.SELLER), analysis.party(PeppolParty.SELLER));
        // The older constructor carries no details.
        XmlInvoiceAnalysis older = new XmlInvoiceAnalysis(InvoiceSummary.empty(), null, "", false, false, false, "");
        assertEquals(InvoicePartyDetails.empty(PeppolParty.BUYER), older.party(PeppolParty.BUYER));
    }
}
