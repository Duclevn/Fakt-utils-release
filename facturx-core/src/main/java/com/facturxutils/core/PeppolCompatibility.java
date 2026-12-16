package com.facturxutils.core;

import java.util.List;

/**
 * Structured result for Peppol receiver compatibility.
 *
 * <p>Document-type publication and advertised endpoint metadata availability
 * are intentionally separate.  An SMP can publish a document type while no
 * endpoint for the requested process is available, and a Factur-X hybrid PDF
 * can have an unresolved transport process even though its PDF document type
 * is published.  An active endpoint row is not an AS4 reachability test.</p>
 */
public record PeppolCompatibility(
    PeppolInvoiceSupport documentTypeStatus,
    String matchedSmpRegistration,
    PeppolDocumentTypeMatchKind documentTypeMatchKind,
    String requestedProcess,
    PeppolProcessEndpointSupport processEndpointStatus,
    String processEndpointReason,
    List<PeppolEndpointDetails> matchingEndpoints
) {
    public PeppolCompatibility {
        documentTypeStatus = documentTypeStatus == null
            ? PeppolInvoiceSupport.UNKNOWN : documentTypeStatus;
        matchedSmpRegistration = text(matchedSmpRegistration);
        documentTypeMatchKind = documentTypeMatchKind == null
            ? PeppolDocumentTypeMatchKind.NONE : documentTypeMatchKind;
        requestedProcess = text(requestedProcess);
        processEndpointStatus = processEndpointStatus == null
            ? PeppolProcessEndpointSupport.UNKNOWN : processEndpointStatus;
        processEndpointReason = text(processEndpointReason);
        matchingEndpoints = matchingEndpoints == null ? List.of() : List.copyOf(matchingEndpoints);
    }

    /** Compatibility alias for callers that prefer the shorter terminology. */
    public PeppolInvoiceSupport documentTypeSupport() {
        return documentTypeStatus;
    }

    /** Compatibility alias exposing the selected SMP document registration. */
    public String matchedDocumentType() {
        return matchedSmpRegistration;
    }

    /** Compatibility alias for UI and API callers describing endpoint metadata status. */
    public PeppolProcessEndpointSupport deliveryStatus() {
        return processEndpointStatus;
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
