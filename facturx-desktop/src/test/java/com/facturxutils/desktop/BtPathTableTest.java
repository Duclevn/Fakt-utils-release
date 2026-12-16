package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class BtPathTableTest {
    private static final BtPathTable TABLE = BtPathTable.bundled();

    @Test
    void theBundledTableHasTheNamesAndPathsOfBothSyntaxes() {
        BtPathTable.Term term = TABLE.term("BT-34").orElseThrow();
        assertEquals("Seller electronic address", term.name());
        assertEquals("/rsm:CrossIndustryInvoice/rsm:SupplyChainTradeTransaction/ram:ApplicableHeaderTradeAgreement"
            + "/ram:SellerTradeParty/ram:URIUniversalCommunication/ram:URIID", term.cii());
        assertEquals("/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID", term.ubl());
        assertTrue(TABLE.term("BT-1").isPresent());
        assertTrue(TABLE.term("BT-999").isEmpty());
    }

    @Test
    void aCreditNoteUsesItsOwnRootAndLineNames() {
        BtPathTable.Term typeCode = TABLE.term("BT-3").orElseThrow();
        assertEquals("/CreditNote/cbc:CreditNoteTypeCode", typeCode.path(BtPathTable.Syntax.UBL, true));
        BtPathTable.Term sellerName = TABLE.term("BT-27").orElseThrow();
        assertTrue(sellerName.path(BtPathTable.Syntax.UBL, true).startsWith("/CreditNote/"));
        assertTrue(sellerName.path(BtPathTable.Syntax.UBL, false).startsWith("/Invoice/"));
    }

    @Test
    void aTermWithoutACreditNoteElementHasNoCreditNotePath() {
        BtPathTable.Term project = TABLE.term("BT-11").orElseThrow();
        assertEquals("/Invoice/cac:ProjectReference/cbc:ID", project.path(BtPathTable.Syntax.UBL, false));
        assertEquals("", project.path(BtPathTable.Syntax.UBL, true));
        assertTrue(BtPathTable.steps(project.path(BtPathTable.Syntax.UBL, true)).isEmpty());
    }

    @Test
    void theCiiPathsFollowTheEn16931Binding() {
        assertTrue(TABLE.term("BT-16").orElseThrow().cii()
            .contains("/ram:ApplicableHeaderTradeDelivery/ram:DespatchAdviceReferencedDocument/"));
        assertTrue(TABLE.term("BT-86").orElseThrow().cii()
            .endsWith("/ram:PayeeSpecifiedCreditorFinancialInstitution/ram:BICID"));
    }

    @Test
    void theChildOrderComesFromTheSchemas() {
        List<String> party = TABLE.childOrder(BtPathTable.Syntax.CII, "SellerTradeParty");
        assertTrue(party.indexOf("PostalTradeAddress") < party.indexOf("URIUniversalCommunication"));
        assertTrue(party.indexOf("URIUniversalCommunication") < party.indexOf("SpecifiedTaxRegistration"));
        assertTrue(TABLE.childOrder(BtPathTable.Syntax.UBL, "NoSuchElement").isEmpty());
    }

    @Test
    void theTermComesFromTheRuleIdOrTheMessage() {
        assertEquals(Optional.of("BT-34"), BtPathTable.termIdOf("BR-FR-13_BT-34", ""));
        assertEquals(Optional.of("BT-34"),
            BtPathTable.termIdOf("BR-FR-13", "[BR-FR-13]-The seller (BT-34) is required"));
        assertEquals(Optional.of("BT-8"), BtPathTable.termIdOf("BR-CO-3", "values of BT-008 and BT-8"));
    }

    @Test
    void theTermComesFromItsEnglishNameWhenNoIdIsGiven() {
        assertEquals(Optional.of("BT-34"),
            TABLE.termOf("PEPPOL-EN16931-R020", "Seller electronic address MUST be provided"));
        assertEquals(Optional.of("BT-24"),
            TABLE.termOf("BR-01", "An Invoice shall have a Specification identifier"));
        assertEquals(Optional.of("BT-34"), TABLE.termOf("BR-FR-13_BT-34", "Seller electronic address"));
    }

    @Test
    void aNameInsideALongerNameOrTwoNamesGiveNoTerm() {
        assertTrue(TABLE.termOf("X", "Seller name and Buyer name are required").isEmpty());
        assertTrue(TABLE.termOf("X", "Nothing about any term here").isEmpty());
        assertTrue(TABLE.termOf(null, null).isEmpty());
    }

    @Test
    void aFindingWithNoTermOrSeveralHasNone() {
        assertTrue(BtPathTable.termIdOf("BR-01", "An Invoice shall have a Specification identifier").isEmpty());
        assertTrue(BtPathTable.termIdOf("BR-CO-3", "BT-8 and BT-9 must not both be present").isEmpty());
        assertTrue(BtPathTable.termIdOf(null, null).isEmpty());
        assertFalse(BtPathTable.termIdOf("XBT-34", "BT-3456").isPresent());
    }

    @Test
    void aPathSplitsIntoPrefixesAndLocalNames() {
        List<BtPathTable.Step> steps = BtPathTable.steps("/Invoice/cac:Party/cbc:EndpointID");
        assertEquals(List.of(
            new BtPathTable.Step(null, "Invoice"),
            new BtPathTable.Step("cac", "Party"),
            new BtPathTable.Step("cbc", "EndpointID")), steps);
        assertTrue(BtPathTable.steps("/Invoice/cac:Party[1]").isEmpty());
    }
}
