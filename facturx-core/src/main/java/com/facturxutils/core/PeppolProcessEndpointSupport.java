package com.facturxutils.core;

/**
 * Result of evaluating the process and advertised active endpoint metadata
 * after a document type has been selected.  This does not prove AS4
 * reachability or end-to-end delivery.
 */
public enum PeppolProcessEndpointSupport {
    SUPPORTED,
    AVAILABLE_REQUIRES_SELECTION,
    NOT_SUPPORTED,
    CHECKING,
    UNKNOWN
}
