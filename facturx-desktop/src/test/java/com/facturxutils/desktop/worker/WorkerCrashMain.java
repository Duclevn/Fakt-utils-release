package com.facturxutils.desktop.worker;

/**
 * Test-only process that dies on an uncaught error before writing any
 * response, as a native worker does on a missing registration. The message
 * stands for invoice text that must not reach the desktop.
 */
public final class WorkerCrashMain {
    static final String SECRET = "INVOICE-TEXT-7f3a";

    private WorkerCrashMain() {
    }

    public static void main(String[] args) {
        throw new NoClassDefFoundError(SECRET);
    }
}
