package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.PeppolBillingCapability;
import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolDirectoryMatch;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolStatus;
import java.time.Instant;
import java.util.Collections;
import java.util.EnumMap;
import java.util.List;
import org.junit.jupiter.api.Test;

class DirectoryResultsTest {
    private static final Instant AT = Instant.parse("2026-12-03T10:00:00Z");

    private static PeppolDirectorySearchResult found(PeppolEnvironment environment, int total, int matches) {
        PeppolDirectoryMatch match = new PeppolDirectoryMatch("0208:0105477107", List.of(), 0, false, List.of());
        return new PeppolDirectorySearchResult(environment, PeppolDirectoryStatus.FOUND, AT, total, 0,
            Collections.nCopies(matches, match), -1, "");
    }

    @Test
    void theStatusBarSaysWhereEachCountComesFromAndThatItIsDirectoryData() {
        EnumMap<PeppolEnvironment, PeppolDirectorySearchResult> results = new EnumMap<>(PeppolEnvironment.class);
        results.put(PeppolEnvironment.TEST, PeppolDirectorySearchResult.failed(PeppolEnvironment.TEST, AT, "x"));
        results.put(PeppolEnvironment.PRODUCTION, found(PeppolEnvironment.PRODUCTION, 1234, 20));

        assertEquals("Peppol Directory search for “acme” finished: 1,234 results in Production, failed in Test "
                + "(Directory data, not checked live).",
            DirectoryResults.outcome(new PeppolDirectoryQuery("acme"), results));
        results.put(PeppolEnvironment.TEST, PeppolDirectorySearchResult.rateLimited(PeppolEnvironment.TEST, AT, 30));
        results.put(PeppolEnvironment.PRODUCTION, found(PeppolEnvironment.PRODUCTION, 1, 1));
        assertEquals("Peppol Directory search for “acme” finished: 1 result in Production, asked to wait in Test "
                + "(Directory data, not checked live).",
            DirectoryResults.outcome(new PeppolDirectoryQuery("acme"), results));
    }

    @Test
    void tilesShowTheCountOrTheState() {
        assertEquals("Searching", DirectoryResults.tileState(null, true));
        assertEquals("0 results", DirectoryResults.tileState(found(PeppolEnvironment.TEST, 0, 0), false));
        assertEquals("20,900 results", DirectoryResults.tileState(found(PeppolEnvironment.TEST, 20_900, 20), false));
        assertEquals("Asked to wait", DirectoryResults.tileState(
            PeppolDirectorySearchResult.rateLimited(PeppolEnvironment.TEST, AT, 5), false));
        assertEquals("Search failed", DirectoryResults.tileState(
            PeppolDirectorySearchResult.failed(PeppolEnvironment.TEST, AT, "down"), false));
    }

    @Test
    void moreResultsAreOfferedByPagesTheDirectoryServes() {
        assertTrue(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 45, 20), 1));
        assertTrue(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 45, 20), 2));
        assertEquals(5, DirectoryResults.nextPageSize(found(PeppolEnvironment.PRODUCTION, 45, 20), 2));
        assertFalse(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 45, 5), 3));
        assertFalse(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 20, 20), 1));
        assertFalse(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 0, 0), 1));
        // A whole page whose participants fold several entities into one row still has a next page.
        assertTrue(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 45, 19), 1));
        // An empty later page ends the list, whatever the Directory counted.
        assertFalse(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 45, 0), 1));
        // The Directory serves 1,000 results at most, whatever it counts.
        assertTrue(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 20_900, 20), 49));
        assertEquals(20, DirectoryResults.nextPageSize(found(PeppolEnvironment.PRODUCTION, 20_900, 20), 49));
        assertFalse(DirectoryResults.hasMore(found(PeppolEnvironment.PRODUCTION, 20_900, 20), 50));
        assertFalse(DirectoryResults.hasMore(
            PeppolDirectorySearchResult.failed(PeppolEnvironment.PRODUCTION, AT, "x"), 1));
        assertFalse(DirectoryResults.hasMore(null, 1));
    }

    @Test
    void aRetryAfterWaitReadsInWholeUnits() {
        assertEquals("in a moment", DirectoryResults.waitAdvice(-1));
        assertEquals("in 1 second", DirectoryResults.waitAdvice(1));
        assertEquals("in 90 seconds", DirectoryResults.waitAdvice(90));
        assertEquals("in 5 minutes", DirectoryResults.waitAdvice(241));
        assertEquals("in 2 hours", DirectoryResults.waitAdvice(7_200));
        assertEquals("in 24 hours", DirectoryResults.waitAdvice(86_400));
    }

    @Test
    void rowsReadTheNameIdCountryBillingAndDocumentTypes() {
        PeppolDirectoryMatch match = new PeppolDirectoryMatch("9930:DE150625857", List.of("a", "b"), 2, true,
            List.of(new PeppolBusinessEntity(List.of(new PeppolBusinessName("", "Acme GmbH")), "DE", null)));
        assertEquals("Acme GmbH, 9930:DE150625857, Germany, lists Billing invoice, 2 document types",
            DirectoryResults.rowAccessibleText(match));
        assertTrue(DirectoryResults.openable(match));

        PeppolDirectoryMatch anonymous = new PeppolDirectoryMatch("0088:123", List.of(), 1, false, List.of());
        assertEquals("No name published, 0088:123, no Billing invoice listed, 1 document type",
            DirectoryResults.rowAccessibleText(anonymous));

        PeppolDirectoryMatch otherScheme = new PeppolDirectoryMatch("other-scheme::0088:123", List.of(), 0, false,
            List.of());
        assertFalse(DirectoryResults.openable(otherScheme));
    }

    @Test
    void filtersAreSpelledOut() {
        assertEquals("", DirectoryResults.filters(new PeppolDirectoryQuery("acme")));
        assertEquals("DE - Germany · receives Billing invoices",
            DirectoryResults.filters(new PeppolDirectoryQuery("acme", "de", true, 0)));
    }

    @Test
    void onlyText_thatIsNotAParticipantIdIsSearched() {
        assertTrue(LookupPage.isSearchText("Acme GmbH"));
        assertTrue(LookupPage.isSearchText("DE150625857"));
        assertFalse(LookupPage.isSearchText("0225:123456789"));
        assertFalse(LookupPage.isSearchText(" iso6523-actorid-upis::0208:0105477107 "));
        assertFalse(LookupPage.isSearchText("   "));
        assertFalse(LookupPage.isSearchText(null));
    }

    @Test
    void theDirectoryIsSuggestedOnlyWhenNeitherNetworkKnowsTheIdentifier() {
        EnumMap<PeppolEnvironment, PeppolLookupResult> results = new EnumMap<>(PeppolEnvironment.class);
        results.put(PeppolEnvironment.PRODUCTION, new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, AT, ""));
        assertFalse(ParticipantLookupScreen.notRegisteredAnywhere(false, results));
        results.put(PeppolEnvironment.TEST, new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, AT, ""));
        assertTrue(ParticipantLookupScreen.notRegisteredAnywhere(false, results));
        assertFalse(ParticipantLookupScreen.notRegisteredAnywhere(true, results));
        results.put(PeppolEnvironment.TEST, new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.LOOKUP_FAILED, PeppolBillingCapability.UNKNOWN, AT, "down"));
        assertFalse(ParticipantLookupScreen.notRegisteredAnywhere(false, results));
    }
}
