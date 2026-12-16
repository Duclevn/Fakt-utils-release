package com.facturxutils.core;

interface PeppolNetworkClient {
    NetworkResult lookup(PeppolParticipantId participantId, PeppolEnvironment environment) throws Exception;

    record NetworkResult(boolean registered, PeppolBillingCapability billingCapability, String message,
        PeppolDiscoveryDetails discoveryDetails) {
        NetworkResult(boolean registered, PeppolBillingCapability billingCapability, String message) {
            this(registered, billingCapability, message, PeppolDiscoveryDetails.empty());
        }
    }
}
