package com.facturxutils.desktop.worker;

import com.facturxutils.core.ValidationReport;

import java.util.List;
import java.util.Objects;

/** Parent-side result with no references into the temporary job directory. */
public record WorkerResult(
    String requestId,
    WorkerStatus status,
    ValidationReport validationReport,
    List<WorkerOutput> outputs,
    String errorCode,
    String message
) {
    public WorkerResult {
        requestId = Objects.requireNonNullElse(requestId, "");
        status = status == null ? WorkerStatus.FAILED : status;
        validationReport = validationReport == null ? new ValidationReport() : validationReport;
        outputs = outputs == null ? List.of() : List.copyOf(outputs);
        errorCode = Objects.requireNonNullElse(errorCode, "");
        message = Objects.requireNonNullElse(message, "");
    }

    public static WorkerResult failed(String requestId, String code, String message) {
        return new WorkerResult(requestId, WorkerStatus.FAILED,
            new ValidationReport(), List.of(), code, message);
    }
}
