package com.facturxutils.core;

/** How a Peppol Directory search ended. */
public enum PeppolDirectoryStatus {
    /** The Directory answered; the result may hold no match. */
    FOUND,
    /** The Directory asked to wait (HTTP 429). */
    RATE_LIMITED,
    /** The Directory could not be reached or gave no usable answer. This says nothing about registration. */
    FAILED
}
