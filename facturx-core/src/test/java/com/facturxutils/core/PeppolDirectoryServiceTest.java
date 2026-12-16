package com.facturxutils.core;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import org.apache.hc.core5.http.message.BasicHeader;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

class PeppolDirectoryServiceTest {
    private static final Instant NOW = Instant.parse("2026-12-03T10:15:30Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
    private static final String BILLING_INVOICE = "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice"
        + "##urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0::2.1";
    private static final String MLR = "urn:oasis:names:specification:ubl:schema:xsd:ApplicationResponse-2::"
        + "ApplicationResponse##urn:fdc:peppol.eu:poacc:trns:mlr:3::2.1";

    private static final String SAMPLE = """
        <?xml version="1.0" encoding="UTF-8"?>
        <resultlist version="1.0" total-result-count="23" used-result-count="2" result-page-index="0"
            result-page-count="20" first-result-index="0" last-result-index="1" query-terms="q=acme"
            creation-dt="2026-12-03T02:00:41.6Z">
          <match>
            <participantID scheme="iso6523-actorid-upis">0208:0123456789</participantID>
            <docTypeID scheme="busdox-docid-qns">%s</docTypeID>
            <docTypeID scheme="busdox-docid-qns">%s</docTypeID>
            <entity>
              <name language="fr">ACME NV</name>
              <name language="nl">ACME Belgie</name>
              <countryCode>BE</countryCode>
              <identifier scheme="0208">0123456789</identifier>
              <contact type="sales" email="hidden@example.invalid"/>
              <regDate>2026-04-27</regDate>
              <futureElement>ignored</futureElement>
            </entity>
          </match>
          <match>
            <participantID scheme="iso6523-actorid-upis">9957:fr43425093069</participantID>
            <docTypeID scheme="busdox-docid-qns">%s</docTypeID>
            <entity><name>Acme   Facility
              Services</name><countryCode>FR</countryCode><regDate>not a date</regDate></entity>
            <entity deleted="true"><name>Old name</name><countryCode>FR</countryCode></entity>
          </match>
        </resultlist>
        """.formatted(MLR, BILLING_INVOICE, MLR);

    @Test
    void readsTheMatchesOfAnAnswer() {
        PeppolDirectorySearchResult result = service(ok(SAMPLE))
            .search(new PeppolDirectoryQuery("acme"), PeppolEnvironment.PRODUCTION);

        assertEquals(PeppolDirectoryStatus.FOUND, result.status());
        assertEquals(PeppolEnvironment.PRODUCTION, result.environment());
        assertEquals(NOW, result.checkedAt());
        assertEquals(23, result.totalCount());
        assertEquals(0, result.firstIndex());
        assertEquals(2, result.matches().size());
        assertTrue(result.hasMore());

        PeppolDirectoryMatch acme = result.matches().get(0);
        assertEquals("0208:0123456789", acme.participantId());
        assertEquals("ACME NV", acme.displayName());
        assertEquals("BE", acme.countryCode());
        assertEquals(2, acme.documentTypeCount());
        assertEquals(List.of("busdox-docid-qns::" + MLR, "busdox-docid-qns::" + BILLING_INVOICE), acme.documentTypes());
        assertTrue(acme.listsBillingInvoice());
        assertEquals(LocalDate.of(2026, 4, 27), acme.entities().getFirst().registrationDate());
        assertEquals(List.of(new PeppolBusinessName("fr", "ACME NV"), new PeppolBusinessName("nl", "ACME Belgie")),
            acme.entities().getFirst().names());

        PeppolDirectoryMatch facility = result.matches().get(1);
        assertEquals("9957:fr43425093069", facility.participantId());
        assertEquals("Acme Facility Services", facility.displayName());
        assertFalse(facility.listsBillingInvoice());
        assertEquals(1, facility.entities().size(), "a deleted entity is not listed");
        assertEquals(null, facility.entities().getFirst().registrationDate());
    }

    @Test
    void anEmptyAnswerIsFoundWithoutMatches() {
        PeppolDirectorySearchResult result = service(ok("""
            <resultlist version="1.0" total-result-count="0" used-result-count="0" result-page-index="0"
              result-page-count="20" first-result-index="0" last-result-index="0" query-terms="q=x"
              creation-dt="2026-12-03T02:00:41Z"/>"""))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.TEST);
        assertEquals(PeppolDirectoryStatus.FOUND, result.status());
        assertTrue(result.matches().isEmpty());
        assertFalse(result.hasMore());
    }

