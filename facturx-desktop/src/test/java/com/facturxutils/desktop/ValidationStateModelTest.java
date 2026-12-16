package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.ValidationProfile;
import com.facturxutils.desktop.ValidationStateModel.State;
import org.junit.jupiter.api.Test;

class ValidationStateModelTest {
    @Test
    void startsNotRunAndCannotBeOutdated() {
        ValidationStateModel model = new ValidationStateModel();

        assertEquals(State.NOT_RUN, model.state());
        assertFalse(model.markOutdated("XML changed"));
        assertFalse(model.isOutdated());
        assertFalse(model.staleForProfile(ValidationProfile.FRANCE_CTC));
    }

    @Test
    void aReportBecomesOutdatedWhenTheXmlChangesAndKeepsTheFirstReason() {
        ValidationStateModel model = new ValidationStateModel();
        model.showReport(ValidationProfile.DEFAULT);

        assertTrue(model.markOutdated("XML changed"));
        assertFalse(model.markOutdated("validation profile changed"));

        assertTrue(model.isOutdated());
        assertEquals("XML changed", model.outdatedReason());
        assertTrue(model.hasReport());
    }

    @Test
    void changingTheProfileAfterAReportMakesItStale() {
        ValidationStateModel model = new ValidationStateModel();
        model.showReport(ValidationProfile.DEFAULT);

        assertFalse(model.staleForProfile(ValidationProfile.DEFAULT));
        assertTrue(model.staleForProfile(ValidationProfile.FRANCE_CTC));
    }

    @Test
    void aNewReportClearsTheOutdatedMarkAndRecordsItsProfile() {
        ValidationStateModel model = new ValidationStateModel();
        model.showReport(ValidationProfile.DEFAULT);
        model.markOutdated("XML changed");

        model.showReport(ValidationProfile.FRANCE_CTC);

        assertFalse(model.isOutdated());
        assertNull(model.outdatedReason());
        assertEquals(ValidationProfile.FRANCE_CTC, model.reportProfile());
    }

    @Test
    void aValidatorFailureReplacesTheReportInsteadOfKeepingIt() {
        ValidationStateModel model = new ValidationStateModel();
        model.showReport(ValidationProfile.DEFAULT);

        model.showCouldNotRun("The worker did not start.", "java.io.IOException: boom");

        assertEquals(State.COULD_NOT_RUN, model.state());
        assertFalse(model.hasReport());
        assertFalse(model.markOutdated("XML changed"));
        assertFalse(model.staleForProfile(ValidationProfile.FRANCE_CTC));
        assertEquals("The worker did not start.", model.couldNotRunSummary());
        assertEquals("java.io.IOException: boom", model.couldNotRunTechnical());
    }

    @Test
    void aFailureWithoutACauseStillSaysSomething() {
        ValidationStateModel model = new ValidationStateModel();
        model.showCouldNotRun(" ", null);

        assertFalse(model.couldNotRunSummary().isBlank());
        assertEquals("", model.couldNotRunTechnical());
    }

    @Test
    void notRunClearsEveryOtherState() {
        ValidationStateModel model = new ValidationStateModel();
        model.showCouldNotRun("failed", "details");

        model.showNotRun();

        assertEquals(State.NOT_RUN, model.state());
        assertEquals("", model.couldNotRunSummary());
    }
}
