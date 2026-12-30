package com.facturxutils.desktop.worker;

import com.facturxutils.core.ValidationProfile;

import java.util.Objects;

/** Immutable parent-side request. Payloads are copied before a job is created. */
public record WorkerRequest(
    WorkerOperation operation,
    byte[] input,
    byte[] sourcePdf,
    String sourceName,
    String systemId,
    ValidationProfile validationProfile,
    String ruleSetVersion,
    String language
) {
    /** A rule-set version: letters, digits, dots, hyphens, underscores and plus signs. */
    private static final java.util.regex.Pattern RULE_SET_VERSION =
        java.util.regex.Pattern.compile("[A-Za-z0-9._+-]{1,64}");

    /** A request that runs the newest version of the detected rule set. */
    public WorkerRequest(WorkerOperation operation, byte[] input, byte[] sourcePdf, String sourceName,
                         String systemId, ValidationProfile validationProfile) {
        this(operation, input, sourcePdf, sourceName, systemId, validationProfile, "");
    }

    /** A request that draws no pages, so it names no language. */
    public WorkerRequest(WorkerOperation operation, byte[] input, byte[] sourcePdf, String sourceName,
                         String systemId, ValidationProfile validationProfile, String ruleSetVersion) {
        this(operation, input, sourcePdf, sourceName, systemId, validationProfile, ruleSetVersion, "");
    }

    /** The same request with the two-letter language of the invoice pages it draws. */
    public WorkerRequest withLanguage(String language) {
        return new WorkerRequest(operation, input, sourcePdf, sourceName, systemId, validationProfile, ruleSetVersion,
            language);
    }

    public WorkerRequest {
        operation = Objects.requireNonNull(operation, "operation");
        input = input == null ? new byte[0] : input.clone();
        sourcePdf = sourcePdf == null ? null : sourcePdf.clone();
        sourceName = safe(sourceName,
            isPdfOperation(operation) ? "invoice.pdf" : "invoice.xml");
        systemId = safe(systemId, sourceName);
        validationProfile = validationProfile == null ? ValidationProfile.DEFAULT : validationProfile;
        ruleSetVersion = ruleSetVersion == null ? "" : ruleSetVersion.strip();
        requireRuleSetVersion(ruleSetVersion);
        language = language == null ? "" : language;
        requireLanguage(language);
        WorkerPaths.requireSingleEntryName(sourceName, "sourceName");
        if (systemId.length() > WorkerProtocol.MAX_SYSTEM_ID_LENGTH) {
            throw new IllegalArgumentException("systemId is too long");
        }
        long inputLimit = isPdfOperation(operation)
            ? WorkerProtocol.MAX_SOURCE_BYTES
            : WorkerProtocol.MAX_XML_BYTES;
        if (input.length > inputLimit) {
            throw new IllegalArgumentException("input exceeds the worker "
                + (isPdfOperation(operation) ? "PDF" : "XML") + " limit");
        }
        if (sourcePdf != null && sourcePdf.length > WorkerProtocol.MAX_SOURCE_BYTES) {
            throw new IllegalArgumentException("sourcePdf exceeds the worker source limit");
        }
    }

    @Override
    public byte[] input() {
        return input.clone();
    }

    @Override
    public byte[] sourcePdf() {
        return sourcePdf == null ? null : sourcePdf.clone();
    }

    /** Empty (the newest version) or a well-formed version name; anything else is refused. */
    static void requireRuleSetVersion(String ruleSetVersion) {
        if (!ruleSetVersion.isEmpty() && !RULE_SET_VERSION.matcher(ruleSetVersion).matches()) {
            throw new IllegalArgumentException("ruleSetVersion is malformed");
        }
    }

    /** Empty (English) or a two-letter language code; anything else is refused. */
    static void requireLanguage(String language) {
        if (!language.isEmpty() && !language.matches("[a-z]{2}")) {
            throw new IllegalArgumentException("language is malformed");
        }
    }

    private static String safe(String value, String fallback) {
        String candidate = value == null ? "" : value.strip();
        return candidate.isEmpty() ? fallback : candidate;
    }

    private static boolean isPdfOperation(WorkerOperation operation) {
        return operation == WorkerOperation.INSPECT_PDF
            || operation == WorkerOperation.VALIDATE_PDF;
    }

    @Override
    public String toString() {
        return "WorkerRequest[operation=" + operation
            + ", inputBytes=" + input.length
            + ", sourcePdfBytes=" + (sourcePdf == null ? 0 : sourcePdf.length)
            + ", sourceName=" + sourceName
            + ", systemId=" + systemId
            + ", validationProfile=" + validationProfile
            + ", ruleSetVersion=" + ruleSetVersion
            + ", language=" + language + "]";
    }
}
