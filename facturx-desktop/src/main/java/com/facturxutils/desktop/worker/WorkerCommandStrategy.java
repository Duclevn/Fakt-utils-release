package com.facturxutils.desktop.worker;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * Explicit command-prefix seam for packaged launchers. The prefix contains
 * the executable and all arguments through the worker entry point; the client
 * appends the owner-private {@code --job <directory>} pair.
 */
public record WorkerCommandStrategy(List<String> prefix) {
    public WorkerCommandStrategy {
        if (prefix == null || prefix.isEmpty()
            || prefix.stream().anyMatch(value -> value == null || value.isBlank())) {
            throw new IllegalArgumentException("Worker command prefix must not be empty.");
        }
        prefix = List.copyOf(prefix);
    }

    public List<String> command(Path jobDirectory) {
        if (jobDirectory == null) {
            throw new IllegalArgumentException("Worker job directory must not be null.");
        }
        List<String> command = new ArrayList<>(prefix);
        command.add("--job");
        command.add(jobDirectory.toAbsolutePath().normalize().toString());
        return List.copyOf(command);
    }
}
