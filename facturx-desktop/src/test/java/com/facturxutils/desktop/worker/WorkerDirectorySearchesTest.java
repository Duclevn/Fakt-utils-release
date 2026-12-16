package com.facturxutils.desktop.worker;

import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolDirectoryMatch;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkerDirectorySearchesTest {
    private static final PeppolDirectoryQuery QUERY = new PeppolDirectoryQuery("Acme  GmbH", "de", true, 2);

    private static List<WorkerDirectorySearches.Search> bothEnvironments() {
        return List.of(
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.PRODUCTION),
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.TEST));
    }

    @Test
    void requestCarriesOnlyTheQueryItsFiltersAndEnvironmentsInOrder() throws Exception {
        byte[] encoded = WorkerDirectorySearches.encodeRequest(bothEnvironments());

        List<WorkerDirectorySearches.Search> decoded = WorkerDirectorySearches.decodeRequest(encoded);
        assertEquals(bothEnvironments(), decoded);
        assertEquals("Acme GmbH", decoded.getFirst().query().text());
        assertEquals("DE", decoded.getFirst().query().countryCode());
        String text = new String(encoded, StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("Acme GmbH") && text.contains("PRODUCTION") && text.contains("TEST"));
    }

    @Test
    void rejectsEmptyOversizedTruncatedTrailingAndInvalidRequests() throws Exception {
        assertThrows(IOException.class, () -> WorkerDirectorySearches.encodeRequest(List.of()));
        assertThrows(IOException.class, () -> WorkerDirectorySearches.encodeRequest(List.of(
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.PRODUCTION),
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.TEST),
            new WorkerDirectorySearches.Search(QUERY, PeppolEnvironment.TEST))));

        byte[] encoded = WorkerDirectorySearches.encodeRequest(bothEnvironments());
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeRequest(Arrays.copyOf(encoded, encoded.length - 1)));
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeRequest(Arrays.copyOf(encoded, encoded.length + 1)));
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeRequest("<Invoice/>".getBytes(StandardCharsets.UTF_8)));
        assertThrows(IOException.class, () -> WorkerDirectorySearches.decodeRequest(new byte[0]));

        // A page index past the Directory's limit is refused when the request is read, not sent on.
        byte[] tampered = encoded.clone();
        String asText = new String(tampered, StandardCharsets.ISO_8859_1);
        int pageAt = asText.indexOf("DE") + 2 + 1;
        tampered[pageAt + 3] = 99;
        assertThrows(IOException.class, () -> WorkerDirectorySearches.decodeRequest(tampered));
    }

    @Test
    void resultsKeepEveryDisplayedField() throws Exception {
        Instant checkedAt = Instant.parse("2026-12-03T10:15:30.123456789Z");
        PeppolDirectoryMatch match = new PeppolDirectoryMatch("0088:5798000000001",
            List.of("busdox-docid-qns::urn:a::Invoice##b::2.1"), 7, true,
            List.of(new PeppolBusinessEntity(
                List.of(new PeppolBusinessName("de", "Acme GmbH"), new PeppolBusinessName("", "Acme")),
                "DE", LocalDate.of(2024, 5, 1)),
                new PeppolBusinessEntity(List.of(), "", null)));
        List<PeppolDirectorySearchResult> results = List.of(
            new PeppolDirectorySearchResult(PeppolEnvironment.PRODUCTION, PeppolDirectoryStatus.FOUND, checkedAt,
                1234, 40, List.of(match), -1, ""),
            PeppolDirectorySearchResult.rateLimited(PeppolEnvironment.TEST, checkedAt, 30));

        List<PeppolDirectorySearchResult> decoded = WorkerDirectorySearches.decodeResults(
            WorkerDirectorySearches.encodeResults(results), 2);

        assertEquals(results, decoded);
        assertEquals(7, decoded.getFirst().matches().getFirst().documentTypeCount());
        assertEquals(30, decoded.get(1).retryAfterSeconds());
    }

    @Test
    void rejectsResultsThatDoNotMatchTheRequestOrAreDamaged() throws Exception {
        byte[] encoded = WorkerDirectorySearches.encodeResults(List.of(
            WorkerDirectorySearches.failed(PeppolEnvironment.PRODUCTION, "down")));

        assertThrows(IOException.class, () -> WorkerDirectorySearches.decodeResults(encoded, 2));
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeResults(Arrays.copyOf(encoded, encoded.length - 1), 1));
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeResults(Arrays.copyOf(encoded, encoded.length + 1), 1));
        assertThrows(IOException.class,
            () -> WorkerDirectorySearches.decodeResults("garbage".getBytes(StandardCharsets.UTF_8), 1));
    }

    @Test
    void runReportsEachPageAndTurnsFailuresAndTimeoutsIntoFailedResults() throws Exception {
        List<PeppolDirectorySearchResult> results = WorkerDirectorySearches.run(bothEnvironments(),
            (query, environment) -> {
                if (environment == PeppolEnvironment.TEST) {
                    throw new IllegalStateException("boom");
                }
                return new PeppolDirectorySearchResult(environment, PeppolDirectoryStatus.FOUND, Instant.now(),
                    0, query.firstResultIndex(), List.of(), -1, "");
            }, Duration.ofSeconds(5));
        assertEquals(PeppolDirectoryStatus.FOUND, results.getFirst().status());
        assertEquals(PeppolDirectoryStatus.FAILED, results.get(1).status());
        assertEquals("Peppol Directory search failed: boom", results.get(1).message());

        CountDownLatch never = new CountDownLatch(1);
        List<PeppolDirectorySearchResult> slow = WorkerDirectorySearches.run(bothEnvironments(),
            (query, environment) -> {
                try {
                    never.await();
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
                return null;
            }, Duration.ofMillis(200));
        assertEquals(PeppolEnvironment.PRODUCTION, slow.getFirst().environment());
        assertEquals(PeppolEnvironment.TEST, slow.get(1).environment());
        assertTrue(slow.stream().allMatch(result -> result.status() == PeppolDirectoryStatus.FAILED
            && result.message().contains("timed out")));

        // A result for the wrong environment is never shown as that page's answer.
        List<PeppolDirectorySearchResult> crossed = WorkerDirectorySearches.run(bothEnvironments(),
            (query, environment) -> WorkerDirectorySearches.failed(PeppolEnvironment.PRODUCTION, "x"),
            Duration.ofSeconds(5));
        assertEquals(PeppolEnvironment.TEST, crossed.get(1).environment());
        assertEquals("Peppol Directory search gave no result.", crossed.get(1).message());
    }
}
