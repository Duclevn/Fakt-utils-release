package com.facturxutils.core;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Formats validator-generated XML locations into readable namespace-prefixed XPaths. */
public final class ValidationLocation {
    private static final Pattern NAMESPACE_STEP = Pattern.compile(
        "/\\*:([A-Za-z_][A-Za-z0-9_.-]*)\\[namespace-uri\\(\\)\\s*=\\s*(['\"])(.*?)\\2\\]");
    private static final Map<String, String> NAMESPACE_PREFIXES = Map.of(
        "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100", "rsm",
        "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100", "ram",
        "urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100", "udt",
        "urn:un:unece:uncefact:data:standard:QualifiedDataType:100", "qdt",
        "urn:oasis:names:specification:ubl:schema:xsd:Invoice-2", "ubl",
        "urn:oasis:names:specification:ubl:schema:xsd:CreditNote-2", "ubl",
        "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2", "cac",
        "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2", "cbc");

    /** ebInterface has a namespace for each version. */
    private static final String EBINTERFACE = "http://www.ebinterface.at/schema/";

    private ValidationLocation() {
    }

    public static String normalize(String location) {
        if (location == null || location.isBlank()) {
            return location == null ? "" : location;
        }

        Matcher matcher = NAMESPACE_STEP.matcher(location);
        StringBuffer normalized = new StringBuffer();
        while (matcher.find()) {
            String prefix = matcher.group(3).startsWith(EBINTERFACE) ? "eb" : NAMESPACE_PREFIXES.get(matcher.group(3));
            if (prefix == null) {
                continue;
            }
            matcher.appendReplacement(
                normalized,
                Matcher.quoteReplacement("/" + prefix + ":" + matcher.group(1)));
        }
        matcher.appendTail(normalized);
        return normalized.toString();
    }
}
