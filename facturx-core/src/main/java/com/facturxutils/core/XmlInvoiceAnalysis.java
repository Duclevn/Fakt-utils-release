package com.facturxutils.core;

import java.util.List;

/**
 * A single-parse snapshot used by interactive XML editors.
 *
 * @param peppolProcess the raw DDD process identifier candidate of the XML, as
 *     {@link PeppolService#determineProcessIdentifier(byte[])} reads it
 * @param parties the VAT identifier, tax registration and country of the seller and the buyer, in that order
 */
public record XmlInvoiceAnalysis(
    InvoiceSummary summary,
    List<PeppolEndpointCandidate> peppolEndpoints,
    String peppolDocumentType,
    boolean cdar,
    boolean cii,
    boolean ubl,
    String peppolProcess,
    List<InvoicePartyDetails> parties
) {
    public XmlInvoiceAnalysis {
        summary = summary == null ? InvoiceSummary.empty() : summary;
        peppolEndpoints = peppolEndpoints == null ? List.of() : List.copyOf(peppolEndpoints);
        peppolDocumentType = peppolDocumentType == null ? "" : peppolDocumentType;
        peppolProcess = peppolProcess == null ? "" : peppolProcess;
        parties = parties == null ? List.of() : List.copyOf(parties);
    }

    /** An analysis without the parties' tax and country details, as before they were carried here. */
    public XmlInvoiceAnalysis(
        InvoiceSummary summary,
        List<PeppolEndpointCandidate> peppolEndpoints,
        String peppolDocumentType,
        boolean cdar,
        boolean cii,
        boolean ubl,
        String peppolProcess
    ) {
        this(summary, peppolEndpoints, peppolDocumentType, cdar, cii, ubl, peppolProcess, List.of());
    }

    /** The details of one party; every value is empty when the invoice gives none. */
    public InvoicePartyDetails party(PeppolParty party) {
        return parties.stream().filter(details -> details.party() == party).findFirst()
            .orElse(InvoicePartyDetails.empty(party));
    }

    /** An analysis without a process identifier, as before it was carried here. */
    public XmlInvoiceAnalysis(
        InvoiceSummary summary,
        List<PeppolEndpointCandidate> peppolEndpoints,
        String peppolDocumentType,
        boolean cdar,
        boolean cii,
        boolean ubl
    ) {
        this(summary, peppolEndpoints, peppolDocumentType, cdar, cii, ubl, "");
    }
}
