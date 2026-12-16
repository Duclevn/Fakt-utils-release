package com.facturxutils.desktop.worker;

/** Test-only process that ignores the job protocol until the parent kills it. */
public final class WorkerSleepMain {
    private WorkerSleepMain() {
    }

    public static void main(String[] args) throws Exception {
        Thread.sleep(30_000);
    }
}
