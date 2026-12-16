package com.facturxutils.desktop.worker;

import java.io.IOException;

/** Stable protocol failure that is safe to expose to the parent process. */
final class WorkerProtocolException extends IOException {
    private final String requestId;
    private final String errorCode;

    WorkerProtocolException(String errorCode, String message) {
        this(errorCode, message, "", null);
    }

    WorkerProtocolException(String errorCode, String message, String requestId) {
        this(errorCode, message, requestId, null);
    }

    WorkerProtocolException(String errorCode, String message, String requestId, Throwable cause) {
        super(message, cause);
        this.errorCode = errorCode == null || errorCode.isBlank() ? "PROTOCOL_ERROR" : errorCode;
        this.requestId = requestId == null ? "" : requestId;
    }

    String requestId() {
        return requestId;
    }

    String errorCode() {
        return errorCode;
    }
}
