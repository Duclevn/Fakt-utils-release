package com.facturxutils.core;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.ServiceConfigurationError;

/**
 * Searches the public Peppol Directory (directory.peppol.eu for Production,
 * test-directory.peppol.eu for Test) by name, VAT number or any other text.
 *
 * <p>The Directory holds what participants' SMPs published when they were last
 * indexed, so its answers can lag behind the SMP: a match is a lead, and the live
 * lookup ({@link PeppolService#lookup}) stays the source of truth. A search sends
 * only the query text and its filters. Nothing is cached; every call asks the
 * Directory again. A failure is {@link PeppolDirectoryStatus#FAILED}, never an
 * empty result.
 */
public final class PeppolDirectoryService {
    private final PeppolDirectoryClient client;
    private final Clock clock;

    public PeppolDirectoryService() {
        this(new HelgerPeppolDirectoryClient(), Clock.systemUTC());
    }

    PeppolDirectoryService(PeppolDirectoryClient client, Clock clock) {
        this.client = Objects.requireNonNull(client, "client");
        this.clock = Objects.requireNonNull(clock, "clock");
    }

    /**
     * True when the input has the shape of a Peppol participant identifier (an
     * ISO 6523 code, a colon and a value, optionally after
     * {@code iso6523-actorid-upis::}). Such input is looked up live in the SMP
     * instead of searched in the Directory; whether the scheme and value are valid
     * is {@link PeppolService#parseParticipantId}'s decision.
     */
    public static boolean looksLikeParticipantId(String input) {
        return PeppolDirectoryQuery.looksLikeParticipantId(input);
    }

    /** One page of results from one environment's Directory, asked for now. */
    public PeppolDirectorySearchResult search(PeppolDirectoryQuery query, PeppolEnvironment environment) {
        Objects.requireNonNull(query, "query");
        Objects.requireNonNull(environment, "environment");
        Instant now = clock.instant();
        try {
            PeppolDirectoryClient.Response response = client.fetch(query, environment);
            if (response == null) {
                return PeppolDirectorySearchResult.failed(environment, now, "The Peppol Directory gave no answer.");
            }
            if (response.statusCode() == 429) {
                return PeppolDirectorySearchResult.rateLimited(environment, now, response.retryAfterSeconds());
            }
            byte[] body = response.body();
            if (response.statusCode() != 200 || body == null) {
                return PeppolDirectorySearchResult.failed(environment, now,
                    "The Peppol Directory answered with HTTP status " + response.statusCode() + ".");
            }
            PeppolDirectoryResultParser.Page page = PeppolDirectoryResultParser.parse(body);
            // An answer to another page, or a first page that counts results but lists none, is unusable:
            // shown, it would repeat rows or say that nothing matches.
            if (!page.matches().isEmpty() && page.firstIndex() != query.firstResultIndex()) {
                return PeppolDirectorySearchResult.failed(environment, now, "The Peppol Directory answered with "
                    + "results from " + (page.firstIndex() + 1) + " instead of " + (query.firstResultIndex() + 1) + ".");
            }
            if (query.pageIndex() == 0 && page.totalCount() > 0 && page.matches().isEmpty()) {
                return PeppolDirectorySearchResult.failed(environment, now,
                    "The Peppol Directory counted " + page.totalCount() + " results but listed none.");
            }
            return new PeppolDirectorySearchResult(environment, PeppolDirectoryStatus.FOUND, now,
                page.totalCount(), page.firstIndex(), page.matches(), -1, "");
        } catch (Exception | LinkageError | ServiceConfigurationError exception) {
            if (exception instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            return PeppolDirectorySearchResult.failed(environment, now, readableMessage(exception));
        }
    }

    private static String readableMessage(Throwable exception) {
        String message = exception.getMessage();
        return message == null || message.isBlank()
            ? "Peppol Directory search failed: " + exception.getClass().getSimpleName()
            : "Peppol Directory search failed: " + message;
    }
}
