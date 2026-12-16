package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helger.peppolid.peppol.doctype.EPredefinedDocumentTypeIdentifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Test;

class PeppolDocumentTypeFormatterTest {
    private static final String UBL_INVOICE =
        "busdox-docid-qns::urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##";
    private static final String UBL_CREDIT_NOTE =
        "busdox-docid-qns::urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2::CreditNote##";
    private static final String CII_INVOICE = "busdox-docid-qns::urn:un:unece:uncefact:data:standard:"
        + "CrossIndustryInvoice:100::CrossIndustryInvoice##";
    private static final String XRECHNUNG_3 =
        "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0";

    @Test
    void namesXRechnungLikeThePeppolDirectory() {
        assertEquals("XRechnung UBL Invoice V3.0",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE + XRECHNUNG_3 + "::2.1"));
        assertEquals("XRechnung UBL Credit Note V3.0",
            PeppolDocumentTypeFormatter.format(UBL_CREDIT_NOTE + XRECHNUNG_3 + "::2.1"));
        assertEquals("XRechnung CII Invoice V3.0",
            PeppolDocumentTypeFormatter.format(CII_INVOICE + XRECHNUNG_3 + "::D16B"));
    }

    @Test
    void namesPeppolBillingAndSelfBillingLikeThePeppolDirectory() {
        assertEquals("Peppol BIS Billing UBL Invoice V3",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1"));
        assertEquals("Peppol BIS Self-Billing UBL Invoice V3",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:selfbilling:3.0::2.1"));
        assertEquals("EN 16931 UBL Invoice",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE + "urn:cen.eu:en16931:2017::2.1"));
    }

    @Test
    void namesFrenchDocumentsLikeThePeppolDirectory() {
        assertEquals("France UBL Credit Note CIUS",
            PeppolDocumentTypeFormatter.format(UBL_CREDIT_NOTE
                + "urn:cen.eu:en16931:2017#compliant#urn:peppol:france:billing:cius:1.0::2.1"));
        assertEquals("France UBL Credit Note Extension",
            PeppolDocumentTypeFormatter.format(UBL_CREDIT_NOTE
                + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:extended:1.0::2.1"));
        assertEquals("France Factur-X",
            PeppolDocumentTypeFormatter.format("busdox-docid-qns::urn:peppol:doctype:pdf+xml##"
                + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:Factur-X:1.0::D22B"));
        assertEquals("France CDAR",
            PeppolDocumentTypeFormatter.format("busdox-docid-qns::urn:un:unece:uncefact:data:standard:"
                + "CrossDomainAcknowledgementAndResponse:100::CrossDomainAcknowledgementAndResponse##"
                + "urn:peppol:france:billing:cdv:1.0::D22B"));
    }

    @Test
    void usesOfficialPeppolNamesForRegisteredApplicationResponses() {
        String applicationResponse = "busdox-docid-qns::urn:oasis:names:specification:ubl:schema:xsd:"
            + "ApplicationResponse-2::ApplicationResponse##urn:fdc:peppol.eu:poacc:trns:";

        assertEquals("Peppol Invoice Response transaction 3.0",
            PeppolDocumentTypeFormatter.format(applicationResponse + "invoice_response:3::2.1"));
        assertEquals("Peppol Message Level Response transaction 3.0",
            PeppolDocumentTypeFormatter.format(applicationResponse + "mlr:3::2.1"));
    }

    @Test
    void everyPredefinedDocumentTypeGetsItsOfficialName() {
        for (var predefined : EPredefinedDocumentTypeIdentifier.values()) {
            assertEquals(predefined.getCommonName(), PeppolDocumentTypeFormatter.format(predefined.getURIEncoded()),
                predefined.getURIEncoded());
        }
    }

    @Test
    void predefinedDocumentTypesShareANameOnlyWhereThePeppolCodeListDoes() {
        Map<String, Set<String>> officialNamesByLabel = new HashMap<>();
        for (var predefined : EPredefinedDocumentTypeIdentifier.values()) {
            officialNamesByLabel.computeIfAbsent(PeppolDocumentTypeFormatter.format(predefined.getURIEncoded()),
                label -> new HashSet<>()).add(predefined.getCommonName());
        }
        List<String> merged = new ArrayList<>();
        officialNamesByLabel.forEach((label, names) -> {
            if (names.size() > 1) {
                merged.add(label + " <= " + names);
            }
        });
        assertTrue(merged.isEmpty(), "distinct document types share a label: " + merged);
    }

    @Test
    void namesAnUnlistedCiusByItsOwnSpecificationInsteadOfEn16931() {
        assertEquals("UBL Invoice — urn:example:cius:9.9 · EN 16931 compliant",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE
                + "urn:cen.eu:en16931:2017#compliant#urn:example:cius:9.9::2.1"));
        assertEquals("UBL Invoice — urn:example:extension:1 · EN 16931 conformant",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE + "urn:cen.eu:en16931:2017#compliant"
                + "#urn:fdc:peppol.eu:2017:poacc:billing:3.0#conformant#urn:example:extension:1::2.1"));
    }

    @Test
    void namesUnlistedReleasesOfKnownProfiles() {
        assertEquals("UBL Invoice — Peppol BIS Billing 3.0 · EN 16931 compliant",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE
                + "urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.2"));
        assertEquals("Factur-X PDF + XML — Factur-X 1.0 (D23B) · EN 16931 conformant",
            PeppolDocumentTypeFormatter.format("busdox-docid-qns::urn:peppol:doctype:pdf+xml##"
                + "urn:cen.eu:en16931:2017#conformant#urn:peppol:france:billing:Factur-X:1.0::D23B"));
        assertEquals("UBL Invoice — PINT Billing @zz-1",
            PeppolDocumentTypeFormatter.format("peppol-doctype-wildcard::urn:oasis:names:specification:ubl:"
                + "schema:xsd:Invoice-2::Invoice##urn:peppol:pint:billing-1@zz-1::2.1"));
        assertEquals("UBL Invoice — EN 16931",
            PeppolDocumentTypeFormatter.format(UBL_INVOICE + "urn:cen.eu:en16931:2017::2.2"));
    }

    @Test
    void namesAMissingOrUnknownType() {
        assertEquals("Other document", PeppolDocumentTypeFormatter.format(" "));
        assertEquals("Other document", PeppolDocumentTypeFormatter.format("busdox-docid-qns::urn:example:doc"));
    }
}
