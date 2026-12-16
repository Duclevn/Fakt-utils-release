package com.facturxutils.desktop.worker;

/** Terminal state returned by an isolated worker invocation. */
public enum WorkerStatus {
    SUCCESS,
    FAILED,
    CANCELLED,
    TIMEOUT
}
