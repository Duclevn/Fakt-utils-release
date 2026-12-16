package com.facturxutils.core;

import java.time.Instant;
import java.util.Objects;

public record PeppolLookupResult(
    PeppolEnvironment environment,
    PeppolStatus status,
    PeppolBillingCapability billingCapability,
    Instant checkedAt,
    String message,
    PeppolDiscoveryDetails discoveryDetails
) {
    public PeppolLookupResult(PeppolEnvironment environment, PeppolStatus status,
        PeppolBillingCapability billingCapability, Instant checkedAt, String message) {
        this(environment, status, billingCapability, checkedAt, message, PeppolDiscoveryDetails.empty());
    }

    public PeppolLookupResult {
        Objects.requireNonNull(environment, "environment");
        Objects.requireNonNull(status, "status");
        Objects.requireNonNull(billingCapability, "billingCapability");
        Objects.requireNonNull(checkedAt, "checkedAt");
        message = message == null ? "" : message;
        discoveryDetails = discoveryDetails == null ? PeppolDiscoveryDetails.empty() : discoveryDetails;
    }
}
