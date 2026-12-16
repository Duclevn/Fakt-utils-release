package com.facturxutils.desktop.worker;

import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Test-only process that records its working directory in the file named by
 * its first argument and writes a file relative to it, as FOP does with its
 * font cache.
 */
public final class WorkerWorkingDirectoryMain {
    private WorkerWorkingDirectoryMain() {
    }

    public static void main(String[] args) throws Exception {
        Files.writeString(Path.of(args[0]), Path.of("").toAbsolutePath().toString());
        Files.writeString(Path.of(".fop"), "cache");
    }
}
