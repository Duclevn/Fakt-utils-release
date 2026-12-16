package com.facturxutils.desktop.worker;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class NativeWorkerSelectionTest {
    @TempDir
    Path temporaryDirectory;

    @Test
    void aNativeDesktopIsItsOwnWorkerAndNeverFallsBackToAJvm() {
        Path self = temporaryDirectory.resolve("Fakt-utils.exe").toAbsolutePath().normalize();

        InvoiceWorkerClient.NativeWorker worker =
            InvoiceWorkerClient.selectNativeWorker("", true, self);

        assertEquals(new InvoiceWorkerClient.NativeWorker(self, true), worker);
    }

    @Test
    void anExplicitNativeExecutableWinsOverTheDesktopItself() {
        Path self = temporaryDirectory.resolve("Fakt-utils.exe");
        Path other = temporaryDirectory.resolve("other-worker.exe");

        InvoiceWorkerClient.NativeWorker worker =
            InvoiceWorkerClient.selectNativeWorker("  " + other + "  ", true, self);

        assertEquals(new InvoiceWorkerClient.NativeWorker(
            other.toAbsolutePath().normalize(), false), worker);
    }

    @Test
    void aJvmRunKeepsTheJvmWorker() {
        // java -jar and every test run: no native image and no explicit executable.
        assertNull(InvoiceWorkerClient.selectNativeWorker("", false,
            InvoiceWorkerClient.javaExecutable()));
        assertNull(InvoiceWorkerClient.selectNativeWorker(null, false, null));
        // A native image that cannot learn its own path has nothing to start.
        assertNull(InvoiceWorkerClient.selectNativeWorker("", true, null));
    }

    @Test
    void aNativeDesktopThatCannotStartItsWorkerShowsAnActionableErrorWithoutAJvmRetry() {
        Path missing = temporaryDirectory.resolve("Fakt-utils.exe").toAbsolutePath().normalize();
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(20), null,
                () -> new InvoiceWorkerClient.NativeWorker(missing, true))) {
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML,
                "<a/>".getBytes(StandardCharsets.UTF_8), null, "invoice.xml", "invoice.xml",
                null));

            assertEquals(WorkerStatus.FAILED, result.status());
            assertEquals("WORKER_START_FAILED", result.errorCode());
            assertTrue(result.message().startsWith("The native component of Fakt-utils could not start"),
                result.message());
            assertTrue(result.message().contains("universal JAR"), result.message());
            assertTrue(result.message().contains("Java 25"), result.message());
        }
    }

    @Test
    void aNativeDesktopWorkerThatExitsWithoutAResultPointsToTheSameRemedy() throws Exception {
        // The JVM rejects the unknown --job option and ends at once without writing a response.
        Path shell = InvoiceWorkerClient.javaExecutable();
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(20), null,
                () -> new InvoiceWorkerClient.NativeWorker(shell, true))) {
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML,
                "<a/>".getBytes(StandardCharsets.UTF_8), null, "invoice.xml", "invoice.xml",
                null));

            assertEquals(WorkerStatus.FAILED, result.status());
            assertEquals("WORKER_EXITED", result.errorCode());
            assertTrue(result.message().contains("If this keeps happening, reinstall Fakt-utils"),
                result.message());
        }
    }

    @Test
    void anExplicitWorkerThatCannotStartKeepsItsPlainMessage() {
        Path missing = temporaryDirectory.resolve("missing-worker").toAbsolutePath().normalize();
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(20), null,
                () -> new InvoiceWorkerClient.NativeWorker(missing, false))) {
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML,
                "<a/>".getBytes(StandardCharsets.UTF_8), null, "invoice.xml", "invoice.xml",
                null));

            assertEquals("WORKER_START_FAILED", result.errorCode());
            assertFalse(result.message().contains("native component"), result.message());
        }
    }

    @Test
    void configuresHeadlessAndTheBundledTrustStoreForANativeWorker() throws Exception {
        Path executable = temporaryDirectory.resolve("peppol-utils-worker.exe");
        Path store = Files.write(temporaryDirectory.resolve("cacerts"),
            "store".getBytes(StandardCharsets.UTF_8));

        Properties properties = new Properties();
        NativeWorkerRuntime.configure(properties, executable);

        assertEquals("true", properties.getProperty("java.awt.headless"));
        assertEquals(store.toAbsolutePath().normalize().toString(),
            properties.getProperty("javax.net.ssl.trustStore"));
    }

    @Test
    void keepsAnExplicitTrustStoreAndSkipsAMissingBundledOne() throws Exception {
        Path executable = temporaryDirectory.resolve("peppol-utils-worker.exe");

        Properties withoutStore = new Properties();
        NativeWorkerRuntime.configure(withoutStore, executable);
        assertFalse(withoutStore.containsKey("javax.net.ssl.trustStore"));

        Files.write(temporaryDirectory.resolve("cacerts"), new byte[] {1});
        Properties explicit = new Properties();
        explicit.setProperty("javax.net.ssl.trustStore", "custom-store");
        NativeWorkerRuntime.configure(explicit, executable);
        assertEquals("custom-store", explicit.getProperty("javax.net.ssl.trustStore"));
    }

    @Test
    void keepsTheUnixDomainSocketFilesInTheJobsDirectoryOutsideAppData() throws Exception {
        Path jobs = Files.createDirectory(temporaryDirectory.resolve("jobs"));

        Properties properties = new Properties();
        NativeWorkerRuntime.configureUnixDomainDirectory(properties, jobs);
        assertEquals(jobs.toAbsolutePath().normalize().toString(),
            properties.getProperty(NativeWorkerRuntime.UNIX_DOMAIN_TMPDIR_PROPERTY));

        Properties missing = new Properties();
        NativeWorkerRuntime.configureUnixDomainDirectory(missing, temporaryDirectory.resolve("absent"));
        NativeWorkerRuntime.configureUnixDomainDirectory(missing, null);
        assertFalse(missing.containsKey(NativeWorkerRuntime.UNIX_DOMAIN_TMPDIR_PROPERTY));

        Properties explicit = new Properties();
        explicit.setProperty(NativeWorkerRuntime.UNIX_DOMAIN_TMPDIR_PROPERTY, "custom");
        NativeWorkerRuntime.configureUnixDomainDirectory(explicit, jobs);
        assertEquals("custom", explicit.getProperty(NativeWorkerRuntime.UNIX_DOMAIN_TMPDIR_PROPERTY));
    }

    @Test
    void jvmWorkerStartupLeavesSystemPropertiesAlone() {
        assertFalse(NativeWorkerRuntime.isNativeImage());
        String headless = System.getProperty("java.awt.headless");
        String trustStore = System.getProperty("javax.net.ssl.trustStore");

        NativeWorkerRuntime.prepare();

        assertEquals(headless, System.getProperty("java.awt.headless"));
        assertEquals(trustStore, System.getProperty("javax.net.ssl.trustStore"));
        assertNull(System.getProperty(NativeWorkerRuntime.UNIX_DOMAIN_TMPDIR_PROPERTY));
    }

    @Test
    void anExplicitlyConfiguredMissingNativeWorkerFailsInsteadOfFallingBack() {
        String previous = System.getProperty(InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY);
        System.setProperty(InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY,
            temporaryDirectory.resolve("missing-worker").toString());
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(20))) {
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.VALIDATE_XML,
                "<a/>".getBytes(StandardCharsets.UTF_8), null, "invoice.xml", "invoice.xml",
                null));
            assertEquals(WorkerStatus.FAILED, result.status());
            assertEquals("WORKER_START_FAILED", result.errorCode());
            assertTrue(result.message().contains("missing"), result.message());
        } finally {
            if (previous == null) {
                System.clearProperty(InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY);
            } else {
                System.setProperty(InvoiceWorkerClient.NATIVE_EXECUTABLE_PROPERTY, previous);
            }
        }
    }
}
