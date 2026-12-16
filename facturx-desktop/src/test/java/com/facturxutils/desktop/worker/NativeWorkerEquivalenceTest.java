package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import com.facturxutils.core.ValidationProfile;

/**
 * Runs a native-image worker against the JVM worker on the same inputs. It is
 * skipped unless {@code -Dpeppolutils.worker.nativeExecutable=<path>} names a
 * built native worker (see build-native-worker.cmd / .sh). Optional switches:
 * {@code -Dpeppolutils.native.network=true} adds TEST-environment Peppol
 * lookups and {@code -Dpeppolutils.native.fixtures=<dir>} points at local,
 * uncommitted PDFs. Any difference between the two workers is a failure, except that the native
 * worker may register fewer rule-set versions: it packages only the versions the app keeps
 * (see {@link NativeWorkerScenarios#difference(String, String)}).
 */
class NativeWorkerEquivalenceTest {
    private static final String JOBS_PROPERTY = "peppolutils.worker.jobsDir";

    @TempDir
    Path temporaryDirectory;

    private Path nativeExecutable;
    private String previousJobs;

    @BeforeEach
    void requireNativeWorker() {
        String configured = System.getProperty(InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY, "").trim();
        Assumptions.assumeTrue(!configured.isEmpty(),
            "set -D" + InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY + " to run native worker tests");
        nativeExecutable = Path.of(configured).toAbsolutePath().normalize();
        assertTrue(Files.isRegularFile(nativeExecutable), "native worker is missing: " + nativeExecutable);
        previousJobs = System.getProperty(JOBS_PROPERTY);
        System.setProperty(JOBS_PROPERTY, temporaryDirectory.resolve("worker-jobs").toString());
    }

    @AfterEach
    void restoreJobs() {
        if (previousJobs == null) {
            System.clearProperty(JOBS_PROPERTY);
        } else {
            System.setProperty(JOBS_PROPERTY, previousJobs);
        }
    }

