package com.facturxutils.desktop;

import com.facturxutils.core.ValidationProfile;
import com.facturxutils.desktop.ValidationStateModel.State;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Collectors;

/**
 * What the last explicit validation run says, in the words of the validation
 * drawer's line. It is a snapshot of the validation results: never a guess,
 * and never rounded up to "Passed".
 */
record ValidationVerdict(State state, boolean outdated, ValidationProfile profile,
    long errors, long warnings, String couldNotRunSummary, String outdatedReason, String ruleSetName,
    boolean rulesNotRun) {

    ValidationVerdict {
        ruleSetName = ruleSetName == null ? "" : ruleSetName;
    }

    ValidationVerdict(State state, boolean outdated, ValidationProfile profile,
        long errors, long warnings, String couldNotRunSummary, String outdatedReason, String ruleSetName) {
        this(state, outdated, profile, errors, warnings, couldNotRunSummary, outdatedReason, ruleSetName, false);
    }

    ValidationVerdict(State state, boolean outdated, ValidationProfile profile,
        long errors, long warnings, String couldNotRunSummary, String outdatedReason) {
        this(state, outdated, profile, errors, warnings, couldNotRunSummary, outdatedReason, "");
    }

    ValidationVerdict(State state, boolean outdated, ValidationProfile profile,
        long errors, long warnings, String couldNotRunSummary) {
        this(state, outdated, profile, errors, warnings, couldNotRunSummary, "");
    }

    /** The state before any run: nothing was validated. */
    static ValidationVerdict notRun() {
        return new ValidationVerdict(State.NOT_RUN, false, ValidationProfile.DEFAULT, 0, 0, "", "");
    }

    /** One of {@code passed}, {@code failed}, {@code warning}, {@code stale}, {@code neutral}; also a CSS suffix. */
    String tone() {
        return switch (state) {
            case NOT_RUN -> "neutral";
            case COULD_NOT_RUN -> "failed";
            case RESULT -> outdated ? "stale" : errors > 0 ? "failed" : warnings > 0 ? "warning" : "passed";
        };
    }

    /**
     * The short verdict: "Not validated yet", "Passed", "Failed · 3 errors", "Out of date". XSD errors keep
     * the business rules from running, so more errors can follow: "Failed · 1 error · rules not run".
     */
    String headline() {
        return switch (state) {
            case NOT_RUN -> Messages.text("not.validated.yet");
            case COULD_NOT_RUN -> Messages.text("validation.unavailable");
            case RESULT -> outdated ? Messages.text("outdated.label")
                : errors > 0 ? Messages.text("failed.format", count(errors, "error"), notRunNote())
                : warnings > 0 ? Messages.text("validation.passed.with", count(warnings, "warning"))
                : Messages.text("passed");
        };
    }

    record ResultPart(String text, String style) {}

    List<ResultPart> resultParts() {
        if (state != State.RESULT || outdated) {
            return List.of(new ResultPart(headline(), "plain"));
        }
        var parts = new ArrayList<ResultPart>();
        parts.add(new ResultPart(Messages.text("validation.results"), "caption"));
        if (errors > 0) {
            parts.add(new ResultPart(count(errors, "error"), "errors"));
        } else if (warnings == 0) {
            parts.add(new ResultPart(Messages.text("result.pass"), "passed"));
        }
        if (warnings > 0) {
            parts.add(new ResultPart(errors > 0 ? ", " : Messages.text("passed.with"), "plain"));
            parts.add(new ResultPart(count(warnings, "warning"), "warnings"));
        }
        if (errors > 0 && rulesNotRun) {
            parts.add(new ResultPart(Messages.text("rules.skipped.note"), "plain"));
        }
        return parts;
    }

    String resultText() {
        return resultParts().stream().map(ResultPart::text).collect(Collectors.joining());
    }

    /**
     * What the drawer's line shows beside the verdict: the rule set of a finished run; for an out-of-date
     * result, what the run had said ("Was: Failed, 1 error") followed by its rule set. A run names the rules
     * it used ("Auto · EN 16931 CII 1.3.17"), and an older version than the newest says so.
     */
    String meta() {
        if (state != State.RESULT) {
            return "";
        }
        String ruleSet = ValidationUiPresentation.displayLabel(profile)
            + (ruleSetName.isEmpty() ? "" : " · " + ruleSetName);
        return outdated ? staleNote() + " · " + ruleSet : ruleSet;
    }

    /** What an out-of-date result had said ("Was: Failed, 1 error"), or empty: the line beside a list that names the rules. */
    String staleNote() {
        return state == State.RESULT && outdated ? Messages.text("was.format", was()) : "";
    }

    /** The result an out-of-date report had: "Failed, 1 error", "Passed with 2 warnings" or "Passed". */
    private String was() {
        return errors > 0 ? Messages.text("validation.failed.count", count(errors, "error"))
            : warnings > 0 ? Messages.text("validation.passed.with", count(warnings, "warning"))
            : Messages.text("passed");
    }

    private String notRunNote() {
        return rulesNotRun ? Messages.text("rules.skipped.suffix") : "";
    }

    /** Why the displayed result is out of date ("XML changed"), or empty. */
    String reasonNote() {
        return outdated && outdatedReason != null ? outdatedReason : "";
    }

    private static String count(long count, String singular) {
        return Messages.text(singular.equals("error") ? "count.errors" : "count.warnings", count);
    }
}
