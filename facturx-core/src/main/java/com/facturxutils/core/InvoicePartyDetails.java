package com.facturxutils.core;

/**
 * What an invoice says about one party besides its name and electronic address: the VAT identifier
 * (BT-31 for the seller, BT-48 for the buyer), another tax registration identifier (BT-32 for the seller;
 * a CII buyer may carry one too) and the country code of the postal address (BT-40, BT-55). A value the
 * invoice does not give is an empty string.
 */
public record InvoicePartyDetails(PeppolParty party, String vatId, String taxRegistrationId, String countryCode) {
    public InvoicePartyDetails {
        vatId = clean(vatId);
        taxRegistrationId = clean(taxRegistrationId);
        countryCode = clean(countryCode);
    }

    /** A party the invoice gives none of these values for. */
    public static InvoicePartyDetails empty(PeppolParty party) {
        return new InvoicePartyDetails(party, "", "", "");
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }
}
