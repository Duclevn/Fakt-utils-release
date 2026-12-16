package com.facturxutils.desktop;

import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationReport;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * What a finding is about, read from its location and from the validator's own test: the element's
 * path for a breadcrumb, the attribute when the faulty part is one ({@code @schemeID}), and the
 * business term of the element. Presentation only; the finding itself is never changed.
 */
record FindingTarget(List<String> crumbs, String attribute, Optional<BtPathTable.Term> term) {
    private static final Pattern PREDICATE = Pattern.compile("\\[[^\\]]*\\]");
    private static final Pattern ATTRIBUTE = Pattern.compile("@([A-Za-z_][\\w.-]*)");
    /** How many steps of the path the breadcrumb keeps (the attribute is one more). */
    private static final int CRUMB_STEPS = 2;
    static final String SEPARATOR = " › ";

    static final FindingTarget NONE = new FindingTarget(List.of(), "", Optional.empty());

    /** "BT-34 Seller electronic address", or an empty string when the element has no term. */
    String termLabel() {
        return term.map(value -> value.name() == null || value.name().isBlank()
            ? value.id() : value.id() + " " + value.name()).orElse("");
    }

    /** "@schemeID", or an empty string when the finding is about the element itself. */
    String attributeLabel() {
        return attribute.isEmpty() ? "" : "@" + attribute;
    }

    /** The breadcrumb as one line: {@code cac:Party › cbc:EndpointID › @schemeID}. */
    String breadcrumb() {
        List<String> all = new ArrayList<>(crumbs);
        if (!attribute.isEmpty()) {
            all.add("@" + attribute);
        }
        return String.join(SEPARATOR, all);
    }

    /**
     * The target of a finding whose location is an XPath. A finding with any other location (a PDF
     * object, a file name) is about no element, so it has no crumbs, no attribute and no term.
     */
    static FindingTarget of(ValidationIssue issue, ValidationReport report) {
        String location = issue.location();
        if (!XmlLocationFinder.isXPath(location)) {
            return NONE;
        }
        List<String> names = new ArrayList<>();
        List<String> display = new ArrayList<>();
        String attribute = "";
        for (String step : PREDICATE.matcher(location.strip()).replaceAll("").split("/")) {
            if (step.isBlank()) {
                continue;
            }
            if (step.startsWith("@")) {
                attribute = step.substring(1);
                continue;
            }
            int colon = step.indexOf(':');
            names.add(colon >= 0 ? step.substring(colon + 1) : step);
            display.add(step.startsWith("*:") ? step.substring(2) : step.startsWith(":") ? step.substring(1) : step);
        }
        if (names.isEmpty()) {
            return NONE;
        }
        if (attribute.isEmpty()) {
            attribute = attributeOf(issue, report);
        }
        List<String> crumbs = List.copyOf(display.subList(Math.max(0, display.size() - CRUMB_STEPS), display.size()));
        return new FindingTarget(crumbs, attribute, BtPathTable.bundled().termAtPath(names));
    }

    /**
     * The one attribute the validator's test looks at ({@code @schemeID} in a code-list check), or none
     * when the test names no attribute or several.
     */
    private static String attributeOf(ValidationIssue issue, ValidationReport report) {
        if (report == null) {
            return "";
        }
        ValidationIssueDetails details = report.detailsFor(issue);
        if (details == null || details.test() == null) {
            return "";
        }
        Set<String> found = new LinkedHashSet<>();
        Matcher matcher = ATTRIBUTE.matcher(details.test());
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found.size() == 1 ? found.iterator().next() : "";
    }
}
