package com.facturxutils.desktop.worker;

import com.facturxutils.core.ValidationReport;

import java.util.Objects;

/** Generated output returned by the parent after metadata and digest checks. */
public record WorkerOutput(
    String name,
    String kind,
    byte[] bytes,
    ValidationReport validationReport
) {
    public WorkerOutput {
        name = Objects.requireNonNullElse(name, "output.bin");
        kind = Objects.requireNonNullElse(kind, "binary");
        bytes = bytes == null ? new byte[0] : bytes.clone();
        validationReport = validationReport == null ? new ValidationReport() : validationReport;
    }

    @Override
    public byte[] bytes() {
        return bytes.clone();
    }
}
