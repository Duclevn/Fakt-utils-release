package com.facturxutils.core;

import java.nio.file.Path;

public record SaveResult(
    Path outputPath,
    ValidationReport validationReport
) {
}
