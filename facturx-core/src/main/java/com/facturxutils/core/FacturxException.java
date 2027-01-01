package com.facturxutils.core;

public class FacturxException extends RuntimeException {
    /** Stable identifiers for clients that provide their own localized presentation. */
    public enum Code {
        UNSPECIFIED,
        PDF_LIMIT,
        SAVE_CII,
        NOT_UBL,
        PINT_TO_CII,
        UBL_REJECTED,
        CII_MISSING,
        TO_CII,
        FACTURX_PROFILE,
        CONVERSION_LOSS,
        LINE_REFERENCE,
        MULTIPLE_REFERENCES,
        XRECHNUNG_PROFILE,
        NOT_INVOICE,
        SAVE_UBL,
        NOT_CII,
        UBL_MISSING,
        XML_LIMIT,
        TO_UBL,
        UBL_ERRORS,
        UNSUPPORTED_UBL,
        NO_LINES,
        UBL_SCHEMA,
        CTC_CLEANUP,
        OUTPUT_NAME,
        XML_VALIDATION,
        EMBEDDED_MISSING,
        PDF_VALIDATION,
        OVERWRITE_PDF,
        RECOVERY_SOURCE,
        READ_SIGNED,
        RECOVERY_FORMAT,
        RECOVERY_TARGET,
        RECOVERY_UNSIGNED,
        NO_PARENT,
        SAVE_UNSIGNED,
        INSPECT_SIGNATURES,
        BUILD_PDF,
        REMOVE_SIGNATURES,
        NO_ATTACHMENT,
        REEXPORT,
        EXTRACT_XML,
        READ_ATTACHMENTS,
        NORMALIZE_ATTACHMENTS,
        REPLACE_PDF,
        READ_PDF,
        PAGE_LIMIT,
        PAGE_COUNT,
        NO_INVOICE,
        FILE_MISSING,
        SOURCE_LIMIT,
        XML_REQUIRED,
        NO_VISUALIZATION,
        VISUALIZATION,
        ANONYMIZE_UBL,
        XRECHNUNG_VALIDATION,
        SAVE_TARGET,
        REPLACE_FILE,
        INPUT_FORMAT,
        OPEN_INVOICE,
        VALIDATOR_REQUIRED,
        NO_REPORT,
        OVERWRITE_XML,
        SAVE_XML,
        READ_XML,
        PARTICIPANT_ID,
        PARTICIPANT_SCHEME,
        INACTIVE_SCHEME,
        INVALID_SCHEME,
        PARTICIPANT_FORMAT,
        TEST_FORMAT,
        TEST_PROCESS,
        TEST_LINES,
        TEST_ADJUSTMENT,
        TEST_DISCOUNT,
        TEST_NUMBER,
        TEST_DATE,
        TEST_RATE,
        TEST_AMOUNT,
        TEST_DESCRIPTION,
        TEST_LATIN_DESCRIPTION,
        ANONYMIZE_FORMAT,
        ANONYMIZE,
        ANONYMIZE_RESULT,
        IDENTITY_RETAINED,
        RULES_MISSING,
        RULES_LOAD,
        ANONYMIZE_READ,
        MALFORMED_XML,
        FORMAT_XML,
        CREATE_XML,
        NORMALIZE_XML,
        THEME_MISSING,
        THEME_READ
    }

    private final Code code;

    public Code getCode() {
        return code;
    }

    public FacturxException(Code code, String message) {
        super(message);
        this.code = java.util.Objects.requireNonNull(code);
    }

    public FacturxException(Code code, String message, Throwable cause) {
        super(message, cause);
        this.code = java.util.Objects.requireNonNull(code);
    }

    public FacturxException(String message) {
        this(Code.UNSPECIFIED, message);
    }

    public FacturxException(String message, Throwable cause) {
        this(Code.UNSPECIFIED, message, cause);
    }
}

