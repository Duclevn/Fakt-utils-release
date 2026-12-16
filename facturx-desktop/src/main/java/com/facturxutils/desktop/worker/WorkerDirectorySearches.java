package com.facturxutils.desktop.worker;

import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolDirectoryMatch;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.DataOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.BiFunction;

/**
 * Bounded binary request and result files for the Peppol Directory searches of
 * one explicit search (one page in Production and Test).
 *
 * <p>The request carries only the typed search text, its filters, the page and
 * the environments, never invoice content. The worker runs them in one process,
 * so the window never loads the HTTP and XML stacks.
 */
public final class WorkerDirectorySearches {
    /** One page in each environment. */
    public static final int MAX_SEARCHES = 2;
    /** Both pages run at once; each HTTP exchange has its own 5 s connect and 15 s read limit. */
    public static final Duration SEARCH_TIMEOUT = Duration.ofSeconds(40);
    private static final int REQUEST_MAGIC = 0x50445331;
    private static final int RESULT_MAGIC = 0x50445231;
    private static final int VERSION = 1;
    private static final int MAX_REQUEST_BYTES = 16 * 1024;
    private static final int MAX_FIELD_BYTES = 8 * 1024;
    private static final int MAX_LIST_ITEMS = 512;
    private static final int MAX_RESULT_BYTES = 8 * 1024 * 1024;
    private static final WorkerBinaryCodec CODEC = new WorkerBinaryCodec("Peppol Directory data", MAX_FIELD_BYTES, MAX_LIST_ITEMS);

    private WorkerDirectorySearches() {
    }

    /** One page of one query in one environment. */
    public record Search(PeppolDirectoryQuery query, PeppolEnvironment environment) {
        public Search {
            Objects.requireNonNull(query, "query");
            Objects.requireNonNull(environment, "environment");
        }
    }

    public static byte[] encodeRequest(List<Search> searches) throws IOException {
        if (searches == null || searches.isEmpty() || searches.size() > MAX_SEARCHES) {
            throw new IOException("A Peppol Directory search needs 1 to " + MAX_SEARCHES + " pages.");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(REQUEST_MAGIC);
            output.writeInt(VERSION);
            output.writeInt(searches.size());
            for (Search search : searches) {
                CODEC.writeString(output, search.query().text());
                CODEC.writeString(output, search.query().countryCode());
                output.writeBoolean(search.query().billingInvoicesOnly());
                output.writeInt(search.query().pageIndex());
                CODEC.writeString(output, search.environment().name());
            }
        }
        return bytes.toByteArray();
    }

