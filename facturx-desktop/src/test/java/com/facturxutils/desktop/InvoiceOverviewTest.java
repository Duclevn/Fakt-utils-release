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
        assertEquals(List.of(Messages.text("invoice.number"), Messages.text("type.code"), Messages.text("issue.date"), Messages.text("line.items"), Messages.text("currency")),
            rows.stream().map(InvoiceOverview.Row::label).toList());
        // One text style for every value; only Amount due stands out.
        assertTrue(rows.stream().noneMatch(row -> row.strong() || row.mono()));
        assertEquals(InvoiceTypeCodes.display("380"), value(rows, Messages.text("type.code")));
        assertEquals("3", value(rows, Messages.text("line.items")));
    }

    @Test
    void anUnknownTypeCodeShowsTheNumberAloneAndAMissingOneOmitsTheRow() {
        InvoiceSummary unknown = new InvoiceSummary("A", "999", "", "", "", "", 0, "", "", "", "", "", "", "");
        assertEquals("999", value(InvoiceOverview.invoiceRows(unknown), Messages.text("type.code")));
        assertEquals(null, value(InvoiceOverview.invoiceRows(InvoiceSummary.empty()), Messages.text("type.code")));
    }

    @Test
    void amountsCarryTheCurrencyAndAmountDueIsBold() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.amountRows(SUMMARY);
        assertEquals(List.of(Messages.text("amount.due"), Messages.text("grand.total"), Messages.text("tax.total")),
            rows.stream().map(InvoiceOverview.Row::label).toList());
        assertTrue(rows.getFirst().strong());
        assertEquals("100.00 EUR", value(rows, Messages.text("amount.due")));
        assertEquals("120.00 EUR", value(rows, Messages.text("grand.total")));
        assertEquals("20.00 EUR", value(rows, Messages.text("tax.total")));
    }

    @Test
    void formatSectionListsFormatSyntaxAndProfile() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.formatRows(SUMMARY, "Factur-X");
        assertEquals("Factur-X", value(rows, Messages.text("format")));
        assertEquals("EN 16931", value(rows, Messages.text("profile")));
        assertEquals("urn:cen.eu:en16931:2017", value(rows, Messages.text("guideline")));
    }

    @Test
    void theCoresFormatNamesAreSaidInTheUiLanguage() {
        assertEquals(Messages.text("format.standalone.xml"),
            value(InvoiceOverview.formatRows(SUMMARY, "Standalone XML"), Messages.text("format")));
        assertEquals(Messages.text("format.hybrid.pdf", "XRechnung"),
            value(InvoiceOverview.formatRows(SUMMARY, "XRechnung hybrid PDF"), Messages.text("format")));
        assertEquals(Messages.text("format.hybrid.pdf.invoice"),
            value(InvoiceOverview.formatRows(SUMMARY, "Hybrid PDF invoice"), Messages.text("format")));
    }

    private static List<String> labels(List<InvoiceOverview.Row> rows) {
        return rows.stream().map(InvoiceOverview.Row::label).toList();
    }

    @Test
    void partyRowsShowCompanyVatCountryAndParticipantId() {
        List<InvoiceOverview.Row> rows = InvoiceOverview.partyRows(PeppolParty.SELLER, SUMMARY,
            eligible(PeppolParty.SELLER), new InvoicePartyDetails(PeppolParty.SELLER, "FR12345678901", "TAX-1", "fr"));
        assertEquals(List.of(Messages.text("company.name"), Messages.text("vat.id"), Messages.text("country"), Messages.text("participant.id")), labels(rows));
        assertEquals("Seller SAS", value(rows, Messages.text("company.name")));
        assertEquals("FR12345678901", value(rows, Messages.text("vat.id")));
        assertEquals(CountryNames.name("FR") + " (FR)", value(rows, Messages.text("country")));
        assertEquals("0009:123456789", value(rows, Messages.text("participant.id")));
        assertTrue(rows.stream().noneMatch(row -> row.strong() || row.mono()));
        // The tooltips name the business terms; the participant ID's also names its scheme.
        assertEquals(Messages.text("seller.vat.identifier.bt.31"), hint(rows, Messages.text("vat.id")));
        assertEquals(Messages.text("seller.country.code.bt.40"), hint(rows, Messages.text("country")));
        assertEquals("0009 — SIRET-CODE\n" + Messages.text("seller.electronic.address.bt.34"), hint(rows, Messages.text("participant.id")));
    }

    @Test
    void withoutAVatIdTheTaxNumberShowsAndMissingValuesHaveNoRow() {
        List<InvoiceOverview.Row> taxNumber = InvoiceOverview.partyRows(PeppolParty.SELLER, SUMMARY, null,
            new InvoicePartyDetails(PeppolParty.SELLER, "", "201/113/40209", "DE"));
        assertEquals(List.of(Messages.text("company.name"), Messages.text("tax.number"), Messages.text("country"), Messages.text("participant.id")), labels(taxNumber));
        assertEquals("201/113/40209", value(taxNumber, Messages.text("tax.number")));
        assertEquals(Messages.text("seller.tax.registration.identifier.bt.32"), hint(taxNumber, Messages.text("tax.number")));
        assertEquals(Messages.text("not.available"), value(taxNumber, Messages.text("participant.id")));
        assertEquals(Messages.text("seller.electronic.address.bt.34"), hint(taxNumber, Messages.text("participant.id")));

        List<InvoiceOverview.Row> buyer = InvoiceOverview.partyRows(PeppolParty.BUYER, SUMMARY, null, null);
        assertEquals(List.of(Messages.text("company.name"), Messages.text("participant.id")), labels(buyer));
        assertEquals("Buyer SARL", value(buyer, Messages.text("company.name")));
        assertEquals(Messages.text("buyer.electronic.address.bt.49"), hint(buyer, Messages.text("participant.id")));
        // An unknown country code is shown as the invoice gives it.
        assertEquals("XX", InvoiceOverview.countryDisplay("XX"));
    }

    @Test
    void anAddressThatIsNotAParticipantIdIsShownAsTheEndpointId() {
        PeppolEndpointCandidate badScheme = new PeppolEndpointCandidate(PeppolParty.BUYER, "152857363", "ZZZZ", "",
            PeppolEndpointState.INVALID_SCHEME, null, "schemeID is not an active Peppol participant scheme.");
        List<InvoiceOverview.Row> rows = InvoiceOverview.partyRows(PeppolParty.BUYER, SUMMARY, badScheme,
            new InvoicePartyDetails(PeppolParty.BUYER, "BE0123456789", "", "BE"));
        assertEquals(List.of(Messages.text("company.name"), Messages.text("vat.id"), Messages.text("country"), Messages.text("endpoint.id")), labels(rows));
        assertEquals("152857363", value(rows, Messages.text("endpoint.id")));
        assertEquals("schemeID ZZZZ\n" + Messages.text("buyer.electronic.address.bt.49"), hint(rows, Messages.text("endpoint.id")));
        assertEquals(Messages.text("buyer.vat.identifier.bt.48"), hint(rows, Messages.text("vat.id")));
        assertEquals(Messages.text("buyer.country.code.bt.55"), hint(rows, Messages.text("country")));
    }

    @Test
    void theLookupButtonIsEnabledOnlyForAPeppolParticipantId() {
        InvoiceOverview.LookupTarget available = InvoiceOverview.lookupTarget(eligible(PeppolParty.BUYER));
        assertTrue(available.enabled());
        assertEquals("0009:123456789", available.identifier());

        InvoiceOverview.LookupTarget none = InvoiceOverview.lookupTarget(null);
        assertFalse(none.enabled());
        assertEquals(Messages.text("no.endpoint.id.electronic.address.is.declared"), none.reason());

        PeppolEndpointCandidate email = new PeppolEndpointCandidate(PeppolParty.SELLER, "a@example.com", "EM", "",
            PeppolEndpointState.EMAIL, null, "Endpoint ID is an email address, not a Peppol participant ID.");
        InvoiceOverview.LookupTarget disabled = InvoiceOverview.lookupTarget(email);
        assertFalse(disabled.enabled());
        assertEquals(Messages.text("endpoint.EMAIL"), disabled.reason());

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
