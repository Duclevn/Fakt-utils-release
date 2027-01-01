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

    /** The national formats by the start of their namespace, which names the version too. */
    private static final Map<String, String> NAMESPACE_FAMILIES = Map.of(
        "http://www.ebinterface.at/schema/", "eb",
        "http://crd.gov.pl/wzor/", "fa",
        "http://ivaservizi.agenziaentrate.gov.it/docs/xsd/fatture/", "p");

    private ValidationLocation() {
    }

    public static String normalize(String location) {
        if (location == null || location.isBlank()) {
            return location == null ? "" : location;
        }

        Matcher matcher = NAMESPACE_STEP.matcher(location);
        StringBuffer normalized = new StringBuffer();
        while (matcher.find()) {
            String prefix = prefix(matcher.group(3));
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

    private static String prefix(String namespace) {
        String known = NAMESPACE_PREFIXES.get(namespace);
        return known != null ? known : NAMESPACE_FAMILIES.entrySet().stream()
            .filter(family -> namespace.startsWith(family.getKey())).map(Map.Entry::getValue).findFirst().orElse(null);
    }
}
