package com.facturxutils.core;

import java.time.Instant;

public record PeppolEndpointDetails(
    String documentType,
    String process,
    String transportProfile,
    String endpointUrl,
    String serviceDescription,
    Instant serviceActiveFrom,
    Instant serviceExpiresAt,
    String technicalContactUrl,
    String technicalInformationUrl,
    String certificateSubject,
    String certificateIssuer,
    Instant certificateValidFrom,
    Instant certificateValidUntil,
    boolean active
) {
    public PeppolEndpointDetails {
        documentType = text(documentType);
        process = text(process);
        transportProfile = text(transportProfile);
        endpointUrl = text(endpointUrl);
        serviceDescription = text(serviceDescription);
        technicalContactUrl = text(technicalContactUrl);
        technicalInformationUrl = text(technicalInformationUrl);
        certificateSubject = text(certificateSubject);
        certificateIssuer = text(certificateIssuer);
    }

    private static String text(String value) {
        return value == null ? "" : value;
    }
}