    @Test
    void anotherParticipantSchemeKeepsItsPrefix() {
        PeppolDirectoryMatch match = service(ok(page("<match><participantID scheme=\"other-scheme\">abc</participantID>"
            + "<entity><name>X</name><countryCode>AT</countryCode></entity></match>", 1)))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.TEST).matches().getFirst();
        assertEquals("other-scheme::abc", match.participantId());
    }

    @Test
    void boundsEveryList() {
        StringBuilder matches = new StringBuilder();
        for (int index = 0; index < 25; index++) {
            matches.append("<match><participantID scheme=\"iso6523-actorid-upis\">0088:").append(index)
                .append("</participantID>");
            if (index == 0) {
                for (int type = 0; type < 300; type++) {
                    matches.append("<docTypeID scheme=\"busdox-docid-qns\">urn:x:").append(type).append("</docTypeID>");
                }
                for (int entity = 0; entity < 20; entity++) {
                    matches.append("<entity><name>").append("N".repeat(2_000)).append("</name>"
                        + "<countryCode>DE</countryCode></entity>");
                }
            }
            matches.append("</match>");
        }
        PeppolDirectorySearchResult result = service(ok(page(matches.toString(), 25)))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);

        assertEquals(PeppolDirectoryQuery.PAGE_SIZE, result.matches().size());
        PeppolDirectoryMatch first = result.matches().getFirst();
        assertEquals(300, first.documentTypeCount());
        assertEquals(PeppolDirectoryMatch.MAX_DOCUMENT_TYPES, first.documentTypes().size());
        assertEquals(PeppolDirectoryMatch.MAX_ENTITIES, first.entities().size());
        assertEquals(PeppolDirectoryResultParser.MAX_TEXT_LENGTH, first.displayName().length());
    }

    @Test
    void refusesAnswersThatAreNotAResultList() {
        for (String body : List.of(
            "<html><body>maintenance</body></html>",
            "<r:resultlist xmlns:r=\"urn:x\" total-result-count=\"1\" first-result-index=\"0\"/>",
            "<resultlist total-result-count=\"many\" first-result-index=\"0\"/>",
            "<resultlist total-result-count=\"-1\" first-result-index=\"0\"/>",
            "not xml at all",
            // A result without a participant ID, and a first page that counts results but lists none.
            "<resultlist total-result-count=\"1\" first-result-index=\"0\"><match><entity><name>X</name>"
                + "</entity></match></resultlist>",
            "<resultlist total-result-count=\"1\" first-result-index=\"0\"><match><participantID "
                + "scheme=\"iso6523-actorid-upis\"> </participantID></match></resultlist>",
            "<resultlist total-result-count=\"3\" first-result-index=\"0\"/>",
            "<?xml version=\"1.0\"?><!DOCTYPE r [<!ENTITY x SYSTEM \"file:///c:/windows/win.ini\">]>"
                + "<resultlist total-result-count=\"1\" first-result-index=\"0\"><match><participantID>&x;"
                + "</participantID></match></resultlist>")) {
            PeppolDirectorySearchResult result = service(ok(body))
                .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);
            assertEquals(PeppolDirectoryStatus.FAILED, result.status(), body);
            assertTrue(result.matches().isEmpty());
            assertTrue(result.message().startsWith("Peppol Directory search failed: "), result.message());
        }
    }

    @Test
    void reportsHttpStatusesAndRateLimits() {
        PeppolDirectorySearchResult limited = service((query, environment) ->
            new PeppolDirectoryClient.Response(429, null, 30))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);
        assertEquals(PeppolDirectoryStatus.RATE_LIMITED, limited.status());
        assertEquals(30, limited.retryAfterSeconds());

        PeppolDirectorySearchResult failed = service((query, environment) ->
            new PeppolDirectoryClient.Response(503, null, -1))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.TEST);
        assertEquals(PeppolDirectoryStatus.FAILED, failed.status());
        assertEquals("The Peppol Directory answered with HTTP status 503.", failed.message());

        assertEquals(PeppolDirectoryStatus.FAILED, service((query, environment) -> null)
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.TEST).status());

        java.time.Instant now = java.time.Instant.parse("2026-10-21T07:27:00Z");
        assertEquals(30, HelgerPeppolDirectoryClient.retryAfterSeconds(new BasicHeader("Retry-After", " 30 "), now));
        assertEquals(60, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "Wed, 21 Oct 2026 07:28:00 GMT"), now));
        assertEquals(0, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "Wed, 21 Oct 2026 07:00:00 GMT"), now));
        assertEquals(-1, HelgerPeppolDirectoryClient.retryAfterSeconds(new BasicHeader("Retry-After", "-4"), now));
        assertEquals(-1, HelgerPeppolDirectoryClient.retryAfterSeconds(new BasicHeader("Retry-After", "soon"), now));
        assertEquals(24 * 60 * 60, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "99999999999"), now));
        assertEquals(24 * 60 * 60, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "999999999999999999999999"), now));
        assertEquals(-1, HelgerPeppolDirectoryClient.retryAfterSeconds(null, now));
        // The obsolete forms HTTP recipients must read too: RFC 850 and asctime.
        assertEquals(60, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "Wednesday, 21-Oct-26 07:28:00 GMT"), now));
        assertEquals(60, HelgerPeppolDirectoryClient.retryAfterSeconds(
            new BasicHeader("Retry-After", "Wed Oct 21 07:28:00 2026"), now));
        assertEquals(java.time.Instant.parse("1994-11-06T08:49:37Z"), HelgerPeppolDirectoryClient.httpDate(
            "Sun Nov  6 08:49:37 1994", now));
        assertEquals(java.time.Instant.parse("1994-11-06T08:49:37Z"), HelgerPeppolDirectoryClient.httpDate(
            "Sunday, 06-Nov-94 08:49:37 GMT", now));
    }

    @Test
    void anAnswerToAnotherPageOrAnEmptyCountedFirstPageIsAFailedSearch() {
        String match = "<match><participantID scheme=\"iso6523-actorid-upis\">0088:1</participantID></match>";
        PeppolDirectorySearchResult shifted = service(ok("<resultlist total-result-count=\"45\" "
            + "first-result-index=\"0\">" + match + "</resultlist>"))
            .search(new PeppolDirectoryQuery("x", "", false, 1), PeppolEnvironment.PRODUCTION);
        assertEquals(PeppolDirectoryStatus.FAILED, shifted.status());
        assertEquals("The Peppol Directory answered with results from 1 instead of 21.", shifted.message());

        PeppolDirectorySearchResult countedButEmpty = service(ok("<resultlist total-result-count=\"3\" "
            + "first-result-index=\"20\"/>"))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);
        assertEquals(PeppolDirectoryStatus.FAILED, countedButEmpty.status());

        // A later page that comes back empty ends the list; it is not a failure.
        PeppolDirectorySearchResult emptyLater = service(ok("<resultlist total-result-count=\"45\" "
            + "first-result-index=\"40\"/>"))
            .search(new PeppolDirectoryQuery("x", "", false, 2), PeppolEnvironment.PRODUCTION);
        assertEquals(PeppolDirectoryStatus.FOUND, emptyLater.status());
        assertTrue(emptyLater.matches().isEmpty());
    }

    @Test
    void aNetworkFailureIsAFailedResultAndKeepsTheInterrupt() {
        PeppolDirectorySearchResult failed = service((query, environment) -> {
            throw new IOException("Connect to directory.peppol.eu:443 failed: Connection timed out");
        }).search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);
        assertEquals(PeppolDirectoryStatus.FAILED, failed.status());
        assertEquals("Peppol Directory search failed: Connect to directory.peppol.eu:443 failed: Connection timed out",
            failed.message());

        try {
            PeppolDirectorySearchResult interrupted = service((query, environment) -> {
                throw new InterruptedException();
            }).search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION);
            assertEquals(PeppolDirectoryStatus.FAILED, interrupted.status());
            assertTrue(Thread.currentThread().isInterrupted());
        } finally {
            Thread.interrupted();
        }
    }

    @Test
    void anOversizedBodyIsRefused() {
        byte[] body = new byte[HelgerPeppolDirectoryClient.MAX_RESPONSE_BYTES + 1];
        assertEquals(PeppolDirectoryStatus.FAILED, service((query, environment) ->
            new PeppolDirectoryClient.Response(200, body, -1))
            .search(new PeppolDirectoryQuery("x"), PeppolEnvironment.PRODUCTION).status());
    }

    @Test
    void queriesAreValidatedAndNormalized() {
        PeppolDirectoryQuery query = new PeppolDirectoryQuery("  ACME \t  Nordic\n ", "dk", true, 0);
        assertEquals("ACME Nordic", query.text());
        assertEquals("DK", query.countryCode());
        assertEquals(1, query.nextPage().pageIndex());
        assertEquals(20, query.nextPage().firstResultIndex());

        String withControl = "a" + (char) 7 + "b";
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("   "));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery(null));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x".repeat(201)));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery(withControl));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x", "BEL", false, 0));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x", "1A", false, 0));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x", "", false, -1));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x", "", false,
            PeppolDirectoryQuery.MAX_PAGE_INDEX + 1));
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectoryQuery("x", "", false,
            PeppolDirectoryQuery.MAX_PAGE_INDEX).nextPage());
    }

    @Test
    void theLibraryQueryCarriesTheTextAndFilters() {
        String plain = HelgerPeppolDirectoryClient.searchQuery(new PeppolDirectoryQuery("acme & co")).getAsQueryString();
        assertTrue(plain.startsWith("q=acme+%26+co"), plain);
        assertFalse(plain.contains("country="), plain);
        assertFalse(plain.contains("doctype="), plain);

        String filtered = HelgerPeppolDirectoryClient.searchQuery(
            new PeppolDirectoryQuery("acme", "BE", true, 2)).getAsQueryString();
        assertTrue(filtered.contains("country=BE"), filtered);
        assertTrue(filtered.contains("doctype=busdox-docid-qns%3A%3Aurn%3Aoasis%3Anames%3Aspecification%3Aubl"
            + "%3Aschema%3Axsd%3AInvoice-2%3A%3AInvoice"), filtered);
        assertTrue(filtered.contains("resultPageIndex=2"), filtered);
        assertEquals("https://directory.peppol.eu/", HelgerPeppolDirectoryClient.host(PeppolEnvironment.PRODUCTION)
            .toString());
        assertEquals("https://test-directory.peppol.eu/", HelgerPeppolDirectoryClient.host(PeppolEnvironment.TEST)
            .toString());
    }

    @Test
    void recognizesParticipantIdentifierInput() {
        for (String id : List.of("0225:123456789", " 0208:0123456789 ", "iso6523-actorid-upis::0088:5790000000001",
            "ISO6523-ACTORID-UPIS::9925:BE0123456789", "0225 : 123456789", "9999:anything")) {
            assertTrue(PeppolDirectoryService.looksLikeParticipantId(id), id);
        }
        for (String text : List.of("acme", "BE0123456789", "0225", "225:123", "0225:", ":123", "acme 0225:123",
            "0225:123 456", "busdox::x", "")) {
            assertFalse(PeppolDirectoryService.looksLikeParticipantId(text), text);
        }
        assertFalse(PeppolDirectoryService.looksLikeParticipantId(null));
    }

    @Test
    void resultsGuardTheirInvariants() {
        PeppolDirectoryMatch match = new PeppolDirectoryMatch("0088:1", List.of(), 0, false, List.of());
        assertThrows(IllegalArgumentException.class, () -> new PeppolDirectorySearchResult(PeppolEnvironment.TEST,
            PeppolDirectoryStatus.FAILED, NOW, 1, 0, List.of(match), -1, "x"));
        PeppolDirectorySearchResult capped = new PeppolDirectorySearchResult(PeppolEnvironment.TEST,
            PeppolDirectoryStatus.FOUND, NOW, 20_900, 980, Collections.nCopies(20, match), -1, "");
        assertEquals(1_000, capped.servableCount());
        assertFalse(capped.hasMore(), "the Directory serves no result after the 1000th");
        assertEquals("", match.displayName());
        assertEquals("", match.countryCode());
    }

    @Test
    @EnabledIfSystemProperty(named = "peppolutils.directory.live", matches = "true")
    void searchesTheLiveDirectory() {
        PeppolDirectoryService service = new PeppolDirectoryService();
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            PeppolDirectorySearchResult result = service.search(
                new PeppolDirectoryQuery("acme", "", true, 0), environment);
            assertEquals(PeppolDirectoryStatus.FOUND, result.status(), result.message());
            assertFalse(result.matches().isEmpty(), environment.name());
            assertTrue(result.matches().stream().allMatch(PeppolDirectoryMatch::listsBillingInvoice), environment.name());
        }
    }

    private static PeppolDirectoryService service(PeppolDirectoryClient client) {
        return new PeppolDirectoryService(client, CLOCK);
    }

    private static PeppolDirectoryClient ok(String body) {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        return (query, environment) -> new PeppolDirectoryClient.Response(200, bytes, -1);
    }

    private static String page(String matches, int total) {
        return "<resultlist version=\"1.0\" total-result-count=\"" + total + "\" used-result-count=\"1\""
            + " result-page-index=\"0\" result-page-count=\"20\" first-result-index=\"0\" last-result-index=\"0\""
            + " query-terms=\"q=x\" creation-dt=\"2026-12-03T02:00:41Z\">" + matches + "</resultlist>";
    }
}
