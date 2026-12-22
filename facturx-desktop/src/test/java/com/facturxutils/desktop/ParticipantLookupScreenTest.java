package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.facturxutils.core.PeppolBillingCapability;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolStatus;
import java.time.Instant;
import java.util.EnumMap;
import org.junit.jupiter.api.Test;

class ParticipantLookupScreenTest {
    @Test
    void theFinishedLookupIsSummarisedPerEnvironmentInNetworkOrder() {
        EnumMap<PeppolEnvironment, PeppolLookupResult> results = new EnumMap<>(PeppolEnvironment.class);
        results.put(PeppolEnvironment.TEST, new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.REGISTERED, PeppolBillingCapability.SUPPORTED, Instant.EPOCH, ""));
        results.put(PeppolEnvironment.PRODUCTION, new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, Instant.EPOCH, ""));
        PeppolParticipantId participant = new PeppolParticipantId("0192", "991825827");

        assertEquals(Messages.text("search.finished", participant.displayValue()) + " "
                + Messages.text("production") + " " + DesktopUi.peppolStatusWords(PeppolStatus.NOT_REGISTERED) + ", "
                + Messages.text("test") + " " + DesktopUi.peppolStatusWords(PeppolStatus.REGISTERED) + ".",
            ParticipantLookupScreen.lookupOutcome(participant, results));
    }

    @Test
    void aTestResultOpenedFromTheDirectoryKeepsTestWhileProductionAnswersFirst() {
        EnumMap<PeppolEnvironment, PeppolLookupResult> results = new EnumMap<>(PeppolEnvironment.class);
        assertEquals(PeppolEnvironment.TEST,
            ParticipantLookupScreen.shownEnvironment(PeppolEnvironment.TEST, results, true));
        results.put(PeppolEnvironment.PRODUCTION, new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, Instant.EPOCH, ""));
        assertEquals(PeppolEnvironment.TEST,
            ParticipantLookupScreen.shownEnvironment(PeppolEnvironment.TEST, results, true));
        results.put(PeppolEnvironment.TEST, new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.REGISTERED, PeppolBillingCapability.SUPPORTED, Instant.EPOCH, ""));
        assertEquals(PeppolEnvironment.TEST,
            ParticipantLookupScreen.shownEnvironment(PeppolEnvironment.TEST, results, false));
        // A finished lookup that lacks the chosen answer shows the one it has.
        results.remove(PeppolEnvironment.TEST);
        assertEquals(PeppolEnvironment.PRODUCTION,
            ParticipantLookupScreen.shownEnvironment(PeppolEnvironment.TEST, results, false));
    }
}
