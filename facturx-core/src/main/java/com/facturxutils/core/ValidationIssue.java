package com.facturxutils.core;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public record ValidationIssue(
    Severity severity,
    ValidationLayer layer,
    String code,
    String message,
    String location,
    String artefact
) {
    /** Code of an error of the XML schema (XSD), which names no rule of its own. */
    public static final String XSD_CODE = "XSD";
    /** Code of the informational finding that says a layer's business rules were skipped after an XSD error. */
    public static final String RULES_NOT_RUN_CODE = "RULES-NOT-RUN";
    /**
     * Code of the warning that only the EN 16931 rules ran, because the app has no rule set for the invoice's own
     * specification. The message ends with that specification (BT-24).
     */
    public static final String BASE_RULES_ONLY_CODE = "EN16931-RULES-ONLY";

    public ValidationIssue(Severity severity, ValidationLayer layer, String code, String message, String location) {
        this(severity, layer, code, message, location, "");
    }

    public boolean fatal() {
        return severity == Severity.FATAL;
    }

    public boolean error() {
        return severity == Severity.ERROR;
    }

    public boolean blocking() {
        return fatal() || error();
    }

    public boolean warning() {
        return severity == Severity.WARNING;
    }

    public String validationLibLabel() {
        return layer.displayLabel();
    }

    public String displayLocation() {
        String value = location == null ? "" : location.strip();
        if (value.isBlank()) {
            return defaultContext();
        }
        if (isSourceDocumentLocation(value)) {
            return sourceDocumentContext(value);
        }
        return value;
    }

    private String defaultContext() {
        return switch (layer) {
            case INPUT -> "Input document";
            case XML -> "XML document";
            case DDD -> "Document profile";
            case PHIVE -> "Validation rule";
            case FR_CTC -> "France CTC rule";
            case FR_RFE_XSD -> "Official FNFE structural schema";
            case FR_RFE_PROFILE, FR_RFE_EXTENDED -> "Official FNFE profile artefact";
            case FR_RFE, FR_RFE_WARNING -> "Official FNFE French reform artefact";
            case AT_GOV -> "Austrian public sector rule";
            case IT_SDI -> "SdI check";
            case PL_KSEF -> "KSeF check";
            case KALTBLUT -> "Hybrid PDF check";
            case MUSTANG -> "Mustang report";
            case SAVE -> "Save operation";
        };
    }

    private String sourceDocumentContext(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        if (layer == ValidationLayer.KALTBLUT || layer == ValidationLayer.MUSTANG) {
            return lower.endsWith(".pdf") ? "PDF / embedded XML check" : "XML format check";
        }
        if (layer == ValidationLayer.PHIVE) {
            return phiveRuleContext();
        }
        if (layer == ValidationLayer.FR_CTC) {
            return franceCtcRuleContext();
        }
        if (layer == ValidationLayer.FR_RFE_XSD
            || layer == ValidationLayer.FR_RFE_PROFILE
            || layer == ValidationLayer.FR_RFE
            || layer == ValidationLayer.FR_RFE_EXTENDED
            || layer == ValidationLayer.FR_RFE_WARNING) {
            return franceRfeRuleContext();
        }
        return switch (layer) {
            case XML -> "XML document";
            case DDD -> "Document profile";
            default -> value;
        };
    }

    private String phiveRuleContext() {
        String businessTerm = firstMatch("\\bBT-\\d+\\b", code, message);
        if (!businessTerm.isBlank()) {
            return "Business term " + businessTerm;
        }

        String isoCodeList = firstMatch("\\bISO(?: code list)? \\d{3,5}(?:-\\d+)?\\b", message, code);
        if (!isoCodeList.isBlank()) {
            return "Code list " + isoCodeList.replace("ISO code list ", "ISO ");
        }

        String normalizedCode = safe(code).toUpperCase(Locale.ROOT);
        if (normalizedCode.equals(XSD_CODE)) {
            return "XML schema";
        }
        if (normalizedCode.startsWith("BR-CL-")) {
            return "Code list rule";
        }
        if (normalizedCode.startsWith("BR-FR-")) {
            return "France CTC rule";
        }
        if (normalizedCode.startsWith("BR-")) {
            return "Business rule";
        }
        return "Validation rule";
    }

    private String franceRfeRuleContext() {
        String businessTerm = firstMatch("\\bBT-\\d+\\b", code, message);
        if (!businessTerm.isBlank()) {
            return "Business term " + businessTerm;
        }
        String normalizedCode = safe(code).toUpperCase(Locale.ROOT);
        if (normalizedCode.startsWith("BR-FR-")) {
            return "France RFE rule";
        }
        if (!safe(artefact).isBlank()) {
            return artefact;
        }
        return "Official FNFE validation artefact";
    }

    private String franceCtcRuleContext() {
        String businessTerm = firstMatch("\\bBT-\\d+\\b", code, message);
        if (!businessTerm.isBlank()) {
            return "Business term " + businessTerm;
        }
        if (!safe(artefact).isBlank()) {
            return artefact;
        }
        return "France CTC rule";
    }

    private static String firstMatch(String regex, String... values) {
        Pattern pattern = Pattern.compile(regex, Pattern.CASE_INSENSITIVE);
        for (String value : values) {
            Matcher matcher = pattern.matcher(safe(value));
            if (matcher.find()) {
                return matcher.group();
            }
        }
        return "";
    }

    private static boolean isSourceDocumentLocation(String value) {
        String fileName = value.replace('\\', '/');
        int separator = fileName.lastIndexOf('/');
        if (separator >= 0) {
            fileName = fileName.substring(separator + 1);
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        return lower.endsWith(".pdf") || lower.endsWith(".xml");
    }

    private static String safe(String value) {
        return value == null ? "" : value;
    }
}
