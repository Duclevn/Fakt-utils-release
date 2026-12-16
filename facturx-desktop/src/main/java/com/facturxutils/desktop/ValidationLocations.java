package com.facturxutils.desktop;

import com.facturxutils.core.ValidationIssue;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Where the findings of one explicit validation run sit in the XML that was
 * validated. It holds the text as it was when the run started, so its lines
 * stay those of the run even after the editor changes. Lines are found on first
 * use and cached. The element index, the line starts and the element tree that missing-element
 * checks need are each built once for the whole run, so a run with thousands of findings on a
 * large file costs a few passes over the text rather than one per finding.
 */
final class ValidationLocations {
    private final String xml;
    private final MissingElementFinder.Source source;
    private final Map<ValidationIssue, Integer> lines = new IdentityHashMap<>();
    private final Map<ValidationIssue, Optional<MissingElementFinder.Missing>> missing = new IdentityHashMap<>();
    /** The elements of the text, indexed on first use. */
    private XmlLocationFinder.Index elements;

    ValidationLocations(String xml) {
        this.xml = xml == null ? "" : xml;
        this.source = new MissingElementFinder.Source(this.xml);
    }

    /**
     * The 1-based line of the finding's element in the validated XML, or 0 when it cannot be located.
     * For a finding about a missing element it is the line before which the element would go.
     */
    synchronized int line(ValidationIssue issue) {
        if (issue == null) {
            return 0;
        }
        Optional<MissingElementFinder.Missing> absent = missing(issue);
        if (absent.isPresent()) {
            return absent.get().lineBefore();
        }
        return lines.computeIfAbsent(issue, this::locate);
    }

    /** The element the finding says is missing, with the place it would go; empty for any other finding. */
    synchronized Optional<MissingElementFinder.Missing> missing(ValidationIssue issue) {
        if (issue == null) {
            return Optional.empty();
        }
        return missing.computeIfAbsent(issue,
            key -> MissingElementFinder.find(source, BtPathTable.bundled(), key));
    }

    /** The validated text, as it was when the run started. */
    String xml() {
        return xml;
    }

    private int locate(ValidationIssue issue) {
        String location = issue.location();
        if (!XmlLocationFinder.isXPath(location)) {
            return 0;
        }
        if (elements == null) {
            elements = XmlLocationFinder.Index.of(xml);
        }
        Optional<XmlLocationFinder.Match> match = elements.locate(location);
        return match.map(found -> source.lines().lineAt(found.start())).orElse(0);
    }

    /** The 1-based line holding a character offset. */
    static int lineAt(String text, int offset) {
        int end = Math.max(0, Math.min(offset, text.length()));
        int line = 1;
        for (int index = 0; index < end; index++) {
            if (text.charAt(index) == '\n') {
                line++;
            }
        }
        return line;
    }
}
