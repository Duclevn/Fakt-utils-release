package com.facturxutils.core;

/**
 * Per-document-type state of the SMP service-metadata fetch.
 */
public enum PeppolEndpointMetadataStatus {
    FETCHED,
    MISSING,
    FAILED,
    TRUNCATED,
    UNKNOWN
}
