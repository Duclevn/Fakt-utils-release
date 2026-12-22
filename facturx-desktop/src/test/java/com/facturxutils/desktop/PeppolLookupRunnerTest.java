package com.facturxutils.desktop;

import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolStatus;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerOutput;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResult;
import com.facturxutils.desktop.worker.WorkerStatus;
import com.facturxutils.core.ValidationReport;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.Executors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

class PeppolLookupRunnerTest {
    private static final String JOBS_PROPERTY = "peppolutils.worker.jobsDir";
    private static final PeppolParticipantId PARTICIPANT = new PeppolParticipantId("0208", "0105477107");

    @TempDir
    Path temporaryDirectory;

    private String previousJobsDirectory;

    @BeforeEach
    void isolateJobs() {
        previousJobsDirectory = System.getProperty(JOBS_PROPERTY);
        System.setProperty(JOBS_PROPERTY, temporaryDirectory.resolve("worker-jobs").toString());
    }

    @AfterEach
    void restoreJobs() {
        if (previousJobsDirectory == null) {
            System.clearProperty(JOBS_PROPERTY);
        } else {
            System.setProperty(JOBS_PROPERTY, previousJobsDirectory);
        }
    }

    @Test
    void everyLookupFailsTogetherWhenTheWorkerDoesNotAnswer() {
        List<PeppolLookupRunner.Lookup> lookups = lookups();

        assertFailures(PeppolLookupRunner.results(lookups, new WorkerResult("id", WorkerStatus.TIMEOUT,
            null, null, "TIMEOUT", "")), Messages.text("lookup.timed.out.after.format", 90));
        assertFailures(PeppolLookupRunner.results(lookups, new WorkerResult("id", WorkerStatus.CANCELLED,
            null, null, "CANCELLED", "")), Messages.text("peppol.lookup.was.cancelled"));
        assertFailures(PeppolLookupRunner.results(lookups,
            WorkerResult.failed("id", "WORKER_START_FAILED", "no runtime")),
            Messages.text("lookup.failure", "no runtime"));
        assertFailures(PeppolLookupRunner.results(lookups, new WorkerResult("id", WorkerStatus.SUCCESS,
            null, List.of(new WorkerOutput("x.pdf", "pdf", new byte[] {1}, new ValidationReport())), "", "")),
            Messages.text("peppol.lookup.failed.the.worker.returned.no"));
        List<PeppolLookupResult> corrupt = PeppolLookupRunner.results(lookups, new WorkerResult("id",
            WorkerStatus.SUCCESS, null, List.of(new WorkerOutput("peppol-results.bin", "peppol-results",
                "garbage".getBytes(StandardCharsets.UTF_8), new ValidationReport())), "", ""));
        assertEquals(PeppolStatus.LOOKUP_FAILED, corrupt.getFirst().status());
    }

    @Test
    void aWorkerThatRejectsTheRequestReportsLookupFailuresWithoutTouchingTheNetwork() {
        WorkerResult rejected;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            rejected = client.execute(new WorkerRequest(WorkerOperation.PEPPOL_LOOKUP,
                "<Invoice/>".getBytes(StandardCharsets.UTF_8), null, "peppol-lookup.bin",
                "peppol-lookup.bin", null));
        }

        assertEquals(WorkerStatus.FAILED, rejected.status());
        List<PeppolLookupResult> results = PeppolLookupRunner.results(lookups(), rejected);
        assertEquals(PeppolStatus.LOOKUP_FAILED, results.getFirst().status());
        assertTrue(results.getFirst().message().startsWith(Messages.text("lookup.failure", "")),
            results.getFirst().message());
    }

    @Test
    void aClosedRunnerStartsNoWorker() {
        try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
            PeppolLookupRunner runner = new PeppolLookupRunner(executor, () -> {
                throw new AssertionError("a closed runner must not start a worker");
            });
            runner.close();

            assertFailures(runner.run(lookups()), Messages.text("peppol.lookup.was.cancelled"));
        }
    }

    private static List<PeppolLookupRunner.Lookup> lookups() {
        return List.of(
            new PeppolLookupRunner.Lookup(PARTICIPANT, PeppolEnvironment.PRODUCTION, result -> { }),
            new PeppolLookupRunner.Lookup(PARTICIPANT, PeppolEnvironment.TEST, result -> { }));
    }

    private static void assertFailures(List<PeppolLookupResult> results, String message) {
        assertEquals(2, results.size());
        assertEquals(PeppolEnvironment.PRODUCTION, results.get(0).environment());
        assertEquals(PeppolEnvironment.TEST, results.get(1).environment());
        for (PeppolLookupResult result : results) {
            assertEquals(PeppolStatus.LOOKUP_FAILED, result.status());
            assertEquals(message, result.message());
        }
    }
}