    static List<Search> decodeRequest(byte[] encoded) throws IOException {
        try (DataInputStream input = CODEC.open(encoded, MAX_REQUEST_BYTES)) {
            if (input.readInt() != REQUEST_MAGIC || input.readInt() != VERSION) {
                throw new IOException("Peppol Directory search request has an unsupported format.");
            }
            int count = input.readInt();
            if (count < 1 || count > MAX_SEARCHES) {
                throw new IOException("Peppol Directory search request has an invalid page count.");
            }
            List<Search> searches = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                String text = CODEC.readString(input);
                String country = CODEC.readString(input);
                boolean billingOnly = input.readBoolean();
                int page = input.readInt();
                PeppolEnvironment environment = CODEC.readEnum(input, PeppolEnvironment.class);
                try {
                    searches.add(new Search(new PeppolDirectoryQuery(text, country, billingOnly, page), environment));
                } catch (IllegalArgumentException exception) {
                    throw new IOException("Peppol Directory search request contains an invalid query.", exception);
                }
            }
            CODEC.requireEnd(input);
            return List.copyOf(searches);
        } catch (EOFException exception) {
            throw new IOException("Peppol Directory search request is truncated.", exception);
        }
    }

    /**
     * Run every page concurrently. A page that outlives the deadline is reported
     * as {@link PeppolDirectoryStatus#FAILED}.
     */
    static List<PeppolDirectorySearchResult> run(List<Search> searches,
        BiFunction<PeppolDirectoryQuery, PeppolEnvironment, PeppolDirectorySearchResult> searchFunction,
        Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        List<PeppolDirectorySearchResult> results = new ArrayList<>(searches.size());
        // Not try-with-resources: close() would wait for interrupted searches to unwind.
        ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            List<Future<PeppolDirectorySearchResult>> futures = new ArrayList<>(searches.size());
            for (Search search : searches) {
                futures.add(executor.submit(() -> searchFunction.apply(search.query(), search.environment())));
            }
            for (int index = 0; index < searches.size(); index++) {
                Future<PeppolDirectorySearchResult> future = futures.get(index);
                PeppolEnvironment environment = searches.get(index).environment();
                try {
                    PeppolDirectorySearchResult result =
                        future.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
                    results.add(result == null || result.environment() != environment
                        ? failed(environment, "Peppol Directory search gave no result.")
                        : result);
                } catch (TimeoutException exception) {
                    future.cancel(true);
                    results.add(failed(environment,
                        "Peppol Directory search timed out after " + timeout.toSeconds() + " seconds."));
                } catch (ExecutionException exception) {
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    results.add(failed(environment, "Peppol Directory search failed: "
                        + Objects.requireNonNullElse(cause.getMessage(), cause.getClass().getSimpleName())));
                }
            }
        } finally {
            executor.shutdownNow();
        }
        return List.copyOf(results);
    }

    public static PeppolDirectorySearchResult failed(PeppolEnvironment environment, String message) {
        return PeppolDirectorySearchResult.failed(environment, Instant.now(), message);
    }

    static byte[] encodeResults(List<PeppolDirectorySearchResult> results) throws IOException {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (DataOutputStream output = new DataOutputStream(bytes)) {
            output.writeInt(RESULT_MAGIC);
            output.writeInt(VERSION);
            CODEC.writeCount(output, results.size());
            for (PeppolDirectorySearchResult result : results) {
                writeResult(output, result);
            }
        }
        if (bytes.size() > MAX_RESULT_BYTES) {
            throw new IOException("Peppol Directory results exceed their size limit.");
        }
        return bytes.toByteArray();
    }

    public static List<PeppolDirectorySearchResult> decodeResults(byte[] encoded, int expectedCount)
            throws IOException {
        try (DataInputStream input = CODEC.open(encoded, MAX_RESULT_BYTES)) {
            if (input.readInt() != RESULT_MAGIC || input.readInt() != VERSION) {
                throw new IOException("Peppol Directory results have an unsupported format.");
            }
            int count = CODEC.readCount(input);
            if (count != expectedCount) {
                throw new IOException("Peppol Directory results do not match the request.");
            }
            List<PeppolDirectorySearchResult> results = new ArrayList<>(count);
            for (int index = 0; index < count; index++) {
                results.add(readResult(input));
            }
            CODEC.requireEnd(input);
            return List.copyOf(results);
        } catch (EOFException exception) {
            throw new IOException("Peppol Directory results are truncated.", exception);
        } catch (RuntimeException exception) {
            throw new IOException("Peppol Directory results are invalid.", exception);
        }
    }

    private static void writeResult(DataOutputStream output, PeppolDirectorySearchResult result)
            throws IOException {
        CODEC.writeString(output, result.environment().name());
        CODEC.writeString(output, result.status().name());
        output.writeLong(result.checkedAt().getEpochSecond());
        output.writeInt(result.checkedAt().getNano());
        output.writeInt(result.totalCount());
        output.writeInt(result.firstIndex());
        output.writeInt(result.retryAfterSeconds());
        CODEC.writeString(output, result.message());
        CODEC.writeCount(output, result.matches().size());
        for (PeppolDirectoryMatch match : result.matches()) {
            CODEC.writeString(output, match.participantId());
            CODEC.writeCount(output, match.documentTypes().size());
            for (String documentType : match.documentTypes()) {
                CODEC.writeString(output, documentType);
            }
            output.writeInt(match.documentTypeCount());
            output.writeBoolean(match.listsBillingInvoice());
            CODEC.writeCount(output, match.entities().size());
            for (PeppolBusinessEntity entity : match.entities()) {
                CODEC.writeCount(output, entity.names().size());
                for (PeppolBusinessName name : entity.names()) {
                    CODEC.writeString(output, name.language());
                    CODEC.writeString(output, name.value());
                }
                CODEC.writeString(output, entity.countryCode());
                output.writeBoolean(entity.registrationDate() != null);
                if (entity.registrationDate() != null) {
                    output.writeLong(entity.registrationDate().toEpochDay());
                }
            }
        }
    }

    private static PeppolDirectorySearchResult readResult(DataInputStream input) throws IOException {
        PeppolEnvironment environment = CODEC.readEnum(input, PeppolEnvironment.class);
        PeppolDirectoryStatus status = CODEC.readEnum(input, PeppolDirectoryStatus.class);
        Instant checkedAt;
        try {
            checkedAt = Instant.ofEpochSecond(input.readLong(), input.readInt());
        } catch (RuntimeException exception) {
            throw new IOException("Peppol Directory results contain an invalid time.", exception);
        }
        int total = input.readInt();
        int first = input.readInt();
        int retryAfter = input.readInt();
        String message = CODEC.readString(input);
        int matchCount = CODEC.readCount(input);
        if (matchCount > PeppolDirectoryQuery.PAGE_SIZE) {
            throw new IOException("Peppol Directory results hold too many matches.");
        }
        List<PeppolDirectoryMatch> matches = new ArrayList<>(matchCount);
        for (int index = 0; index < matchCount; index++) {
            String participantId = CODEC.readString(input);
            int typeCount = CODEC.readCount(input);
            List<String> documentTypes = new ArrayList<>(typeCount);
            for (int type = 0; type < typeCount; type++) {
                documentTypes.add(CODEC.readString(input));
            }
            int documentTypeCount = input.readInt();
            boolean billing = input.readBoolean();
            int entityCount = CODEC.readCount(input);
            List<PeppolBusinessEntity> entities = new ArrayList<>(entityCount);
            for (int entity = 0; entity < entityCount; entity++) {
                int nameCount = CODEC.readCount(input);
                List<PeppolBusinessName> names = new ArrayList<>(nameCount);
                for (int name = 0; name < nameCount; name++) {
                    names.add(new PeppolBusinessName(CODEC.readString(input), CODEC.readString(input)));
                }
                String country = CODEC.readString(input);
                LocalDate registered = input.readBoolean() ? LocalDate.ofEpochDay(input.readLong()) : null;
                entities.add(new PeppolBusinessEntity(names, country, registered));
            }
            matches.add(new PeppolDirectoryMatch(participantId, documentTypes, documentTypeCount, billing, entities));
        }
        return new PeppolDirectorySearchResult(environment, status, checkedAt, total, first, matches, retryAfter,
            message);
    }

}