    @Test
    void nativeWorkerMatchesTheJvmWorkerOnEveryScenario() throws Exception {
        List<NativeWorkerScenarios.Scenario> scenarios = NativeWorkerScenarios.build(
            temporaryDirectory.resolve("inputs"),
            Boolean.getBoolean("peppolutils.native.network"),
            fixtureDirectory());
        assertTrue(scenarios.size() > 100, "scenario list is unexpectedly small: " + scenarios.size());

        Map<String, String> jvm;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3),
            new WorkerCommandStrategy(InvoiceWorkerClient.defaultCommandPrefix()))) {
            jvm = NativeWorkerScenarios.run(scenarios, client, ignored -> { });
        }
        Map<String, String> nativeResults;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3),
            new WorkerCommandStrategy(List.of(nativeExecutable.toString())))) {
            nativeResults = NativeWorkerScenarios.run(scenarios, client, ignored -> { });
        }

        List<String> mismatches = new ArrayList<>();
        for (var entry : jvm.entrySet()) {
            String other = nativeResults.get(entry.getKey());
            String difference = NativeWorkerScenarios.difference(entry.getValue(), other);
            if (difference != null) {
                mismatches.add(entry.getKey() + ": " + difference + "\n--- JVM ---\n" + abbreviate(entry.getValue())
                    + "\n--- native ---\n" + abbreviate(String.valueOf(other)));
            }
        }
        assertTrue(mismatches.isEmpty(), mismatches.size() + " of " + jvm.size()
            + " scenarios differ:\n" + String.join("\n=====\n", mismatches));
        // The scenarios must actually exercise validation, not only error paths.
        long successes = jvm.values().stream().filter(value -> value.startsWith("SUCCESS")).count();
        assertTrue(successes > scenarios.size() / 2, "too few successful scenarios: " + successes);
    }

    /** True for the one-exe native desktop, whose folder holds the JavaFX DLLs beside the executable. */
    private boolean isNativeDesktop() {
        return Files.isDirectory(nativeExecutable.resolveSibling("javafx"));
    }

    @Test
    void defaultClientUsesTheConfiguredNativeWorker() throws Exception {
        List<NativeWorkerScenarios.Scenario> scenarios = NativeWorkerScenarios.build(
            temporaryDirectory.resolve("inputs"), false, null).stream()
            .filter(scenario -> scenario.name().equals("validate-cii-default")
                || scenario.name().equals("convert-ubl-to-cii"))
            .toList();
        assertEquals(2, scenarios.size());
        Map<String, String> viaDefault;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3))) {
            viaDefault = NativeWorkerScenarios.run(scenarios, client, ignored -> { });
        }
        Map<String, String> viaStrategy;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3),
            new WorkerCommandStrategy(List.of(nativeExecutable.toString())))) {
            viaStrategy = NativeWorkerScenarios.run(scenarios, client, ignored -> { });
        }
        assertEquals(viaStrategy, viaDefault);
    }

    @Test
    void commandLineBoundaryStaysStrictWithoutJvmOptionParsing() throws Exception {
        Path missing = temporaryDirectory.resolve("no-such-job");
        List<List<String>> invalid = List.of(
            List.of(),
            List.of("--job"),
            List.of("--job", missing.toString()),
            List.of("--job", missing.toString(), "extra"),
            List.of("-Dfoo=bar", "--job", missing.toString()),
            List.of("-XX:MaxHeapSize=64m", "--job", missing.toString()),
            List.of("--help"));
        for (List<String> arguments : invalid) {
            // The native desktop (Fakt-utils.exe, recognised by the javafx folder beside it) is
            // also the window: a command line that does not start with --job opens the window by
            // design. Its worker role (--job first) must stay exactly as strict as the worker's.
            if (isNativeDesktop() && (arguments.isEmpty() || !"--job".equals(arguments.get(0)))) {
                continue;
            }
            List<String> command = new ArrayList<>();
            command.add(nativeExecutable.toString());
            command.addAll(arguments);
            Process process = new ProcessBuilder(command)
                .redirectErrorStream(true)
                .redirectOutput(ProcessBuilder.Redirect.DISCARD)
                .start();
            assertTrue(process.waitFor(30, TimeUnit.SECONDS), "worker hung for " + arguments);
            assertEquals(InvoiceWorkerMain.EXIT_USAGE_OR_REQUEST, process.exitValue(),
                "unexpected exit code for " + arguments);
        }
    }

    @Test
    void timeoutAndCancellationEndTheNativeProcessAndRemoveTheJob() throws Exception {
        List<NativeWorkerScenarios.Scenario> scenarios = NativeWorkerScenarios.build(
            temporaryDirectory.resolve("inputs"), false, null);
        NativeWorkerScenarios.Scenario heavy = scenarios.stream()
            .filter(scenario -> scenario.name().equals("validate-ubl-peppol-france_ctc"))
            .findFirst().orElseThrow();
        Path jobs = temporaryDirectory.resolve("worker-jobs");

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMillis(60),
            new WorkerCommandStrategy(List.of(nativeExecutable.toString())))) {
            WorkerResult result = client.execute(heavy.request());
            assertEquals(WorkerStatus.TIMEOUT, result.status());
        }
        assertNoWorkerProcessRemains();

        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(1),
            new WorkerCommandStrategy(List.of(nativeExecutable.toString())))) {
            var future = client.executeAsync(heavy.request());
            Thread.sleep(120);
            client.cancel();
            WorkerResult result = future.get(30, TimeUnit.SECONDS);
            assertTrue(result.status() == WorkerStatus.CANCELLED || result.status() == WorkerStatus.SUCCESS,
                "unexpected status " + result.status());
        }
        assertNoWorkerProcessRemains();
        if (Files.isDirectory(jobs)) {
            try (var entries = Files.list(jobs)) {
                assertEquals(List.of(), entries.toList(), "job directories were left behind");
            }
        }
    }

    @Test
    void aVeryLargeInvoiceEndsInAnOrderlyResultInBothWorkers() throws Exception {
        byte[] large = largeInvoice(9_500_000);
        assertTrue(large.length < WorkerProtocol.MAX_XML_BYTES);
        WorkerRequest request = new WorkerRequest(WorkerOperation.VALIDATE_XML, large, null,
            "large.xml", "large.xml", ValidationProfile.DEFAULT);
        WorkerResult jvm;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3),
            new WorkerCommandStrategy(InvoiceWorkerClient.defaultCommandPrefix()))) {
            jvm = client.execute(request);
        }
        WorkerResult nativeResult;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofMinutes(3),
            new WorkerCommandStrategy(List.of(nativeExecutable.toString())))) {
            nativeResult = client.execute(request);
        }
        // Both end with a protocol answer (success or a clean failure), never a crash.
        assertFalse(nativeResult.errorCode().equals("CORRUPT_RESPONSE"), nativeResult.message());
        String jvmFingerprint = NativeWorkerScenarios.fingerprint(jvm);
        String nativeFingerprint = NativeWorkerScenarios.fingerprint(nativeResult);
        String difference = NativeWorkerScenarios.difference(jvmFingerprint, nativeFingerprint);
        assertNull(difference, () -> difference + "\n--- JVM ---\n" + abbreviate(jvmFingerprint)
            + "\n--- native ---\n" + abbreviate(nativeFingerprint));
    }

    private void assertNoWorkerProcessRemains() throws InterruptedException {
        String executable = nativeExecutable.toString();
        for (int attempt = 0; attempt < 40; attempt++) {
            boolean running = ProcessHandle.allProcesses().anyMatch(handle ->
                handle.info().command().filter(executable::equalsIgnoreCase).isPresent());
            if (!running) {
                return;
            }
            Thread.sleep(50);
        }
        throw new AssertionError("a native worker process is still running");
    }

    private static Path fixtureDirectory() {
        String configured = System.getProperty("peppolutils.native.fixtures", "");
        Path directory = configured.isBlank()
            ? Path.of("..", "facturx-core", "local-test-fixtures")
            : Path.of(configured);
        return Files.isDirectory(directory) ? directory.toAbsolutePath().normalize() : null;
    }

    private static byte[] largeInvoice(int approximateBytes) throws IOException {
        StringBuilder xml = new StringBuilder(approximateBytes + 4096);
        xml.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
            .append("<Invoice xmlns=\"urn:oasis:names:specification:ubl:schema:xsd:Invoice-2\" ")
            .append("xmlns:cac=\"urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2\" ")
            .append("xmlns:cbc=\"urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2\">")
            .append("<cbc:CustomizationID>urn:cen.eu:en16931:2017</cbc:CustomizationID>")
            .append("<cbc:ID>LARGE</cbc:ID>");
        int index = 1;
        while (xml.length() < approximateBytes) {
            xml.append("<cac:InvoiceLine><cbc:ID>").append(index++).append("</cbc:ID>")
                .append("<cbc:Note>synthetic line for memory testing</cbc:Note>")
                .append("<cbc:InvoicedQuantity unitCode=\"C62\">1</cbc:InvoicedQuantity></cac:InvoiceLine>");
        }
        xml.append("</Invoice>");
        return xml.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String abbreviate(String text) {
        return text.length() > 6000 ? text.substring(0, 6000) + "\n... (" + text.length() + " chars)" : text;
    }
}
