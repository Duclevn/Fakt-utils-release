package com.facturxutils.desktop;

import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.WorkerDirectorySearches;
import com.facturxutils.desktop.worker.WorkerDirectorySearchesAccess;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerOutput;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResult;
import com.facturxutils.desktop.worker.WorkerStatus;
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

class PeppolDirectoryRunnerTest {
    private static final String JOBS_PROPERTY = "peppolutils.worker.jobsDir";
    private static final PeppolDirectoryQuery QUERY = new PeppolDirectoryQuery("acme");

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

    private static List<WorkerDirectorySearches.Search> searches() {
        return List.of(new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.PRODUCTION),
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.TEST));
    }

    @Test
    void everyPageFailsTogetherWhenTheWorkerDoesNotAnswer() {
        assertFailures(PeppolDirectoryRunner.results(searches(), new WorkerResult("id", WorkerStatus.TIMEOUT,
            null, null, "TIMEOUT", "")), Messages.text("peppol.directory.search.timed.out.after.format", 70));
        assertFailures(PeppolDirectoryRunner.results(searches(), new WorkerResult("id", WorkerStatus.CANCELLED,
            null, null, "CANCELLED", "")), Messages.text("peppol.directory.search.was.cancelled"));
        assertFailures(PeppolDirectoryRunner.results(searches(),
            WorkerResult.failed("id", "WORKER_START_FAILED", "no runtime")),
            Messages.text("directory.failure", "no runtime"));
        assertFailures(PeppolDirectoryRunner.results(searches(), new WorkerResult("id", WorkerStatus.SUCCESS,
            null, List.of(new WorkerOutput("x.pdf", "pdf", new byte[] {1}, new ValidationReport())), "", "")),
            Messages.text("peppol.directory.search.failed.the.worker.returned"));
        List<PeppolDirectorySearchResult> corrupt = PeppolDirectoryRunner.results(searches(), new WorkerResult("id",
            WorkerStatus.SUCCESS, null, List.of(new WorkerOutput("peppol-directory-results.bin",
                "peppol-directory-results", "garbage".getBytes(StandardCharsets.UTF_8), new ValidationReport())),
            "", ""));
        assertEquals(PeppolDirectoryStatus.FAILED, corrupt.getFirst().status());
    }

    @Test
    void resultsForTheWrongEnvironmentsAreRefused() throws Exception {
        byte[] swapped = WorkerDirectorySearchesAccess.encode(List.of(
            WorkerDirectorySearches.failed(PeppolEnvironment.TEST, "a"),
            WorkerDirectorySearches.failed(PeppolEnvironment.PRODUCTION, "b")));
        List<PeppolDirectorySearchResult> results = PeppolDirectoryRunner.results(searches(), new WorkerResult("id",
            WorkerStatus.SUCCESS, null, List.of(new WorkerOutput("peppol-directory-results.bin",
                "peppol-directory-results", swapped, new ValidationReport())), "", ""));
        assertEquals(PeppolEnvironment.PRODUCTION, results.getFirst().environment());
        assertTrue(results.getFirst().message().contains(Messages.text("peppol.directory.results.do.not.match.the")), results.getFirst().message());
    }

    @Test
    void aWorkerThatRejectsTheRequestReportsFailuresWithoutTouchingTheNetwork() {
        WorkerResult rejected;
        try (InvoiceWorkerClient client = new InvoiceWorkerClient(Duration.ofSeconds(30))) {
            rejected = client.execute(new WorkerRequest(WorkerOperation.PEPPOL_DIRECTORY_SEARCH,
                "<Invoice/>".getBytes(StandardCharsets.UTF_8), null, "peppol-directory-search.bin",
                "peppol-directory-search.bin", null));
        }

        assertEquals(WorkerStatus.FAILED, rejected.status());
        List<PeppolDirectorySearchResult> results = PeppolDirectoryRunner.results(searches(), rejected);
        assertEquals(PeppolDirectoryStatus.FAILED, results.getFirst().status());
        assertTrue(results.getFirst().message().startsWith(Messages.text("directory.failure", "")),
            results.getFirst().message());
    }

    @Test
    void aClosedRunnerCancelsWithoutStartingAWorker() {
        PeppolDirectoryRunner runner = new PeppolDirectoryRunner(Executors.newVirtualThreadPerTaskExecutor(), () -> {
            throw new AssertionError("no worker may start");
        });
        runner.close();
        assertFailures(runner.run(searches()), Messages.text("peppol.directory.search.was.cancelled"));
    }

    private static void assertFailures(List<PeppolDirectorySearchResult> results, String message) {
        assertEquals(2, results.size());
        assertEquals(PeppolEnvironment.PRODUCTION, results.getFirst().environment());
        assertEquals(PeppolEnvironment.TEST, results.get(1).environment());
        for (PeppolDirectorySearchResult result : results) {
            assertEquals(PeppolDirectoryStatus.FAILED, result.status());
            assertEquals(message, result.message());
        }
    }
}
