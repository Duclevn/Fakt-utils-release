package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.InvoicePartyDetails;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.PeppolEndpointCandidate;
import com.facturxutils.core.PeppolEndpointState;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolParty;
import java.util.List;
import org.junit.jupiter.api.Test;

class InvoiceOverviewTest {
    private static final InvoiceSummary SUMMARY = new InvoiceSummary(
        "INV-42", "380", "2026-03-01", "Seller SAS", "Buyer SARL", "EUR", 3,
        "20.00", "120.00", "100.00", "urn:cen.eu:en16931:2017", "CII", "EN 16931", "vesid");

    private static PeppolEndpointCandidate eligible(PeppolParty party) {
        return new PeppolEndpointCandidate(party, "123456789", "0009", "SIRET-CODE",
            PeppolEndpointState.ELIGIBLE, new PeppolParticipantId("0009", "123456789"), "");
    }

    private static String value(List<InvoiceOverview.Row> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label)).map(InvoiceOverview.Row::value)
            .findFirst().orElse(null);
    }

    private static String hint(List<InvoiceOverview.Row> rows, String label) {
        return rows.stream().filter(row -> row.label().equals(label)).map(InvoiceOverview.Row::hint)
            .findFirst().orElse(null);
    }

    @Test
    void invoiceSectionNamesTheTypeCodeAndLeadsWithTheNumber() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.invoiceRows(SUMMARY);
        assertEquals(List.of("Invoice number", "Type code", "Issue date", "Line items", "Currency"),
            rows.stream().map(InvoiceOverview.Row::label).toList());
        // One text style for every value; only Amount due stands out.
        assertTrue(rows.stream().noneMatch(row -> row.strong() || row.mono()));
        assertEquals("380 (Commercial invoice)", value(rows, "Type code"));
        assertEquals("3", value(rows, "Line items"));
    }

    @Test
    void anUnknownTypeCodeShowsTheNumberAloneAndAMissingOneOmitsTheRow() {
        InvoiceSummary unknown = new InvoiceSummary("A", "999", "", "", "", "", 0, "", "", "", "", "", "", "");
        assertEquals("999", value(InvoiceOverview.invoiceRows(unknown), "Type code"));
        assertEquals(null, value(InvoiceOverview.invoiceRows(InvoiceSummary.empty()), "Type code"));
    }

    @Test
    void amountsCarryTheCurrencyAndAmountDueIsBold() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.amountRows(SUMMARY);
        assertEquals(List.of("Amount due", "Grand total", "Tax total"),
            rows.stream().map(InvoiceOverview.Row::label).toList());
        assertTrue(rows.getFirst().strong());
        assertEquals("100.00 EUR", value(rows, "Amount due"));
        assertEquals("120.00 EUR", value(rows, "Grand total"));
        assertEquals("20.00 EUR", value(rows, "Tax total"));
    }

    @Test
    void formatSectionListsFormatSyntaxAndProfile() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.formatRows(SUMMARY, "Factur-X");
        assertEquals("Factur-X", value(rows, "Format"));
        assertEquals("EN 16931", value(rows, "Profile"));
        assertEquals("urn:cen.eu:en16931:2017", value(rows, "Guideline"));
    }

    private static List<String> labels(List<InvoiceOverview.Row> rows) {
        return rows.stream().map(InvoiceOverview.Row::label).toList();
    }

    @Test
    void partyRowsShowCompanyVatCountryAndParticipantId() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.partyRows(PeppolParty.SELLER, SUMMARY,
            eligible(PeppolParty.SELLER), new InvoicePartyDetails(PeppolParty.SELLER, "FR12345678901", "TAX-1", "fr"));
        assertEquals(List.of("Company name", "VAT ID", "Country", "Participant ID"), labels(rows));
        assertEquals("Seller SAS", value(rows, "Company name"));
        assertEquals("FR12345678901", value(rows, "VAT ID"));
        assertEquals("France (FR)", value(rows, "Country"));
        assertEquals("0009:123456789", value(rows, "Participant ID"));
        assertTrue(rows.stream().noneMatch(row -> row.strong() || row.mono()));
        // The tooltips name the business terms; the participant ID's also names its scheme.
        assertEquals("Seller VAT identifier (BT-31)", hint(rows, "VAT ID"));
        assertEquals("Seller country code (BT-40)", hint(rows, "Country"));
        assertEquals("0009 — SIRET-CODE\nSeller electronic address (BT-34)", hint(rows, "Participant ID"));
    }

    @Test
    void withoutAVatIdTheTaxNumberShowsAndMissingValuesHaveNoRow() {
        List<InvoiceOverview.Row> taxNumber = InvoiceOverview.partyRows(PeppolParty.SELLER, SUMMARY, null,
            new InvoicePartyDetails(PeppolParty.SELLER, "", "201/113/40209", "DE"));
        assertEquals(List.of("Company name", "Tax number", "Country", "Participant ID"), labels(taxNumber));
        assertEquals("201/113/40209", value(taxNumber, "Tax number"));
        assertEquals("Seller tax registration identifier (BT-32)", hint(taxNumber, "Tax number"));
        assertEquals("Not available", value(taxNumber, "Participant ID"));
        assertEquals("Seller electronic address (BT-34)", hint(taxNumber, "Participant ID"));

        List<InvoiceOverview.Row> buyer = InvoiceOverview.partyRows(PeppolParty.BUYER, SUMMARY, null, null);
        assertEquals(List.of("Company name", "Participant ID"), labels(buyer));
        assertEquals("Buyer SARL", value(buyer, "Company name"));
        assertEquals("Buyer electronic address (BT-49)", hint(buyer, "Participant ID"));
        // An unknown country code is shown as the invoice gives it.
        assertEquals("XX", InvoiceOverview.countryDisplay("XX"));
    }

    @Test
    void anAddressThatIsNotAParticipantIdIsShownAsTheEndpointId() {
        PeppolEndpointCandidate badScheme = new PeppolEndpointCandidate(PeppolParty.BUYER, "152857363", "ZZZZ", "",
            PeppolEndpointState.INVALID_SCHEME, null, "schemeID is not an active Peppol participant scheme.");
        List<InvoiceOverview.Row> rows = InvoiceOverview.partyRows(PeppolParty.BUYER, SUMMARY, badScheme,
            new InvoicePartyDetails(PeppolParty.BUYER, "BE0123456789", "", "BE"));
        assertEquals(List.of("Company name", "VAT ID", "Country", "Endpoint ID"), labels(rows));
        assertEquals("152857363", value(rows, "Endpoint ID"));
        assertEquals("schemeID ZZZZ\nBuyer electronic address (BT-49)", hint(rows, "Endpoint ID"));
        assertEquals("Buyer VAT identifier (BT-48)", hint(rows, "VAT ID"));
        assertEquals("Buyer country code (BT-55)", hint(rows, "Country"));
    }

    @Test
    void theLookupButtonIsEnabledOnlyForAPeppolParticipantId() {
        InvoiceOverview.LookupTarget available = InvoiceOverview.lookupTarget(eligible(PeppolParty.BUYER));
        assertTrue(available.enabled());
        assertEquals("0009:123456789", available.identifier());

        InvoiceOverview.LookupTarget none = InvoiceOverview.lookupTarget(null);
        assertFalse(none.enabled());
        assertEquals("No Endpoint ID (electronic address) is declared in the invoice.", none.reason());

        PeppolEndpointCandidate email = new PeppolEndpointCandidate(PeppolParty.SELLER, "a@example.com", "EM", "",
            PeppolEndpointState.EMAIL, null, "Endpoint ID is an email address, not a Peppol participant ID.");
        InvoiceOverview.LookupTarget disabled = InvoiceOverview.lookupTarget(email);
        assertFalse(disabled.enabled());
        assertEquals("Endpoint ID is an email address, not a Peppol participant ID.", disabled.reason());

        PeppolEndpointCandidate badScheme = new PeppolEndpointCandidate(PeppolParty.SELLER, "x", "ZZZZ", "",
            PeppolEndpointState.INVALID_SCHEME, null, "schemeID is not an active Peppol participant scheme.");
        assertFalse(InvoiceOverview.lookupTarget(badScheme).enabled());
        // A wrong address in the invoice is a warning; an email address or none at all is not.
        assertTrue(InvoiceOverview.isInvoiceProblem(badScheme));
        assertFalse(InvoiceOverview.isInvoiceProblem(email));
        assertFalse(InvoiceOverview.isInvoiceProblem(null));
    }

    @Test
    void aPartyWithoutAParticipantIdOffersItsNameForADirectorySearch() {
        InvoiceSummary summary = new InvoiceSummary("A", "380", "", "  Acme \t GmbH ", "Buyer SA", "", 0, "", "", "",
            "", "", "", "");
        PeppolEndpointCandidate email = new PeppolEndpointCandidate(PeppolParty.SELLER, "a@example.com", "EM", "",
            PeppolEndpointState.EMAIL, null, "Endpoint ID is an email address, not a Peppol participant ID.");

        assertEquals("Acme GmbH", InvoiceOverview.directorySearchName(PeppolParty.SELLER, summary, email));
        assertEquals("Buyer SA", InvoiceOverview.directorySearchName(PeppolParty.BUYER, summary, null));
        // A usable participant ID is looked up, not searched; a party without a name offers nothing.
        assertEquals("", InvoiceOverview.directorySearchName(PeppolParty.BUYER, summary, eligible(PeppolParty.BUYER)));
        assertEquals("", InvoiceOverview.directorySearchName(PeppolParty.SELLER, InvoiceSummary.empty(), null));
        String longName = "x".repeat(300);
        InvoiceSummary longSummary = new InvoiceSummary("A", "", "", longName, "", "", 0, "", "", "", "", "", "", "");
        assertEquals(200, InvoiceOverview.directorySearchName(PeppolParty.SELLER, longSummary, null).length());
    }

    @Test
    void ciiDatesReadLikeUblDates() {
        assertEquals("2026-10-31", InvoiceOverview.isoDate("20261031"));
        assertEquals("2026-10-31", InvoiceOverview.isoDate("2026-10-31"));
        assertEquals("", InvoiceOverview.isoDate(""));
        assertEquals(null, InvoiceOverview.isoDate(null));
    }
}
