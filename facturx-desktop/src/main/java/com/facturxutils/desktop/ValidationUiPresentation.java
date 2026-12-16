package com.facturxutils.desktop;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

/**
 * User-facing validation presentation rules for the desktop application.
 *
 * <p>The core report keeps {@link Severity#ERROR} and {@link Severity#FATAL}
 * distinct for callers that need the technical detail. The desktop groups both
 * severities into the single Error category while retaining the original report
 * and issue metadata.</p>
 */
final class ValidationUiPresentation {
    private ValidationUiPresentation() {
    }

    /**
     * Whether a finished validation run may take keyboard focus for the verdict.
     * Focus stays put when the window is in the background or the user has
     * already moved to another tab or control while the run was going.
     */
    static boolean shouldFocusVerdict(
        boolean windowFocused, boolean tabUnchanged, boolean focusUnchanged
    ) {
        return windowFocused && tabUnchanged && focusUnchanged;
    }

    static long blockingCount(ValidationReport report) {
        return report == null ? 0 : report.blockingCount();
    }

    static long warningCount(ValidationReport report) {
        return report == null ? 0 : report.warningCount();
    }

    /**
     * The rule set's name as the desktop shows it. The core's Default rules (those of the
     * detected syntax and profile) read "Auto" on screen; core, CLI and saved values are
     * unchanged. A null profile is the default one.
     */
    static String displayLabel(ValidationProfile profile) {
        ValidationProfile shown = profile == null ? ValidationProfile.DEFAULT : profile;
        return shown == ValidationProfile.DEFAULT ? "Auto" : shown.label();
    }

    static String severityLabel(Severity severity) {
        return switch (severity) {
            case ERROR, FATAL -> "Error";
            case WARNING -> "Warning";
            case OK, INFO -> "Info";
        };
    }

    static String summary(ValidationReport report) {
        return countLabel(blockingCount(report), "error")
            + ", " + countLabel(warningCount(report), "warning");
    }

    static String roleLabel(String role) {
        if (role == null || role.isBlank()) {
            return role == null ? "" : role;
        }
        // Phive/Schematron adapters may expose FATAL_ERROR as a technical role.
        // Keep the raw role in ValidationIssueDetails, but avoid leaking the
        // core severity taxonomy into the desktop's user-facing Error category.
        return role.replaceAll("(?i)\\bfatal(?:[_ -]?error)?\\b", "ERROR");
    }

    enum ValidationSet {
        INPUT_XML("Input & XML structure"),
        PROFILE("Invoice profile detection"),
        INVOICE_RULES("Invoice profile rules"),
        FRANCE_CTC("FR CTC"),
        PDF_CONTAINER("Factur-X PDF container"),
        SAVE("Save operation");

        private final String label;

        ValidationSet(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }
    }

    static ValidationSet validationSet(ValidationIssue issue) {
        return switch (issue.layer()) {
            case INPUT, XML -> ValidationSet.INPUT_XML;
            case DDD -> ValidationSet.PROFILE;
            case PHIVE -> ValidationSet.INVOICE_RULES;
            case FR_CTC, FR_RFE_XSD, FR_RFE_PROFILE, FR_RFE,
                FR_RFE_EXTENDED, FR_RFE_WARNING -> ValidationSet.FRANCE_CTC;
            case KALTBLUT, MUSTANG -> ValidationSet.PDF_CONTAINER;
            case SAVE -> ValidationSet.SAVE;
        };
    }

    static int severityOrder(Severity severity) {
        return switch (severity) {
            case FATAL, ERROR -> 0;
            case WARNING -> 1;
            case INFO, OK -> 2;
        };
    }

    /**
     * Blocking findings first, then warnings; within a severity the validation
     * sets keep their declared order. {@code List.sort} is stable,
     * so the validator's own order is kept for ties. The first row is therefore
     * the first blocking issue whenever the verdict is an error.
     */
    static final Comparator<ValidationIssue> ACTIONABLE_ORDER = Comparator
        .comparingInt((ValidationIssue issue) -> severityOrder(issue.severity()))
        .thenComparingInt(issue -> validationSet(issue).ordinal());

