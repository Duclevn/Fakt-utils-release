package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationLayer;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class MissingElementFinderTest {
    private static final BtPathTable TABLE = BtPathTable.bundled();
    private static final String RAM = "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100";
    private static final String RSM = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";
    private static final String SELLER_NAME_PATH = "/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction"
        + "/ram:ApplicableHeaderTradeAgreement/ram:SellerTradeParty/ram:Name";

    private static String cii(String ramPrefix, String seller) {
        return String.join("\n",
            "<?xml version=\"1.0\" encoding=\"UTF-8\"?>",
            "<rsm:CrossIndustryInvoice xmlns:rsm=\"" + RSM + "\" xmlns:" + ramPrefix + "=\"" + RAM + "\">",
            "  <rsm:SupplyChainTradeTransaction>",
            "    <" + ramPrefix + ":ApplicableHeaderTradeAgreement>",
            seller,
            "    </" + ramPrefix + ":ApplicableHeaderTradeAgreement>",
            "  </rsm:SupplyChainTradeTransaction>",
            "</rsm:CrossIndustryInvoice>");
    }

    private static final String SELLER_WITHOUT_ADDRESS = String.join("\n",
        "      <ram:SellerTradeParty>",
        "        <ram:Name>Seller</ram:Name>",
        "        <ram:PostalTradeAddress>",
        "          <ram:CountryID>FR</ram:CountryID>",
        "        </ram:PostalTradeAddress>",
        "        <ram:SpecifiedTaxRegistration>",
        "          <ram:ID schemeID=\"VA\">FR1</ram:ID>",
        "        </ram:SpecifiedTaxRegistration>",
        "      </ram:SellerTradeParty>");

    private static ValidationIssue issue(String code, String message, String location) {
        return new ValidationIssue(Severity.ERROR, ValidationLayer.FR_CTC, code, message, location);
    }

    @Test
    void aMissingCiiElementGoesWhereTheSchemaOrderPutsIt() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13_BT-34", "The seller electronic address is required", null)).orElseThrow();

        // After </ram:PostalTradeAddress> (line 9), before <ram:SpecifiedTaxRegistration> (line 10).
        assertEquals(10, missing.lineBefore());
        assertEquals(8, missing.indent());
        assertEquals("<ram:URIUniversalCommunication>", missing.tag());
        assertEquals("BT-34 Seller electronic address", missing.termLabel());
        assertEquals("SellerTradeParty / URIUniversalCommunication", missing.shortPath());
        assertEquals(10, ValidationLocations.lineAt(xml, missing.offset()));
        // <ram:SellerTradeParty> opens on line 5 and closes on line 13: the scope bar's lines.
        assertTrue(missing.hasScope());
        assertEquals(5, missing.scopeFirstLine());
        assertEquals(13, missing.scopeLastLine());
    }

    @Test
    void aMissingChildOfTheDocumentElementHasNoScope() {
        // Without rsm:ExchangedDocument the deepest existing ancestor of BT-1 is the document
        // element, whose scope would be the whole file.
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-02", "An Invoice shall have an Invoice number (BT-1).", null)).orElseThrow();

        assertEquals("CrossIndustryInvoice", missing.parentName());
        assertFalse(missing.hasScope());
    }

    @Test
    void aFindingOnTheRootStillBecomesAGhostLine() {
        // BR-FR-13 runs with the root as its context, so the validator reports the root.
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        Optional<MissingElementFinder.Missing> missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13", "BR-FR-13/BT-34 : the seller electronic address is required",
                "/rsm:CrossIndustryInvoice"));

        assertEquals(10, missing.orElseThrow().lineBefore());
    }

    @Test
    void anElementThatExistsWithAWrongValueIsNotMissing() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        assertTrue(MissingElementFinder.find(xml, TABLE,
            issue("BR-06", "BT-27 seller name is wrong", SELLER_NAME_PATH)).isEmpty());
    }

    @Test
    void aMessageThatOnlyNamesTheTermStillGivesAGhostLine() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("PEPPOL-EN16931-R020", "Seller electronic address MUST be provided", "/rsm:CrossIndustryInvoice"))
            .orElseThrow();
        assertEquals("BT-34", missing.termId());
        assertEquals("URIUniversalCommunication", missing.elementName().replaceFirst("^.*:", ""));
    }

    @Test
    void aFindingWithoutATermHasNoGhostLine() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);

        assertTrue(MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-99", "Something is wrong", "/rsm:CrossIndustryInvoice")).isEmpty());
        assertTrue(MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13_BT-999", "no such term", null)).isEmpty());
        assertTrue(MissingElementFinder.find("", TABLE, issue("BR-FR-13_BT-34", "", null)).isEmpty());
        assertTrue(MissingElementFinder.find("<other/>", TABLE, issue("BR-FR-13_BT-34", "", null)).isEmpty());
    }

    @Test
    void theTagUsesThePrefixTheDocumentDeclares() {
        String xml = cii("r", SELLER_WITHOUT_ADDRESS.replace("ram:", "r:"));

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13_BT-34", "", null)).orElseThrow();

        assertEquals("<r:URIUniversalCommunication>", missing.tag());
    }

    @Test
    void anElementAfterTheLastChildGoesBeforeTheClosingTag() {
        String seller = String.join("\n",
            "      <ram:SellerTradeParty>",
            "        <ram:Name>Seller</ram:Name>",
            "      </ram:SellerTradeParty>");
        String xml = cii("ram", seller);

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13_BT-34", "", null)).orElseThrow();

        // After <ram:Name> (line 6), before </ram:SellerTradeParty> (line 7).
        assertEquals(7, missing.lineBefore());
        assertEquals(8, missing.indent());
    }

    @Test
    void anAncestorWithoutChildrenTakesTheElementUnderItsStartTag() {
        String xml = cii("ram", "      <ram:SellerTradeParty>\n      </ram:SellerTradeParty>");

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-FR-13_BT-34", "", null)).orElseThrow();

        assertEquals(6, missing.lineBefore());
        assertEquals(8, missing.indent());
    }

    private static final String UBL_HEAD = "<%s xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:%s-2\""
        + " xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\""
        + " xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\">";

    private static String ubl(String root, String body) {
        return String.join("\n", "<?xml version=\"1.0\"?>", UBL_HEAD.formatted(root, root), body, "</" + root + ">");
    }

    @Test
    void aMissingUblElementGoesWhereTheSchemaOrderPutsIt() {
        String xml = ubl("Invoice", String.join("\n",
            "  <cac:AccountingSupplierParty>",
            "    <cac:Party>",
            "      <cac:PartyName><cbc:Name>Seller</cbc:Name></cac:PartyName>",
            "    </cac:Party>",
            "  </cac:AccountingSupplierParty>"));

        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("PEPPOL-EN16931-R020", "Seller electronic address (BT-34) MUST be provided", "/Invoice"))
            .orElseThrow();

        // EndpointID comes before PartyName: right under <cac:Party> (line 4).
        assertEquals(5, missing.lineBefore());
        assertEquals(6, missing.indent());
        assertEquals("<cbc:EndpointID>", missing.tag());
    }

    @Test
    void aCreditNoteIsReadWithItsOwnRoot() {
        String xml = ubl("CreditNote", String.join("\n",
            "  <cac:AccountingSupplierParty>",
            "    <cac:Party>",
            "      <cac:PartyName><cbc:Name>Seller</cbc:Name></cac:PartyName>",
            "    </cac:Party>",
            "  </cac:AccountingSupplierParty>"));

        assertTrue(MissingElementFinder.find(xml, TABLE, issue("R020", "BT-34", null)).isPresent());
        assertTrue(MissingElementFinder.find(xml, TABLE, issue("R001", "BT-1", null)).isPresent());
    }

    @Test
    void aTermMissingFromTheSecondLineIsNotSatisfiedByTheFirst() {
        String xml = ubl("Invoice", String.join("\n",
            "  <cac:InvoiceLine>",
            "    <cac:Item><cbc:Name>One</cbc:Name></cac:Item>",
            "  </cac:InvoiceLine>",
            "  <cac:InvoiceLine>",
            "    <cac:Item>",
            "      <cbc:Description>Two</cbc:Description>",
            "    </cac:Item>",
            "  </cac:InvoiceLine>"));

        // Without a place to start from, the first line has the name.
        assertTrue(MissingElementFinder.find(xml, TABLE, issue("BR-25", "Item name (BT-153)", null)).isEmpty());
        // The finding points at the second line's item.
        MissingElementFinder.Missing missing = MissingElementFinder.find(xml, TABLE,
            issue("BR-25", "Item name (BT-153)", "/Invoice/cac:InvoiceLine[2]/cac:Item")).orElseThrow();
        assertEquals("<cbc:Name>", missing.tag());
        assertTrue(missing.lineBefore() > 7, "the ghost line is inside the second invoice line");
    }

    @Test
    void theFindingsOfALocationsObjectAreSplitIntoGhostAndRealLines() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);
        ValidationLocations locations = new ValidationLocations(xml);
        ValidationIssue absent = issue("BR-FR-13_BT-34", "", "/rsm:CrossIndustryInvoice");
        ValidationIssue present = issue("BR-06", "BT-27", SELLER_NAME_PATH);

        assertEquals(10, locations.line(absent));
        assertTrue(locations.missing(absent).isPresent());
        assertEquals(6, locations.line(present));
        assertTrue(locations.missing(present).isEmpty());
    }

    @Test
    void oneGhostLineCarriesEveryRuleAndSetThatFoundTheElement() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);
        ValidationLocations locations = new ValidationLocations(xml);
        ValidationIssue current = new ValidationIssue(Severity.ERROR, ValidationLayer.FR_CTC,
            "BR-FR-13_BT-34", "", "/rsm:CrossIndustryInvoice");
        ValidationIssue profile = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE,
            "BR-FR-13_BT-34", "", "/rsm:CrossIndustryInvoice");

        List<XmlGutterMarks.Ghost> ghosts = XmlGutterMarks.ghostLines(locations, List.of(current, profile));

        assertEquals(1, ghosts.size());
        assertEquals(Messages.text("xml.missing", "BT-34 Seller electronic address", "BR-FR-13_BT-34",
                "FR CTC, " + Messages.text("invoice.profile.rules")),
            ghosts.getFirst().reason());
        assertEquals(10, ghosts.getFirst().lineBefore());
        assertEquals(5, ghosts.getFirst().scopeFirstLine());
        assertEquals(13, ghosts.getFirst().scopeLastLine());
    }

    @Test
    void aGhostLineIsAWarningOnlyWhenEveryFindingAboutItIsOne() {
        String xml = cii("ram", SELLER_WITHOUT_ADDRESS);
        ValidationLocations locations = new ValidationLocations(xml);
        ValidationIssue warning = new ValidationIssue(Severity.WARNING, ValidationLayer.FR_CTC,
            "BR-FR-13_BT-34", "", "/rsm:CrossIndustryInvoice");
        ValidationIssue error = new ValidationIssue(Severity.ERROR, ValidationLayer.PHIVE,
            "BR-FR-13_BT-34", "", "/rsm:CrossIndustryInvoice");

        assertTrue(XmlGutterMarks.ghostLines(locations, List.of(warning)).getFirst().warning());
        assertFalse(XmlGutterMarks.ghostLines(locations, List.of(warning, error)).getFirst().warning());
    }

    @Test
    void aUblLocationWithAnEmptyPrefixNarrowsTheSearchToItsLine() {
        String xml = ubl("Invoice", String.join("\n",
            "  <cac:InvoiceLine>",
            "    <cbc:ID>1</cbc:ID>",
            "    <cac:Item>",
            "      <cbc:Name>First</cbc:Name>",
            "    </cac:Item>",
            "  </cac:InvoiceLine>",
            "  <cac:InvoiceLine>",
            "    <cbc:ID>2</cbc:ID>",
            "    <cac:Item>",
            "      <cac:ClassifiedTaxCategory/>",
            "    </cac:Item>",
            "  </cac:InvoiceLine>"));
        MissingElementFinder.Source source = new MissingElementFinder.Source(xml);

        // phive writes the UBL default namespace as an empty prefix: /:Invoice[1].
        MissingElementFinder.Missing missing = MissingElementFinder.find(source, TABLE,
            issue("BR-25", "Each Invoice line shall contain the Item name (BT-153).", "/:Invoice[1]/cac:InvoiceLine[2]"))
            .orElseThrow();
        assertEquals("<cbc:Name>", missing.tag());
        assertEquals(12, missing.lineBefore());

        // The same source answers again from the tree it already built: the first line has its name.
        assertTrue(MissingElementFinder.find(source, TABLE,
            issue("BR-25", "Item name (BT-153)", "/:Invoice[1]/cac:InvoiceLine[1]")).isEmpty());
    }
}
