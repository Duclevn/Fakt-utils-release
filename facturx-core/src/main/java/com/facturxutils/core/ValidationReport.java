package com.facturxutils.core;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public final class ValidationReport {
    private final List<ValidationIssue> issues = new ArrayList<>();
    private final Map<ValidationIssue, ValidationIssueDetails> detailsByIssue = new IdentityHashMap<>();
    private final Map<ValidationIssue, String> guidanceByIssue = new IdentityHashMap<>();

    public ValidationReport() {
    }

    public ValidationReport(List<ValidationIssue> issues) {
        this.issues.addAll(Objects.requireNonNull(issues, "issues"));
    }

    public synchronized void add(Severity severity, ValidationLayer layer, String code, String message) {
        add(severity, layer, code, message, "");
    }

    public synchronized void add(Severity severity, ValidationLayer layer, String code, String message, String location) {
        add(severity, layer, code, message, location, "");
    }

    public synchronized void add(
        Severity severity,
        ValidationLayer layer,
        String code,
        String message,
        String location,
        String artefact) {

        add(severity, layer, code, message, location, artefact, ValidationIssueDetails.EMPTY);
    }

    public synchronized void add(
        Severity severity,
        ValidationLayer layer,
        String code,
        String message,
        String location,
        String artefact,
        ValidationIssueDetails details) {

        add(severity, layer, code, message, location, artefact, details, "");
    }

    public synchronized void add(
        Severity severity,
        ValidationLayer layer,
        String code,
        String message,
        String location,
        String artefact,
        ValidationIssueDetails details,
        String guidance) {

        ValidationIssue issue = new ValidationIssue(
            severity,
            layer,
            code,
            message,
            location == null ? "" : location,
            artefact == null ? "" : artefact);
        issues.add(issue);
        ValidationIssueDetails safeDetails = details == null ? ValidationIssueDetails.EMPTY : details;
        if (!safeDetails.isEmpty()) {
            detailsByIssue.put(issue, safeDetails);
        }
        if (guidance != null && !guidance.isBlank()) {
            guidanceByIssue.put(issue, guidance);
        }
    }

    public void addAll(ValidationReport other) {
        ValidationReport source = Objects.requireNonNull(other, "other");
        List<ValidationIssue> additions = source.issues();
        Map<ValidationIssue, ValidationIssueDetails> detailAdditions = new IdentityHashMap<>();
        Map<ValidationIssue, String> guidanceAdditions = new IdentityHashMap<>();
        for (ValidationIssue issue : additions) {
            ValidationIssueDetails details = source.detailsFor(issue);
            if (!details.isEmpty()) {
                detailAdditions.put(issue, details);
            }
            String guidance = source.guidanceFor(issue);
            if (!guidance.isBlank()) {
                guidanceAdditions.put(issue, guidance);
            }
        }
        synchronized (this) {
            issues.addAll(additions);
            detailsByIssue.putAll(detailAdditions);
            guidanceByIssue.putAll(guidanceAdditions);
        }
    }

    public synchronized List<ValidationIssue> issues() {
        return List.copyOf(issues);
    }

    public synchronized ValidationIssueDetails detailsFor(ValidationIssue issue) {
        if (issue == null) {
            return ValidationIssueDetails.EMPTY;
        }
        return detailsByIssue.getOrDefault(issue, ValidationIssueDetails.EMPTY);
    }

    public synchronized String guidanceFor(ValidationIssue issue) {
        if (issue == null) {
            return "";
        }
        return guidanceByIssue.getOrDefault(issue, "");
    }

    /**
     * Returns whether the report contains any finding that should block the
     * operation. Kept under its historical name for source compatibility.
     */
    public synchronized boolean hasFatalErrors() {
        return issues.stream().anyMatch(ValidationIssue::blocking);
    }

    public synchronized boolean hasBlockingErrors() {
        return issues.stream().anyMatch(ValidationIssue::blocking);
    }

    public synchronized long fatalCount() {
        return issues.stream().filter(ValidationIssue::fatal).count();
    }

    public synchronized long errorCount() {
        return issues.stream().filter(ValidationIssue::error).count();
    }

    public synchronized long blockingCount() {
        return issues.stream().filter(ValidationIssue::blocking).count();
    }

    public synchronized long warningCount() {
        return issues.stream().filter(ValidationIssue::warning).count();
    }

    public synchronized String summary() {
        return fatalCount() + " fatal errors, " + errorCount() + " errors, " + warningCount() + " warnings";
    }
}
