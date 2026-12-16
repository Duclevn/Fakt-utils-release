package com.facturxutils.desktop.worker;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

/**
 * Drives the GraalVM tracing agent over the native-worker scenario list. Each
 * scenario starts a worker JVM with the agent attached; the agent merges what
 * every run touched into one configuration directory.
 *
 * <p>Usage (GraalVM {@code java}):
 * {@code NativeWorkerTrace <worker-classpath> <agent-output-dir> <work-dir> [network] [fixtures-dir]}.
 * The worker classpath must be a JAR whose Rhino bytecode compiler was removed
 * (see tools/NativeMetadataTool.java) so the agent records Rhino's interpreter
 * paths, which are the only ones a native image can run. The command is
 * run by tools/native-worker/regenerate-metadata.cmd / .sh.
 */
public final class NativeWorkerTrace {
    private NativeWorkerTrace() {
    }

    public static void main(String[] args) throws Exception {
        if (args.length < 3) {
            System.err.println("usage: NativeWorkerTrace <worker-classpath> <agent-output-dir> <work-dir>"
                + " [network|offline] [fixtures-dir]");
            System.exit(2);
        }
        String workerClasspath = args[0];
        Path agentOutput = Path.of(args[1]).toAbsolutePath().normalize();
        Path work = Path.of(args[2]).toAbsolutePath().normalize();
        boolean network = args.length > 3 && args[3].equals("network");
        Path fixtures = args.length > 4 && !args[4].isBlank()
            ? Path.of(args[4]).toAbsolutePath().normalize() : null;

        Files.createDirectories(agentOutput);
        System.setProperty("peppolutils.worker.jobsDir", work.resolve("jobs").toString());
        List<NativeWorkerScenarios.Scenario> scenarios = NativeWorkerScenarios.build(
            work.resolve("inputs"), network, fixtures);

        Path java = Path.of(System.getProperty("java.home"), "bin",
            NativeWorkerRuntime.isWindows() ? "java.exe" : "java");
        List<String> prefix = new ArrayList<>(List.of(
            java.toString(),
            "-agentlib:native-image-agent=config-merge-dir=" + agentOutput,
            "-Xmx512m",
            "-Djava.awt.headless=true",
            "-cp", workerClasspath,
            InvoiceWorkerMain.class.getName()));
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(5),
            new WorkerCommandStrategy(prefix))) {
            NativeWorkerScenarios.run(scenarios, client, line -> System.out.println("traced " + line));
        }
        System.out.println("Traced " + scenarios.size() + " scenarios into " + agentOutput);
    }
}