    static List<ValidationIssue> actionableIssues(List<ValidationIssue> issues) {
        return issues.stream()
            .filter(issue -> issue.blocking() || issue.warning())
            .sorted(ACTIONABLE_ORDER)
            .toList();
    }

    /** A null validation set includes findings from every set. */
    static List<ValidationIssue> filter(List<ValidationIssue> issues, ValidationSet set) {
        return issues.stream()
            .filter(issue -> set == null || validationSet(issue) == set)
            .toList();
    }

    /** Outcome of one validation set that reported at least one finding. */
    record SetOutcome(ValidationSet set, long errors, long warnings, boolean rulesNotRun) {
        String statusLabel() {
            if (errors > 0) {
                return "failed (" + countLabel(errors, "error")
                    + (warnings > 0 ? ", " + countLabel(warnings, "warning") : "")
                    + (rulesNotRun ? ", rules not run" : "") + ")";
            }
            if (rulesNotRun) {
                return "rules not run";
            }
            if (warnings > 0) {
                return "passed with " + countLabel(warnings, "warning");
            }
            return "passed";
        }
    }

    /**
     * Pass/fail per validation set. The core report does not record which
     * layers executed, so only sets that contributed at least one finding
     * (including informational ones) can be listed truthfully.
     */
    static List<SetOutcome> setOutcomes(ValidationReport report) {
        Map<ValidationSet, long[]> counts = new EnumMap<>(ValidationSet.class);
        if (report != null) {
            for (ValidationIssue issue : report.issues()) {
                long[] count = counts.computeIfAbsent(validationSet(issue), ignored -> new long[3]);
                if (issue.blocking()) {
                    count[0]++;
                } else if (issue.warning()) {
                    count[1]++;
                } else if (ValidationIssue.RULES_NOT_RUN_CODE.equals(issue.code())) {
                    count[2]++;
                }
            }
        }
        List<SetOutcome> outcomes = new ArrayList<>();
        counts.forEach((set, count) -> outcomes.add(new SetOutcome(set, count[0], count[1], count[2] > 0)));
        return outcomes;
    }

    /** What the report says about business rules that XSD errors kept from running, or an empty text. */
    static String rulesNotRunNote(ValidationReport report) {
        return report == null ? "" : report.issues().stream()
            .filter(issue -> ValidationIssue.RULES_NOT_RUN_CODE.equals(issue.code()))
            .map(ValidationIssue::message)
            .findFirst()
            .orElse("");
    }

    /** What a run checked, set by set: the validation drawer line's tooltip and the empty result. */
    static String runSummary(ValidationProfile profile, ValidationReport report) {
        String profileLabel = displayLabel(profile);
        List<SetOutcome> outcomes = setOutcomes(report);
        if (outcomes.isEmpty()) {
            return "Rule set: " + profileLabel + ". No validation set reported findings";
        }
        StringBuilder line = new StringBuilder("Rule set: ").append(profileLabel).append(". Ran ");
        for (int index = 0; index < outcomes.size(); index++) {
            SetOutcome outcome = outcomes.get(index);
            line.append(index == 0 ? "" : "; ")
                .append(outcome.set().label()).append(": ").append(outcome.statusLabel());
        }
        return line.toString();
    }

    /** Error and warning counts per validation set, one set per line, for confirmation dialogs. */
    static String perSetCounts(ValidationReport report) {
        List<String> parts = new ArrayList<>();
        for (SetOutcome outcome : setOutcomes(report)) {
            if (outcome.errors() == 0 && outcome.warnings() == 0) {
                continue;
            }
            String counts = outcome.errors() > 0
                ? countLabel(outcome.errors(), "error")
                    + (outcome.warnings() > 0 ? ", " + countLabel(outcome.warnings(), "warning") : "")
                : countLabel(outcome.warnings(), "warning");
            parts.add(outcome.set().label() + ": " + counts);
        }
        return String.join(System.lineSeparator(), parts);
    }

    static String severityStyle(Severity severity) {
        return switch (severity) {
            case ERROR, FATAL -> "severity-fatal";
            case WARNING -> "severity-warning";
            case OK, INFO -> "severity-info";
        };
    }

