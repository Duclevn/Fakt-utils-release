package com.facturxutils.core;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * The rule set a validation ran (under France CTC, the France CTC rule set) and the versions of it that phive registers,
 * newest first, as the report's informational {@value #CODE} finding states them. A caller can
 * validate again with one of those versions (see the {@code ruleSetVersion} parameter of
 * {@link FacturxService#validateXml(byte[], String, ValidationProfile, String)}).
 *
 * @param ruleSet the rule set's group and artifact, for example {@code eu.cen.en16931:cii}
 * @param usedVersion the version the validation ran
 * @param versions every registered version, newest first; never empty
 * @param names the rule set's name for each of those versions, in the same order, as phive gives it
 *     (for example {@code EN 16931 CII 1.3.17}); a version phive names nothing is named by its VESID
 * @param defaultVersion the version a validation without a chosen version runs for this document. It is
 *     the newest registered version, except for a rule set whose newest release is not yet in force (a
 *     Peppol BIS release before its validity date): the detected, in-force version is then the default.
 *     A value that is not one of {@code versions} counts as the newest.
 */
public record RuleSetVersions(String ruleSet, String usedVersion, List<String> versions, List<String> names,
    String defaultVersion) {
    /** Code of the informational finding that carries the rule set and its versions. */
    public static final String CODE = "RULE-SET-VERSIONS";
    /** Code of the fatal finding of a requested version the rule set does not register. */
    public static final String UNAVAILABLE_CODE = "RULE-SET-VERSION-UNAVAILABLE";
    private static final String VERSIONS_LEAD = "Registered versions, newest first: ";
    private static final String DEFAULT_LEAD = "Default version: ";
    private static final String SEPARATOR = "; ";
    private static final String NAMED = " = ";

    /** The versions of a rule set whose default is its newest registered version. */
    public RuleSetVersions(String ruleSet, String usedVersion, List<String> versions, List<String> names) {
        this(ruleSet, usedVersion, versions, names, null);
    }

    public RuleSetVersions {
        ruleSet = Objects.requireNonNull(ruleSet, "ruleSet");
        usedVersion = Objects.requireNonNull(usedVersion, "usedVersion");
        versions = List.copyOf(versions);
        if (versions.isEmpty()) {
            throw new IllegalArgumentException("versions must not be empty");
        }
        if (defaultVersion == null || !versions.contains(defaultVersion)) {
            defaultVersion = versions.getFirst();
        }
        List<String> named = new ArrayList<>(versions.size());
        for (int index = 0; index < versions.size(); index++) {
            String name = names != null && index < names.size() ? names.get(index) : null;
            named.add(name == null || name.isBlank() || name.contains(SEPARATOR.strip())
                ? ruleSet + ":" + versions.get(index) : name.strip());
        }
        names = List.copyOf(named);
    }

    /** The rule set's name for one of its versions, for example {@code EN 16931 CII 1.3.17}. */
    public String nameOf(String version) {
        int index = versions.indexOf(version);
        return index < 0 ? ruleSet + ":" + version : names.get(index);
    }

    /** The name of the version the validation ran. */
    public String usedName() {
        return nameOf(usedVersion);
    }

    /** The newest registered version (a validation without a chosen version runs {@link #defaultVersion()}). */
    public String latestVersion() {
        return versions.getFirst();
    }

    /** True when the validation ran the newest registered version. */
    public boolean latestUsed() {
        return latestVersion().equals(usedVersion);
    }

    /** True when the validation ran the version it runs without a chosen version. */
    public boolean defaultUsed() {
        return defaultVersion.equals(usedVersion);
    }

    /** True when a chosen version is older than the default one. */
    public boolean olderThanDefault() {
        return versions.indexOf(usedVersion) > versions.indexOf(defaultVersion);
    }

    /** The VESID the validation ran, {@code group:artifact:version}. */
    public String usedVesId() {
        return ruleSet + ":" + usedVersion;
    }

    /** The rule set and versions a report states, or empty when it states none (a failed run). */
    public static Optional<RuleSetVersions> of(ValidationReport report) {
        if (report == null) {
            return Optional.empty();
        }
        for (ValidationIssue issue : report.issues()) {
            if (issue.severity() == Severity.INFO && CODE.equals(issue.code())) {
                return parse(issue.artefact(), issue.message());
            }
        }
        return Optional.empty();
    }

    private static Optional<RuleSetVersions> parse(String vesId, String message) {
        String id = vesId == null ? "" : vesId.strip();
        int first = id.indexOf(':');
        int second = first < 0 ? -1 : id.indexOf(':', first + 1);
        int lead = message == null ? -1 : message.indexOf(VERSIONS_LEAD);
        if (second < 0 || second == id.length() - 1 || lead < 0) {
            return Optional.empty();
        }
        List<String> versions = new ArrayList<>();
        List<String> names = new ArrayList<>();
        String list = message.strip();
        list = list.substring(lead + VERSIONS_LEAD.length(), list.endsWith(".") ? list.length() - 1 : list.length());
        for (String entry : list.split(SEPARATOR)) {
            int named = entry.indexOf(NAMED);
            String version = (named < 0 ? entry : entry.substring(0, named)).strip();
            if (!version.isEmpty()) {
                versions.add(version);
                names.add(named < 0 ? "" : entry.substring(named + NAMED.length()).strip());
            }
        }
        String used = id.substring(second + 1);
        if (versions.isEmpty() || !versions.contains(used)) {
            return Optional.empty();
        }
        String defaultVersion = null;
        int defaultLead = message.indexOf(DEFAULT_LEAD);
        if (defaultLead >= 0 && defaultLead < lead) {
            // "Default version: 2026.5. Registered versions, ...": the version ends before ". " and the list.
            defaultVersion = message.substring(defaultLead + DEFAULT_LEAD.length(), lead).strip();
            if (defaultVersion.endsWith(".")) {
                defaultVersion = defaultVersion.substring(0, defaultVersion.length() - 1);
            }
        }
        return Optional.of(new RuleSetVersions(id.substring(0, second), used, versions, names, defaultVersion));
    }

    /** Adds the {@value #CODE} finding for these versions to the report. */
    void addTo(ValidationReport report, String systemId) {
        StringBuilder message = new StringBuilder("Validated with ").append(usedName())
            .append(" (").append(usedVesId()).append(')')
            .append(defaultUsed()
                ? (latestUsed() ? "" : ", the version in force for this document; " + nameOf(latestVersion())
                    + " is registered but is not the default")
                : ", chosen instead of the default, " + nameOf(defaultVersion))
            .append(". ").append(DEFAULT_LEAD).append(defaultVersion).append(". ").append(VERSIONS_LEAD);
        for (int index = 0; index < versions.size(); index++) {
            message.append(index > 0 ? SEPARATOR : "").append(versions.get(index)).append(NAMED).append(names.get(index));
        }
        report.add(Severity.INFO, ValidationLayer.PHIVE, CODE, message.append('.').toString(), systemId, usedVesId());
    }
}
