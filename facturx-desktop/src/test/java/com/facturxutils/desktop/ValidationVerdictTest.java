package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.facturxutils.core.ValidationProfile;
import com.facturxutils.desktop.ValidationStateModel.State;
import org.junit.jupiter.api.Test;

class ValidationVerdictTest {
    private static ValidationVerdict result(boolean outdated, long errors, long warnings) {
        return new ValidationVerdict(State.RESULT, outdated, ValidationProfile.DEFAULT, errors, warnings, "");
    }

    @Test
    void beforeAnyRunNothingIsClaimed() {
        ValidationVerdict verdict = ValidationVerdict.notRun();
        assertEquals("neutral", verdict.tone());
        assertEquals(Messages.text("not.validated.yet"), verdict.headline());
        assertEquals("", verdict.meta());
    }

    @Test
    void errorsWarningsAndCleanRunsHaveDistinctTones() {
        assertEquals("failed", result(false, 2, 1).tone());
        assertEquals(Messages.text("failed.format", Messages.text("count.errors", 2), ""), result(false, 2, 1).headline());
        assertEquals("warning", result(false, 0, 1).tone());
        assertEquals(Messages.text("validation.passed.with", Messages.text("count.warnings", 1)), result(false, 0, 1).headline());
        assertEquals("passed", result(false, 0, 0).tone());
        assertEquals(Messages.text("passed"), result(false, 0, 0).headline());
    }

    @Test
    void anEditedInvoiceIsNeverShownAsPassed() {
        ValidationVerdict stale = result(true, 0, 0);
        assertEquals("stale", stale.tone());
        assertEquals(Messages.text("outdated.label"), stale.headline());
    }

    @Test
    void theLineNamesTheRuleSetOfAFinishedRun() {
        assertEquals("Auto", result(false, 0, 0).meta());
        assertEquals("Auto", result(false, 1, 0).meta());
    }

    @Test
    void theLineNamesTheRulesTheRunUsed() {
        ValidationVerdict older = new ValidationVerdict(
            State.RESULT, false, ValidationProfile.DEFAULT, 1, 0, "", "", "EN 16931 CII 1.3.14 (older)");
        assertEquals(Messages.text("auto") + " · EN 16931 CII 1.3.14 (older)", older.meta());
        ValidationVerdict stale = new ValidationVerdict(
            State.RESULT, true, ValidationProfile.DEFAULT, 1, 0, "", "XML changed", "EN 16931 CII 1.3.17");
        assertEquals(Messages.text("was.format", Messages.text("validation.failed.count", Messages.text("count.errors", 1)) + " · " + Messages.text("auto") + " · EN 16931 CII 1.3.17"), stale.meta());
    }

    @Test
    void resultSentenceCoversEveryOutcomeAndPluralizesCounts() {
        assertEquals(Messages.text("not.validated.yet"), ValidationVerdict.notRun().resultText());
        assertEquals(Messages.text("validation.unavailable"), new ValidationVerdict(State.COULD_NOT_RUN, false,
            ValidationProfile.DEFAULT, 0, 0, "Unavailable").resultText());
        assertEquals(Messages.text("validation.results") + Messages.text("count.errors", 2) + ", " + Messages.text("count.warnings", 1), result(false, 2, 1).resultText());
        assertEquals(Messages.text("validation.results") + Messages.text("count.errors", 1), result(false, 1, 0).resultText());
        assertEquals(Messages.text("validation.results") + Messages.text("passed.with") + Messages.text("count.warnings", 1), result(false, 0, 1).resultText());
        assertEquals(Messages.text("validation.results") + Messages.text("passed.with") + Messages.text("count.warnings", 5), result(false, 0, 5).resultText());
        assertEquals(Messages.text("validation.results") + Messages.text("result.pass"), result(false, 0, 0).resultText());
        assertEquals(Messages.text("outdated.label"), result(true, 2, 0).resultText());
    }

    @Test
    void schemaErrorsSayThatTheRulesDidNotRun() {
        ValidationVerdict verdict = new ValidationVerdict(
            State.RESULT, false, ValidationProfile.DEFAULT, 1, 2, "", "", "", true);
        assertEquals(Messages.text("validation.results") + Messages.text("count.errors", 1) + ", " + Messages.text("count.warnings", 2) + Messages.text("rules.skipped.note"), verdict.resultText());
        assertEquals(Messages.text("failed.format", Messages.text("count.errors", 1), Messages.text("rules.skipped.suffix")), verdict.headline());
    }

    @Test
    void anOutOfDateLineSaysWhatTheRunHadSaidAndWhyItIsStale() {
        ValidationVerdict stale = new ValidationVerdict(
            State.RESULT, true, ValidationProfile.DEFAULT, 1, 0, "", "XML changed");
        assertEquals(Messages.text("was.format", Messages.text("validation.failed.count", Messages.text("count.errors", 1)) + " · " + Messages.text("auto")), stale.meta());
        assertEquals("XML changed", stale.reasonNote());
        assertEquals(Messages.text("was.format", Messages.text("passed") + " · " + Messages.text("auto")), result(true, 0, 0).meta());
        assertEquals(Messages.text("was.format", Messages.text("validation.failed.count", Messages.text("count.errors", 1))), stale.staleNote());
        assertEquals("", result(false, 1, 0).staleNote());
        assertEquals("", result(false, 1, 0).reasonNote());
    }

    @Test
    void aRunThatCouldNotStartIsAFailureWithoutAVerdict() {
        ValidationVerdict verdict =
            new ValidationVerdict(State.COULD_NOT_RUN, false, ValidationProfile.DEFAULT, 0, 0, "Worker stopped.");
        assertEquals("failed", verdict.tone());
        assertEquals(Messages.text("validation.unavailable"), verdict.headline());
        assertEquals("", verdict.meta());
    }
}