    static String countLabel(long count, String singular) {
        return count + " " + singular + (count == 1 ? "" : "s");
    }

    /**
     * The finding's message without a leading "[rule]-" or "[rule]" that only
     * repeats the rule ID shown beside it (EN 16931 and Peppol Schematron
     * messages start that way). Copied findings and reports keep the message
     * as the validator wrote it.
     */
    static String displayMessage(ValidationIssue issue) {
        String message = issue.message() == null ? "" : issue.message();
        String code = issue.code();
        if (code == null || code.isBlank()) {
            return message;
        }
        String prefix = "[" + code.strip() + "]";
        if (!message.startsWith(prefix)) {
            return message;
        }
        String rest = message.substring(prefix.length()).stripLeading();
        if (rest.startsWith("-")) {
            rest = rest.substring(1).stripLeading();
        }
        return rest.isEmpty() ? message : rest;
    }

    private static final java.util.regex.Pattern RULE_PREFIX = java.util.regex.Pattern.compile(
        "^([A-Za-z][\\w-]*(?:[/_][\\w-]+)*)\\s*:\\s+(?=\\S)");

    /**
     * The message as one tidy line of prose for a list row and the detail pane: the validator's line
     * breaks and indentation collapse into single spaces, and a leading prefix that only repeats
     * the rule ID ("BR-FR-13/BT-34 :") is dropped. Copied findings keep the original text.
     */
    static String cleanMessage(ValidationIssue issue) {
        String message = displayMessage(issue).replaceAll("\\s+", " ").strip();
        String code = issue.code();
        if (code == null || code.isBlank()) {
            return message;
        }
        java.util.regex.Matcher matcher = RULE_PREFIX.matcher(message);
        if (matcher.find()) {
            String prefix = normalizeRuleId(matcher.group(1));
            String id = normalizeRuleId(code);
            if (prefix.equals(id) || id.startsWith(prefix + "_") || prefix.startsWith(id + "_")) {
                String rest = message.substring(matcher.end());
                return rest.isEmpty() ? message : rest;
            }
        }
        return message;
    }

    /**
     * The last two steps of an XPath without namespace prefixes or positions, for the Element box:
     * {@code /rsm:Invoice[1]/ram:SellerTradeParty[1]/ram:Name[1]} becomes "SellerTradeParty / Name".
     * Anything that is not an XPath is returned as it is.
     */
    static String shortPath(String location) {
        if (location == null || location.isBlank()) {
            return "";
        }
        if (!XmlLocationFinder.isXPath(location)) {
            return location.strip();
        }
        List<String> steps = new ArrayList<>();
        for (String step : location.strip().replaceAll("\\[[^\\]]*\\]", "").split("/")) {
            if (!step.isBlank()) {
                int colon = step.indexOf(':');
                steps.add(colon >= 0 ? step.substring(colon + 1) : step);
            }
        }
        if (steps.isEmpty()) {
            return location.strip();
        }
        return String.join(" / ", steps.subList(Math.max(0, steps.size() - 2), steps.size()));
    }

    /** The findings of one validation set, as one group of the findings table. */
    record Group(ValidationSet set, List<ValidationIssue> issues) {
        long errors() {
            return issues.stream().filter(ValidationIssue::blocking).count();
        }

        long warnings() {
            return issues.stream().filter(ValidationIssue::warning).count();
        }

        /** "2 errors, 1 warning" for the group's header. */
        String counts() {
            long errors = errors();
            long warnings = warnings();
            if (errors > 0 && warnings > 0) {
                return countLabel(errors, "error") + ", " + countLabel(warnings, "warning");
            }
            return errors > 0 ? countLabel(errors, "error") : countLabel(warnings, "warning");
        }
    }

