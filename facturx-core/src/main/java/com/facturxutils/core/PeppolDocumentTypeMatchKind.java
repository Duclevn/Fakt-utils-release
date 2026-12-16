package com.facturxutils.core;

/**
 * Describes how an invoice document type was selected from an SMP service
 * group.  The values deliberately distinguish a literal registration from a
 * Peppol wildcard registration; both are valid document-type publications,
 * but the distinction is useful when explaining a compatibility result.
 */
public enum PeppolDocumentTypeMatchKind {
    EXACT,
    WILDCARD,
    NONE
}
