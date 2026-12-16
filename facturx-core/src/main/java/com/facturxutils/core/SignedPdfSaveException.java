package com.facturxutils.core;

import java.nio.file.Path;
import java.util.Objects;

/**
 * Indicates that an otherwise staged Factur-X PDF failed validation because a
 * source PDF signature could not survive the re-embedding operation.
 *
 * <p>The exception is deliberately distinct from a generic save failure. A
 * desktop client may offer an explicit unsigned test-copy flow only for this
 * case; it must not infer that option from localized validator text.</p>
 */
public final class SignedPdfSaveException extends FacturxException {
    private final Path sourcePdf;
    private final ValidationReport validationReport;

    public SignedPdfSaveException(Path sourcePdf, ValidationReport validationReport, String message) {
        super(message);
        this.sourcePdf = Objects.requireNonNull(sourcePdf, "sourcePdf").toAbsolutePath().normalize();
        this.validationReport = Objects.requireNonNull(validationReport, "validationReport");
    }

    public SignedPdfSaveException(
        Path sourcePdf,
        ValidationReport validationReport,
        String message,
        Throwable cause) {
        super(message, cause);
        this.sourcePdf = Objects.requireNonNull(sourcePdf, "sourcePdf").toAbsolutePath().normalize();
        this.validationReport = Objects.requireNonNull(validationReport, "validationReport");
    }

    public Path sourcePdf() {
        return sourcePdf;
    }

    public ValidationReport validationReport() {
        return validationReport;
    }
}
