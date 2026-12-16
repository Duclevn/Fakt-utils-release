package com.facturxutils.core;

/**
 * Optional technical metadata emitted by a validation engine for a finding.
 *
 * @param sourceLocation source document or system identifier used during validation
 * @param test XPath/Schematron assertion expression that failed
 * @param role Schematron role or equivalent rule classification
 */
public record ValidationIssueDetails(
    String sourceLocation,
    String test,
    String role
) {
    public static final ValidationIssueDetails EMPTY = new ValidationIssueDetails("", "", "");

    public ValidationIssueDetails {
        sourceLocation = safe(sourceLocation);
        test = safe(test);
        role = safe(role);
    }

    public boolean isEmpty() {
        return sourceLocation.isBlank() && test.isBlank() && role.isBlank();
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
