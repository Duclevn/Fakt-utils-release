package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/**
 * A Peppol BIS Billing 3.0 invoice declares itself through its CustomizationID, so the default
 * (`Auto`) rule set already runs the Peppol rules: DDD names the Peppol VESID and phive executes it.
 * This guards that route across phive-rules and DDD upgrades.
 */
class PeppolBisValidationTest {
    private static final String PEPPOL_BIS_BILLING =
        "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0";
    private static final String BUYER_ENDPOINT =
        "      <cbc:EndpointID schemeID=\"0088\">5790000000029</cbc:EndpointID>\n";

    private final FacturxService service = new FacturxService();

    @Test
    void autoValidatesAPeppolBisInvoiceWithThePeppolRuleSet() {
        ValidationReport report = validate(invoice(BUYER_ENDPOINT));

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.DDD
                && issue.code().equals("VESID")
                && issue.message().startsWith("eu.peppol.bis3:invoice:")), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().endsWith("NOT-REGISTERED")),
            report.issues().toString());
        assertFalse(report.hasFatalErrors(), report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(ValidationIssue::blocking), report.issues().toString());
    }

    @Test
    void autoReportsAPeppolOnlyRule() {
        // EN 16931 does not require the buyer's electronic address (BT-49); Peppol BIS does.
        ValidationReport report = validate(invoice(""));

        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.layer() == ValidationLayer.PHIVE
                && issue.blocking()
                && issue.code().equals("PEPPOL-EN16931-R010")), report.issues().toString());
    }

    @Test
    void autoStatesTheRuleSetAndItsRegisteredVersions() {
        ValidationReport report = validate(invoice(BUYER_ENDPOINT));

        RuleSetVersions versions = RuleSetVersions.of(report).orElseThrow();
        assertEquals("eu.peppol.bis3:invoice", versions.ruleSet());
        // Auto runs the version in force for the document, which is the newest one unless that release
        // is registered ahead of its validity date (BIS 3.1.0 is, until 2027-02-22).
        assertTrue(versions.defaultUsed(), versions.toString());
        assertTrue(versions.versions().size() >= 2, versions.toString());
        assertEquals(versions.versions().stream().distinct().toList(), versions.versions());
        // Each version keeps phive's name, which names the rule set and the version.
        assertEquals(versions.versions().size(), versions.names().size());
        assertTrue(versions.usedName().contains("Peppol") && versions.usedName().contains(versions.usedVersion()),
            versions.usedName());
    }

    @Test
    void validatesWithAnOlderVersionOfTheDetectedRuleSet() {
        RuleSetVersions latest = RuleSetVersions.of(validate(invoice(""))).orElseThrow();
        String older = latest.versions().get(latest.versions().indexOf(latest.defaultVersion()) + 1);

        ValidationReport report = service.validateXml(invoice("").getBytes(StandardCharsets.UTF_8),
            "peppol-bis.xml", ValidationProfile.DEFAULT, older);

        RuleSetVersions used = RuleSetVersions.of(report).orElseThrow();
        assertEquals(older, used.usedVersion());
        assertFalse(used.defaultUsed());
        assertTrue(used.olderThanDefault());
        assertEquals(latest.defaultVersion(), used.defaultVersion());
        assertEquals(latest.versions(), used.versions());
        assertTrue(report.issues().stream().anyMatch(issue ->
            issue.code().equals(RuleSetVersions.CODE) && issue.message().contains("chosen instead of the default")),
            report.issues().toString());
        // The older rules ran: the Peppol-only rule still fires, and no rule set failed to run.
        assertTrue(report.issues().stream().anyMatch(issue -> issue.code().equals("PEPPOL-EN16931-R010")),
            report.issues().toString());
        assertFalse(report.issues().stream().anyMatch(issue -> issue.code().endsWith("ERROR")),
            report.issues().toString());
    }

    @Test
    void aVersionTheRuleSetDoesNotRegisterIsAFatalFinding() {
        ValidationReport report = service.validateXml(invoice(BUYER_ENDPOINT).getBytes(StandardCharsets.UTF_8),
            "peppol-bis.xml", ValidationProfile.DEFAULT, "1999.1");

        assertTrue(report.issues().stream().anyMatch(issue -> issue.fatal()
            && issue.code().equals(RuleSetVersions.UNAVAILABLE_CODE)), report.issues().toString());
        assertTrue(RuleSetVersions.of(report).isEmpty());
    }

    private ValidationReport validate(String xml) {
        return service.validateXml(xml.getBytes(StandardCharsets.UTF_8), "peppol-bis.xml", ValidationProfile.DEFAULT);
    }

    private static String invoice(String buyerEndpoint) {
        return """
            <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
                xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
                xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
              <cbc:CustomizationID>%1$s</cbc:CustomizationID>
              <cbc:ProfileID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</cbc:ProfileID>
              <cbc:ID>PEPPOL-TEST-1</cbc:ID>
              <cbc:IssueDate>2026-11-24</cbc:IssueDate>
              <cbc:DueDate>2026-12-24</cbc:DueDate>
              <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
              <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
              <cbc:BuyerReference>REF-1</cbc:BuyerReference>
              <cac:AccountingSupplierParty>
                <cac:Party>
                  <cbc:EndpointID schemeID="0088">5790000000012</cbc:EndpointID>
                  <cac:PostalAddress>
                    <cbc:StreetName>1 Example Street</cbc:StreetName>
                    <cbc:CityName>Luxembourg</cbc:CityName>
                    <cbc:PostalZone>1111</cbc:PostalZone>
                    <cac:Country>
                      <cbc:IdentificationCode>LU</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyTaxScheme>
                    <cbc:CompanyID>LU12345613</cbc:CompanyID>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:PartyTaxScheme>
                  <cac:PartyLegalEntity>
                    <cbc:RegistrationName>Example Seller</cbc:RegistrationName>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingSupplierParty>
              <cac:AccountingCustomerParty>
                <cac:Party>
            %2$s      <cac:PostalAddress>
                    <cbc:StreetName>2 Example Street</cbc:StreetName>
                    <cbc:CityName>Luxembourg</cbc:CityName>
                    <cbc:PostalZone>2222</cbc:PostalZone>
                    <cac:Country>
                      <cbc:IdentificationCode>LU</cbc:IdentificationCode>
                    </cac:Country>
                  </cac:PostalAddress>
                  <cac:PartyLegalEntity>
                    <cbc:RegistrationName>Example Buyer</cbc:RegistrationName>
                  </cac:PartyLegalEntity>
                </cac:Party>
              </cac:AccountingCustomerParty>
              <cac:TaxTotal>
                <cbc:TaxAmount currencyID="EUR">17.00</cbc:TaxAmount>
                <cac:TaxSubtotal>
                  <cbc:TaxableAmount currencyID="EUR">100.00</cbc:TaxableAmount>
                  <cbc:TaxAmount currencyID="EUR">17.00</cbc:TaxAmount>
                  <cac:TaxCategory>
                    <cbc:ID>S</cbc:ID>
                    <cbc:Percent>17</cbc:Percent>
                    <cac:TaxScheme>
                      <cbc:ID>VAT</cbc:ID>
                    </cac:TaxScheme>
                  </cac:TaxCategory>
                </cac:TaxSubtotal>
              </cac:TaxTotal>
              <cac:LegalMonetaryTotal>
                <cbc:LineExtensionAmount currencyID="EUR">100.00</cbc:LineExtensionAmount>
                <cbc:TaxExclusiveAmount currencyID="EUR">100.00</cbc:TaxExclusiveAmount>
                <cbc:TaxInclusiveAmount currencyID="EUR">117.00</cbc:TaxInclusiveAmount>
                <cbc:PayableAmount currencyID="EUR">117.00</cbc:PayableAmount>
              </cac:LegalMonetaryTotal>
              <cac:InvoiceLine>
                <cbc:ID>1</cbc:ID>
                <cbc:InvoicedQuantity unitCode="C62">1</cbc:InvoicedQuantity>
                <cbc:LineExtensionAmount currencyID="EUR">100.00</cbc:LineExtensionAmount>
                <cac:Item>
                  <cbc:Name>Consulting service</cbc:Name>
                  <cac:ClassifiedTaxCategory>
                    <cbc:ID>S</cbc:ID>
                    <cbc:Percent>17</cbc:Percent>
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
            """.formatted(PEPPOL_BIS_BILLING, buyerEndpoint);
    }
}
