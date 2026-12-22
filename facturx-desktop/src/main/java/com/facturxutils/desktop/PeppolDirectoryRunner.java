package com.facturxutils.desktop;

import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.WorkerDirectorySearches;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerOutput;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResult;
import com.facturxutils.desktop.worker.WorkerStatus;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;

/**
 * Runs the Peppol Directory pages of one explicit search in one short-lived
 * worker, like {@link PeppolLookupRunner} does for lookups: the window never
 * loads the HTTP and XML stacks, and the worker receives only the typed text, its
 * filters, the page and the environments. Every search reports exactly one list
 * of results, in request order, on the JavaFX application thread; a timeout,
 * crash or cancellation becomes {@link com.facturxutils.core.PeppolDirectoryStatus#FAILED}
 * results.
 */
final class PeppolDirectoryRunner implements AutoCloseable {
    static final Duration WORKER_TIMEOUT = WorkerDirectorySearches.SEARCH_TIMEOUT.plusSeconds(30);
    private static final String REQUEST_NAME = "peppol-directory-search.bin";
    private static final String RESULTS_KIND = "peppol-directory-results";

    private final ExecutorService executor;
    private final Supplier<InvoiceWorkerClient> clientFactory;
    private final Set<InvoiceWorkerClient> activeClients = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    PeppolDirectoryRunner(ExecutorService executor) {
        this(executor, () -> new InvoiceWorkerClient(WORKER_TIMEOUT));
    }

    PeppolDirectoryRunner(ExecutorService executor, Supplier<InvoiceWorkerClient> clientFactory) {
        this.executor = executor;
        this.clientFactory = clientFactory;
    }

    /** Start the pages of one explicit search in a single worker. */
    void search(List<WorkerDirectorySearches.Search> searches, Consumer<List<PeppolDirectorySearchResult>> onResults) {
        if (searches.isEmpty()) {
            return;
        }
        List<WorkerDirectorySearches.Search> batch = List.copyOf(searches);
        try {
            executor.submit(() -> {
                List<PeppolDirectorySearchResult> results = run(batch);
                Platform.runLater(() -> onResults.accept(results));
            });
        } catch (RejectedExecutionException exception) {
            // The application is stopping; nobody is left to show results.
        }
    }

    /** Run a batch on the calling thread; results follow the request order. */
    List<PeppolDirectorySearchResult> run(List<WorkerDirectorySearches.Search> searches) {
        if (closed.get()) {
            return failedAll(searches, Messages.text("peppol.directory.search.was.cancelled"));
        }
        byte[] request;
        try {
            request = WorkerDirectorySearches.encodeRequest(searches);
        } catch (IOException exception) {
            return failedAll(searches, Messages.text("peppol.directory.search.could.not.start.format", Messages.detailedError(exception)));
        }
        InvoiceWorkerClient client = clientFactory.get();
        activeClients.add(client);
        try {
            if (closed.get()) {
                return failedAll(searches, Messages.text("peppol.directory.search.was.cancelled"));
            }
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.PEPPOL_DIRECTORY_SEARCH,
                request, null, REQUEST_NAME, REQUEST_NAME, null));
            return results(searches, result);
        } finally {
            activeClients.remove(client);
            client.close();
        }
    }

    static List<PeppolDirectorySearchResult> results(List<WorkerDirectorySearches.Search> searches,
        WorkerResult result) {
        if (result.status() == WorkerStatus.SUCCESS) {
            List<WorkerOutput> outputs = result.outputs();
            if (outputs.size() == 1 && RESULTS_KIND.equals(outputs.getFirst().kind())) {
                try {
                    List<PeppolDirectorySearchResult> decoded = WorkerDirectorySearches.decodeResults(
                        outputs.getFirst().bytes(), searches.size());
                    for (int index = 0; index < searches.size(); index++) {
                        if (decoded.get(index).environment() != searches.get(index).environment()) {
                            throw new IOException(Messages.text("peppol.directory.results.do.not.match.the"));
                        }
                    }
                    return decoded;
                } catch (IOException exception) {
                    return failedAll(searches, Messages.text("peppol.directory.search.failed.format", Messages.detailedError(exception)));
                }
            }
            return failedAll(searches, Messages.text("peppol.directory.search.failed.the.worker.returned"));
        }
        return failedAll(searches, switch (result.status()) {
            case TIMEOUT -> Messages.text("peppol.directory.search.timed.out.after.format", WORKER_TIMEOUT.toSeconds());
            case CANCELLED -> Messages.text("peppol.directory.search.was.cancelled");
            default -> result.message().isBlank()
                ? Messages.text("peppol.directory.search.could.not.run")
                : Messages.text("directory.failure", result.message());
        });
    }

    private static List<PeppolDirectorySearchResult> failedAll(List<WorkerDirectorySearches.Search> searches,
        String message) {
        List<PeppolDirectorySearchResult> results = new ArrayList<>(searches.size());
        for (WorkerDirectorySearches.Search search : searches) {
            results.add(WorkerDirectorySearches.failed(search.environment(), message));
        }
        return List.copyOf(results);
    }

    /** Stop running search workers; later searches report a cancellation. */
    @Override
    public void close() {
        closed.set(true);
        activeClients.forEach(InvoiceWorkerClient::close);
    }
}
