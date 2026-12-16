package com.facturxutils.core;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record PeppolDiscoveryDetails(
    String smlDnsZone,
    String smpUrl,
    List<String> documentTypes,
    List<PeppolEndpointDetails> billingEndpoints,
    List<PeppolBusinessEntity> businessEntities,
    List<PeppolSmpCertificate> smpSigningCertificates,
    Map<String, PeppolEndpointMetadataStatus> endpointMetadataStatuses
) {
    private static final PeppolDiscoveryDetails EMPTY =
        new PeppolDiscoveryDetails("", "", List.of(), List.of(), List.of(), List.of(), Map.of());

    /**
     * Retains the constructor descriptor used before Business Card metadata
     * was added.
     */
    public PeppolDiscoveryDetails(String smlDnsZone, String smpUrl, List<String> documentTypes,
        List<PeppolEndpointDetails> billingEndpoints, List<PeppolBusinessEntity> businessEntities) {
        this(smlDnsZone, smpUrl, documentTypes, billingEndpoints, businessEntities, List.of(),
            inferStatuses(documentTypes, billingEndpoints, !billingEndpointsEmpty(billingEndpoints)));
    }

    public PeppolDiscoveryDetails(String smlDnsZone, String smpUrl, List<String> documentTypes,
        List<PeppolEndpointDetails> billingEndpoints) {
        this(smlDnsZone, smpUrl, documentTypes, billingEndpoints, List.of(), List.of(),
            inferStatuses(documentTypes, billingEndpoints, !billingEndpointsEmpty(billingEndpoints)));
    }

    /**
     * Retains the constructor descriptor used before endpoint completeness was
     * exposed while allowing the network client to state whether all selected
     * SMP service metadata responses were actually fetched.
     */
    public PeppolDiscoveryDetails(String smlDnsZone, String smpUrl, List<String> documentTypes,
        List<PeppolEndpointDetails> billingEndpoints, List<PeppolBusinessEntity> businessEntities,
        List<PeppolSmpCertificate> smpSigningCertificates) {
        this(smlDnsZone, smpUrl, documentTypes, billingEndpoints, businessEntities,
            smpSigningCertificates, inferStatuses(documentTypes, billingEndpoints,
                !billingEndpointsEmpty(billingEndpoints)));
    }

    /** Retains the endpoint-completeness constructor introduced previously. */
    public PeppolDiscoveryDetails(String smlDnsZone, String smpUrl, List<String> documentTypes,
        List<PeppolEndpointDetails> billingEndpoints, List<PeppolBusinessEntity> businessEntities,
        List<PeppolSmpCertificate> smpSigningCertificates, boolean endpointMetadataComplete) {
        this(smlDnsZone, smpUrl, documentTypes, billingEndpoints, businessEntities,
            smpSigningCertificates, inferStatuses(documentTypes, billingEndpoints, endpointMetadataComplete));
    }

    public PeppolDiscoveryDetails {
        smlDnsZone = smlDnsZone == null ? "" : smlDnsZone;
        smpUrl = smpUrl == null ? "" : smpUrl;
        documentTypes = documentTypes == null ? List.of() : List.copyOf(documentTypes);
        billingEndpoints = billingEndpoints == null ? List.of() : List.copyOf(billingEndpoints);
        businessEntities = businessEntities == null ? List.of() : List.copyOf(businessEntities);
        smpSigningCertificates = smpSigningCertificates == null ? List.of() : List.copyOf(smpSigningCertificates);
        Map<String, PeppolEndpointMetadataStatus> normalizedStatuses = new LinkedHashMap<>();
        if (endpointMetadataStatuses != null) {
            endpointMetadataStatuses.forEach((documentType, status) -> {
                if (documentType != null && !documentType.isBlank() && status != null) {
                    normalizedStatuses.put(documentType, status);
                }
            });
        }
        endpointMetadataStatuses = Map.copyOf(normalizedStatuses);
    }

    public static PeppolDiscoveryDetails empty() {
        return EMPTY;
    }

    public boolean available() {
        return !smlDnsZone.isBlank() || !smpUrl.isBlank() || !documentTypes.isEmpty()
            || !billingEndpoints.isEmpty() || !businessEntities.isEmpty() || !smpSigningCertificates.isEmpty();
    }

    /**
     * Whether every published document type has a known successful metadata
     * fetch.  New network results use the per-document map; this method is a
     * compatibility summary for older callers.
     */
    public boolean endpointMetadataComplete() {
        return !documentTypes.isEmpty() && documentTypes.stream()
            .allMatch(documentType -> endpointMetadataStatuses.get(documentType)
                == PeppolEndpointMetadataStatus.FETCHED);
    }

    public boolean endpointMetadataAvailable() {
        return endpointMetadataComplete();
    }

    /**
     * Returns the fetch state for one selected SMP document registration.
     * Legacy constructors infer a fetched state from a non-empty matching
     * endpoint row, or from their old complete flag when no per-DTI map was
     * supplied.
     */
    public PeppolEndpointMetadataStatus endpointMetadataStatus(String documentType) {
        PeppolEndpointMetadataStatus explicit = endpointMetadataStatuses.get(documentType);
        if (explicit != null) {
            return explicit;
        }
        boolean matchingEndpoint = billingEndpoints.stream()
            .anyMatch(endpoint -> endpoint.documentType().equals(documentType));
        if (matchingEndpoint || endpointMetadataComplete()) {
            return PeppolEndpointMetadataStatus.FETCHED;
        }
        return PeppolEndpointMetadataStatus.UNKNOWN;
    }

    private static boolean billingEndpointsEmpty(List<PeppolEndpointDetails> endpoints) {
        return endpoints == null || endpoints.isEmpty();
    }

    private static Map<String, PeppolEndpointMetadataStatus> inferStatuses(List<String> documentTypes,
        List<PeppolEndpointDetails> endpoints, boolean complete) {
        Map<String, PeppolEndpointMetadataStatus> statuses = new LinkedHashMap<>();
        if (documentTypes != null) {
            for (String documentType : documentTypes) {
                if (documentType == null || documentType.isBlank()) {
                    continue;
                }
                boolean hasEndpoint = endpoints != null && endpoints.stream()
                    .anyMatch(endpoint -> documentType.equals(endpoint.documentType()));
                statuses.put(documentType, hasEndpoint || complete
                    ? PeppolEndpointMetadataStatus.FETCHED : PeppolEndpointMetadataStatus.UNKNOWN);
            }
        }
        return statuses;
    }
}
