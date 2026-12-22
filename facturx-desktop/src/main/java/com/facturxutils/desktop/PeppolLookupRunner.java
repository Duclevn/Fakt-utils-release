package com.facturxutils.desktop;

import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolStatus;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerOutput;
import com.facturxutils.desktop.worker.WorkerPeppolLookups;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResult;
import com.facturxutils.desktop.worker.WorkerStatus;
import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;

/**
 * Runs the Peppol lookups of one explicit check in one short-lived worker JVM.
 *
 * <p>The SMP client, DNS resolver, HTTP and XML-signature stacks then never
 * load into the window process. The worker receives only participant
 * identifiers and environments. Each lookup reports exactly one result on the
 * JavaFX application thread: the network result, or a
 * {@link PeppolStatus#LOOKUP_FAILED} result when the worker times out, fails
 * or is cancelled. The lookup executor is owned and shut down by the
 * application; {@link #close()} stops running workers.
 */
final class PeppolLookupRunner implements AutoCloseable {
    /** The worker's own per-lookup deadline plus JVM start-up. */
    static final Duration WORKER_TIMEOUT = WorkerPeppolLookups.LOOKUP_TIMEOUT.plusSeconds(30);
    private static final String REQUEST_NAME = "peppol-lookup.bin";
    private static final String RESULTS_KIND = "peppol-results";

    record Lookup(PeppolParticipantId participantId, PeppolEnvironment environment,
        Consumer<PeppolLookupResult> onResult) {
        Lookup {
            Objects.requireNonNull(participantId, "participantId");
            Objects.requireNonNull(environment, "environment");
            Objects.requireNonNull(onResult, "onResult");
        }
    }

    private final ExecutorService lookupExecutor;
    private final Supplier<InvoiceWorkerClient> clientFactory;
    private final Set<InvoiceWorkerClient> activeClients = ConcurrentHashMap.newKeySet();
    private final AtomicBoolean closed = new AtomicBoolean();

    PeppolLookupRunner(ExecutorService lookupExecutor) {
        this(lookupExecutor, () -> new InvoiceWorkerClient(WORKER_TIMEOUT));
    }

    PeppolLookupRunner(ExecutorService lookupExecutor, Supplier<InvoiceWorkerClient> clientFactory) {
        this.lookupExecutor = lookupExecutor;
        this.clientFactory = clientFactory;
    }

    /** Start every lookup of one explicit check in a single worker. */
    void lookup(List<Lookup> lookups) {
        if (lookups.isEmpty()) {
            return;
        }
        List<Lookup> batch = List.copyOf(lookups);
        try {
            lookupExecutor.submit(() -> {
                List<PeppolLookupResult> results = run(batch);
                Platform.runLater(() -> {
                    for (int index = 0; index < batch.size(); index++) {
                        batch.get(index).onResult().accept(results.get(index));
                    }
                });
            });
        } catch (RejectedExecutionException exception) {
            // The application is stopping; nobody is left to show results.
        }
    }

    /** Run a batch on the calling thread; results follow the request order. */
    List<PeppolLookupResult> run(List<Lookup> lookups) {
        if (closed.get()) {
            return failedAll(lookups, Messages.text("peppol.lookup.was.cancelled"));
        }
        byte[] request;
        try {
            request = WorkerPeppolLookups.encodeRequest(lookups.stream()
                .map(lookup -> new WorkerPeppolLookups.Lookup(lookup.participantId(), lookup.environment()))
                .toList());
        } catch (IOException exception) {
            return failedAll(lookups, Messages.text("peppol.lookup.could.not.start.format", Messages.detailedError(exception)));
        }
        InvoiceWorkerClient client = clientFactory.get();
        activeClients.add(client);
        try {
            if (closed.get()) {
                return failedAll(lookups, Messages.text("peppol.lookup.was.cancelled"));
            }
            WorkerResult result = client.execute(new WorkerRequest(WorkerOperation.PEPPOL_LOOKUP,
                request, null, REQUEST_NAME, REQUEST_NAME, null));
            return results(lookups, result);
        } finally {
            activeClients.remove(client);
            client.close();
        }
    }

    static List<PeppolLookupResult> results(List<Lookup> lookups, WorkerResult result) {
        if (result.status() == WorkerStatus.SUCCESS) {
            List<WorkerOutput> outputs = result.outputs();
            if (outputs.size() == 1 && RESULTS_KIND.equals(outputs.getFirst().kind())) {
                try {
                    List<PeppolLookupResult> decoded = WorkerPeppolLookups.decodeResults(
                        outputs.getFirst().bytes(), lookups.size());
                    for (int index = 0; index < lookups.size(); index++) {
                        if (decoded.get(index).environment() != lookups.get(index).environment()) {
                            throw new IOException(Messages.text("peppol.lookup.results.do.not.match.the"));
                        }
                    }
                    return decoded;
                } catch (IOException exception) {
                    return failedAll(lookups, Messages.text("peppol.lookup.failed.format", Messages.detailedError(exception)));
                }
            }
            return failedAll(lookups, Messages.text("peppol.lookup.failed.the.worker.returned.no"));
        }
        return failedAll(lookups, switch (result.status()) {
            case TIMEOUT -> Messages.text("lookup.timed.out.after.format", WORKER_TIMEOUT.toSeconds());
            case CANCELLED -> Messages.text("peppol.lookup.was.cancelled");
            default -> result.message().isBlank()
                ? Messages.text("peppol.lookup.could.not.run")
                : Messages.text("lookup.failure", result.message());
        });
    }

    private static List<PeppolLookupResult> failedAll(List<Lookup> lookups, String message) {
        List<PeppolLookupResult> results = new ArrayList<>(lookups.size());
        for (Lookup lookup : lookups) {
            results.add(WorkerPeppolLookups.failed(lookup.environment(), message));
        }
        return List.copyOf(results);
    }

    /** Stop running lookup workers; later lookups report a cancellation. */
    @Override
    public void close() {
        closed.set(true);
        activeClients.forEach(InvoiceWorkerClient::close);
    }
}
