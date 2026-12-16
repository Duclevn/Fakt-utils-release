package com.facturxutils.core;

public record SaveOptions(
    boolean allowInvalidXml,
    boolean allowInvalidSchematron
) {
    /**
     * Source-compatible constructor for callers that only need the historical
     * all-XML-invalid policy.
     */
    public SaveOptions(boolean allowInvalidXml) {
        this(allowInvalidXml, false);
    }

    public static final SaveOptions STRICT = new SaveOptions(false, false);
    public static final SaveOptions ALLOW_INVALID_XML = new SaveOptions(true, false);
    /**
     * Allows business-rule (Schematron/SVRL) findings while retaining the
     * syntax, XML-schema, and PDF/container blockers.
     */
    public static final SaveOptions ALLOW_INVALID_SCHEMATRON = new SaveOptions(false, true);
}
