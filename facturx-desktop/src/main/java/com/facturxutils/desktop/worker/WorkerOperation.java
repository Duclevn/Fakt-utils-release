package com.facturxutils.desktop.worker;

/** Heavy operations that can run in an isolated one-shot JVM. */
public enum WorkerOperation {
    INSPECT_PDF,
    VALIDATE_XML,
    VALIDATE_XML_FACTURX,
    VALIDATE_PDF,
    CONVERT_UBL_TO_CII,
    CONVERT_CII_TO_UBL,
    /** A CII or UBL invoice to a Factur-X PDF whose pages are drawn from the CII XML it carries. */
    CONVERT_TO_FACTURX,
    /** A CII or UBL invoice that meets XRechnung to a ZUGFeRD PDF with the profile XRECHNUNG. */
    CONVERT_TO_ZUGFERD_XRECHNUNG,
    VISUALIZE_XML_TO_PDF,
    /** A CII or UBL invoice to its anonymized copy, as XML. */
    ANONYMIZE_XML,
    /** A CII invoice to an anonymized Factur-X PDF drawn from the anonymized XML. */
    ANONYMIZE_TO_FACTURX,
    /** Participant identifiers and environments only; never invoice content. */
    PEPPOL_LOOKUP,
    /** Typed search text, its filters, a page and environments only; never invoice content. */
    PEPPOL_DIRECTORY_SEARCH,
    /** Asks GitHub for the newest release; the request has no input. */
    CHECK_FOR_UPDATES
}