    /**
     * The findings grouped by validation set for a table with a header per set. A set with an error
     * comes before one with only warnings, then the sets keep their usual order; inside a group the
     * findings keep the order they came in (blocking first).
     */
    static List<Group> groupBySet(List<ValidationIssue> issues) {
        Map<ValidationSet, List<ValidationIssue>> bySet = new EnumMap<>(ValidationSet.class);
        for (ValidationIssue issue : issues) {
            bySet.computeIfAbsent(validationSet(issue), ignored -> new ArrayList<>()).add(issue);
        }
        List<Group> groups = new ArrayList<>();
        bySet.forEach((set, list) -> groups.add(new Group(set, List.copyOf(list))));
        groups.sort(Comparator
            .comparingInt((Group group) -> group.errors() > 0 ? 0 : 1)
            .thenComparingInt(group -> group.set().ordinal()));
        return groups;
    }

    /** Whether the findings come from more than one validation set. */
    static boolean severalSets(List<ValidationIssue> issues) {
        return issues.stream().map(ValidationUiPresentation::validationSet).distinct().count() > 1;
    }

    /**
     * The business term a finding is about ("BT-27 Seller name"), taken from its rule ID and message,
     * or an empty string when it names none.
     */
    static String termLabel(ValidationIssue issue) {
        BtPathTable table = BtPathTable.bundled();
        return table.termOf(issue.code(), issue.message())
            .flatMap(table::term)
            .map(term -> term.name() == null || term.name().isBlank() ? term.id() : term.id() + " " + term.name())
            .orElse("");
    }

    /**
     * The text a screen reader reads for a row of the findings table: the severity, rule and message,
     * then the element and the line when the finding has them.
     */
    static String rowAccessibleText(ValidationIssue issue, String element, boolean missing, int line) {
        StringBuilder text = new StringBuilder(severityLabel(issue.severity()))
            .append(", ").append(issue.code()).append(". ").append(cleanMessage(issue));
        if (element != null && !element.isBlank()) {
            text.append(". Element: ").append(element).append(missing ? " (missing)" : "");
        }
        if (line > 0) {
            text.append(". Line ").append(line);
        }
        return text.toString();
    }

    private static String normalizeRuleId(String id) {
        return id.strip().replaceAll("[/\\s]+", "_").toUpperCase(java.util.Locale.ROOT);
    }

    /**
     * Formats every supplied validation finding without the truncation used by
     * a normal Alert content label.  Kept package-visible so the desktop tests
     * can verify that rule IDs, locations, and validator details remain
     * available to users when a dialog contains multiple findings.
     */
    static String formatValidationDetails(ValidationReport report) {
        if (report == null) {
            return "No validation report was supplied.";
        }

        StringBuilder details = new StringBuilder("Summary: ").append(report.summary());
        for (ValidationIssue issue : report.issues()) {
            if (issue.severity() == Severity.OK) {
                continue;
            }
            details.append(System.lineSeparator()).append(System.lineSeparator());
            appendIssue(details, report, issue);
        }
        return details.toString();
    }

    /** Formats one finding with the same fields as {@link #formatValidationDetails}. */
    static String formatIssue(ValidationReport report, ValidationIssue issue) {
        StringBuilder details = new StringBuilder();
        appendIssue(details, report == null ? new ValidationReport() : report, issue);
        return details.toString();
    }

    private static void appendIssue(StringBuilder details, ValidationReport report, ValidationIssue issue) {
        details.append('[').append(severityLabel(issue.severity())).append("] ")
            .append(issue.validationLibLabel()).append(" / ").append(issue.code());
        appendValidationDetail(details, "Validation set", validationSet(issue).label());
        appendValidationDetail(details, "Description", issue.message());
        appendValidationDetail(details, "Element / context", issue.displayLocation());
        appendValidationDetail(details, "Raw location", issue.location());
        appendValidationDetail(details, "Rule artefact", issue.artefact());
        ValidationIssueDetails issueDetails = report.detailsFor(issue);
        appendValidationDetail(details, "Validator test", issueDetails.test());
        appendValidationDetail(details, "Source document", issueDetails.sourceLocation());
        appendValidationDetail(
            details,
            "Validator flag / role",
            roleLabel(issueDetails.role()));
        appendValidationDetail(details, "Expected / allowed values", report.guidanceFor(issue));
    }

    private static void appendValidationDetail(StringBuilder details, String label, String value) {
        if (value != null && !value.isBlank()) {
            details.append(System.lineSeparator()).append(label).append(": ").append(value);
        }
    }
}
