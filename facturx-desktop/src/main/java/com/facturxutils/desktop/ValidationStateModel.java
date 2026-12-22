package com.facturxutils.desktop;

import com.facturxutils.core.ValidationProfile;

/**
 * What the Validation screen is currently telling the user. It is always in
 * exactly one state, and a displayed report can additionally be marked out of
 * date. Kept free of JavaFX types so the transitions can be tested directly.
 */
final class ValidationStateModel {
    enum State { NOT_RUN, RESULT, COULD_NOT_RUN }

    private State state = State.NOT_RUN;
    private ValidationProfile reportProfile = ValidationProfile.DEFAULT;
    private String outdatedReason;
    private String couldNotRunSummary = "";
    private String couldNotRunTechnical = "";

    State state() {
        return state;
    }

    boolean hasReport() {
        return state == State.RESULT;
    }

    boolean isOutdated() {
        return state == State.RESULT && outdatedReason != null;
    }

    String outdatedReason() {
        return outdatedReason;
    }

    ValidationProfile reportProfile() {
        return reportProfile;
    }

    String couldNotRunSummary() {
        return couldNotRunSummary;
    }

    String couldNotRunTechnical() {
        return couldNotRunTechnical;
    }

    /** A fresh report produced with {@code profile}; clears any stale or failure state. */
    void showReport(ValidationProfile profile) {
        state = State.RESULT;
        reportProfile = profile == null ? ValidationProfile.DEFAULT : profile;
        outdatedReason = null;
        couldNotRunSummary = "";
        couldNotRunTechnical = "";
    }

    void showNotRun() {
        state = State.NOT_RUN;
        outdatedReason = null;
        couldNotRunSummary = "";
        couldNotRunTechnical = "";
    }

    /** The validator failed to execute: there is no verdict, and no report to fall back on. */
    void showCouldNotRun(String summary, String technical) {
        state = State.COULD_NOT_RUN;
        outdatedReason = null;
        couldNotRunSummary = summary == null || summary.isBlank()
            ? Messages.text("the.validator.stopped.unexpectedly") : summary;
        couldNotRunTechnical = technical == null ? "" : technical;
    }

    /** Marks a displayed report stale; the first reason wins until the next run. Returns whether it changed. */
    boolean markOutdated(String reason) {
        if (state != State.RESULT || outdatedReason != null) {
            return false;
        }
        outdatedReason = reason == null || reason.isBlank() ? Messages.text("the.invoice.changed") : reason;
        return true;
    }

    /** Whether switching to {@code selected} makes the displayed report stale. */
    boolean staleForProfile(ValidationProfile selected) {
        return state == State.RESULT && selected != reportProfile;
    }
}
