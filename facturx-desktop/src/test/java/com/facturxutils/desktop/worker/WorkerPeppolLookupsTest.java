package com.facturxutils.desktop.worker;

import com.facturxutils.core.PeppolBillingCapability;
import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolDiscoveryDetails;
import com.facturxutils.core.PeppolEndpointDetails;
import com.facturxutils.core.PeppolEndpointMetadataStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolSmpCertificate;
import com.facturxutils.core.PeppolStatus;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class WorkerPeppolLookupsTest {
    private static final PeppolParticipantId SELLER = new PeppolParticipantId("0208", "0105477107");
    private static final PeppolParticipantId BUYER = new PeppolParticipantId("0225", "152857363");

    @Test
    void requestCarriesOnlyParticipantsAndEnvironmentsInOrder() throws Exception {
        List<WorkerPeppolLookups.Lookup> lookups = List.of(
            new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.PRODUCTION),
            new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.TEST),
            new WorkerPeppolLookups.Lookup(BUYER, PeppolEnvironment.PRODUCTION));

        byte[] encoded = WorkerPeppolLookups.encodeRequest(lookups);

        assertEquals(lookups, WorkerPeppolLookups.decodeRequest(encoded));
        String text = new String(encoded, StandardCharsets.ISO_8859_1);
        assertTrue(text.contains("0105477107") && text.contains("PRODUCTION"));
    }

    @Test
    void rejectsEmptyOversizedTruncatedAndTrailingRequests() throws Exception {
        assertThrows(IOException.class, () -> WorkerPeppolLookups.encodeRequest(List.of()));
        assertThrows(IOException.class, () -> WorkerPeppolLookups.encodeRequest(Collections.nCopies(
            WorkerPeppolLookups.MAX_LOOKUPS + 1,
            new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.TEST))));

        byte[] encoded = WorkerPeppolLookups.encodeRequest(
            List.of(new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.TEST)));
        assertThrows(IOException.class,
            () -> WorkerPeppolLookups.decodeRequest(Arrays.copyOf(encoded, encoded.length - 1)));
        assertThrows(IOException.class,
            () -> WorkerPeppolLookups.decodeRequest(Arrays.copyOf(encoded, encoded.length + 1)));
        assertThrows(IOException.class,
            () -> WorkerPeppolLookups.decodeRequest("<Invoice/>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void resultsKeepEveryDiscoveryDetail() throws Exception {
        Instant checkedAt = Instant.parse("2026-10-20T10:15:30.123456789Z");
        PeppolEndpointDetails endpoint = new PeppolEndpointDetails(
            "busdox-docid-qns::invoice", "cenbii-procid-ubl::billing", "peppol-transport-as4-v2_0",
            "https://ap.example/as4", "Access point", Instant.parse("2025-01-01T00:00:00Z"), null,
            "mailto:support@example.test", "https://ap.example/info", "CN=AP", "CN=Peppol CA",
            Instant.parse("2025-01-01T00:00:00Z"), Instant.parse("2027-01-01T00:00:00Z"), true);
        PeppolBusinessEntity entity = new PeppolBusinessEntity(
            List.of(new PeppolBusinessName("fr", "Exemple SARL"), new PeppolBusinessName("", "Example")),
            "FR", LocalDate.of(2020, 2, 29));
        PeppolSmpCertificate certificate = new PeppolSmpCertificate("CN=SMP", "CN=Peppol SMP CA", "0a1b",
            Instant.parse("2025-06-01T00:00:00Z"), Instant.parse("2027-06-01T00:00:00Z"), "RSA", 2048,
            "SHA256withRSA");
        PeppolDiscoveryDetails details = new PeppolDiscoveryDetails("edelivery.tech.ec.europa.eu",
            "https://smp.example", List.of("busdox-docid-qns::invoice", "busdox-docid-qns::credit-note"),
            List.of(endpoint), List.of(entity), List.of(certificate), Map.of(
                "busdox-docid-qns::invoice", PeppolEndpointMetadataStatus.FETCHED,
                "busdox-docid-qns::credit-note", PeppolEndpointMetadataStatus.TRUNCATED));
        List<PeppolLookupResult> results = List.of(
            new PeppolLookupResult(PeppolEnvironment.PRODUCTION, PeppolStatus.REGISTERED,
                PeppolBillingCapability.SUPPORTED, checkedAt, "registered", details),
            new PeppolLookupResult(PeppolEnvironment.TEST, PeppolStatus.LOOKUP_FAILED,
                PeppolBillingCapability.UNKNOWN, checkedAt, "Peppol lookup failed: DNS"));

        List<PeppolLookupResult> decoded = WorkerPeppolLookups.decodeResults(
            WorkerPeppolLookups.encodeResults(results), 2);

        assertEquals(results, decoded);
        assertThrows(IOException.class, () -> WorkerPeppolLookups.decodeResults(
            WorkerPeppolLookups.encodeResults(results), 3));
    }

    @Test
    void batchKeepsRequestOrderAndReportsSlowLookupsAsFailures() throws Exception {
        List<WorkerPeppolLookups.Lookup> lookups = List.of(
            new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.PRODUCTION),
            new WorkerPeppolLookups.Lookup(SELLER, PeppolEnvironment.TEST),
            new WorkerPeppolLookups.Lookup(BUYER, PeppolEnvironment.PRODUCTION));

        long started = System.nanoTime();
        List<PeppolLookupResult> results = WorkerPeppolLookups.run(lookups, (participant, environment) -> {
            if (environment == PeppolEnvironment.TEST) {
                try {
                    Thread.sleep(Duration.ofSeconds(30));
                } catch (InterruptedException exception) {
                    Thread.currentThread().interrupt();
                }
            }
            if (participant.equals(BUYER)) {
                throw new IllegalStateException("resolver unavailable");
            }
            return new PeppolLookupResult(environment, PeppolStatus.REGISTERED,
                PeppolBillingCapability.SUPPORTED, Instant.now(), participant.displayValue());
        }, Duration.ofMillis(500));

        assertTrue(Duration.ofNanos(System.nanoTime() - started).compareTo(Duration.ofSeconds(10)) < 0,
            "a slow lookup must not hold the batch past its deadline");
        assertEquals(3, results.size());
        assertEquals(PeppolStatus.REGISTERED, results.get(0).status());
        assertEquals("0208:0105477107", results.get(0).message());
        assertEquals(PeppolEnvironment.TEST, results.get(1).environment());
        assertEquals(PeppolStatus.LOOKUP_FAILED, results.get(1).status());
        assertTrue(results.get(1).message().startsWith("Lookup timed out"));
        assertEquals(PeppolStatus.LOOKUP_FAILED, results.get(2).status());
        assertEquals("Peppol lookup failed: resolver unavailable", results.get(2).message());
    }
}
