package com.facturxutils.desktop;

import com.facturxutils.core.PeppolDiscoveryDetails;
import com.facturxutils.core.PeppolEndpointDetails;
import com.facturxutils.core.PeppolSmpCertificate;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure presentation shaping for the document capabilities shown by the desktop Peppol lookup.
 */
final class PeppolDocumentPresentation {
    private static final String NAME_SEPARATOR = " — ";

    private PeppolDocumentPresentation() {
    }

    static String localizedName(String formatted) {
        String syntax = splitName(formatted).main();
        String key = switch (syntax) {
            case "Other document" -> "document.other";
            case "UBL Invoice" -> "document.ubl.invoice";
            case "UBL Credit Note" -> "document.ubl.credit.note";
            case "CII Invoice" -> "document.cii.invoice";
            case "Cross-domain acknowledgement" -> "document.cross.domain.ack";
            default -> null;
        };
        return key == null ? formatted : Messages.text(key) + formatted.substring(syntax.length());
    }

    static List<DocumentGroup> group(PeppolDiscoveryDetails details) {
        if (details == null) {
            return List.of();
        }

        Map<String, List<PeppolEndpointDetails>> grouped = new LinkedHashMap<>();
        for (String documentType : details.documentTypes()) {
            addDocumentType(grouped, documentType);
        }
        for (PeppolEndpointDetails endpoint : details.billingEndpoints()) {
            if (endpoint == null || endpoint.documentType().isBlank()) {
                continue;
            }
            grouped.computeIfAbsent(endpoint.documentType(), ignored -> new ArrayList<>()).add(endpoint);
        }

        return grouped.entrySet().stream()
            .map(entry -> new DocumentGroup(entry.getKey(), entry.getValue()))
            .toList();
    }

    static IdentifierParts splitIdentifier(String identifier) {
        String value = identifier == null ? "" : identifier;
        int separator = value.indexOf("::");
        if (separator <= 0) {
            return new IdentifierParts("", value);
        }
        return new IdentifierParts(value.substring(0, separator), value.substring(separator + 2));
    }

    /**
     * Selects the endpoint that is most useful to show in the compact Access
     * Point panel.  A live endpoint is preferred; when none is live, the
     * earliest scheduled endpoint is shown so a participant that is registered
     * for a future date is still explainable.  The first remaining endpoint is
     * retained as a last-resort fallback for expired or otherwise inactive
     * metadata.
     */
    static PeppolEndpointDetails selectEndpoint(List<PeppolEndpointDetails> endpoints,
        Instant checkedAt) {
        if (endpoints == null || endpoints.isEmpty()) {
            return null;
        }
        Instant reference = checkedAt == null ? Instant.now() : checkedAt;
        List<PeppolEndpointDetails> candidates = endpoints.stream()
            .filter(endpoint -> endpoint != null)
            .filter(endpoint -> !endpoint.endpointUrl().isBlank())
            .toList();
        PeppolEndpointDetails active = candidates.stream()
            .filter(PeppolEndpointDetails::active)
            .findFirst()
            .orElse(null);
        if (active != null) {
            return active;
        }
        return candidates.stream()
            .filter(endpoint -> endpoint.serviceActiveFrom() != null
                && endpoint.serviceActiveFrom().isAfter(reference))
            .min(Comparator.comparing(PeppolEndpointDetails::serviceActiveFrom))
            .orElseGet(() -> candidates.stream().findFirst().orElse(null));
    }

    /**
     * Returns a human-readable lifecycle label for service metadata at the
     * instant the lookup was checked.  This deliberately distinguishes a
     * scheduled endpoint from an inactive or expired one.
     */
    static String lifecycleStatus(PeppolEndpointDetails endpoint, Instant checkedAt) {
        return lifecycle(endpoint, checkedAt).label();
    }

    enum Lifecycle {
        ACTIVE("active", "active"), FUTURE("not.yet.active", "future"), INACTIVE("inactive", "inactive"),
        EXPIRED("expired", "expired"), UNKNOWN("not.available", "inactive"), NONE("", "inactive");

        private final String key;
        final String style;

        Lifecycle(String key, String style) {
            this.key = key;
            this.style = style;
        }

        String label() {
            return key.isEmpty() ? "" : Messages.text(key);
        }
    }

    static Lifecycle lifecycle(PeppolEndpointDetails endpoint, Instant checkedAt) {
        if (endpoint == null) {
            return Lifecycle.UNKNOWN;
        }
        Instant reference = checkedAt == null ? Instant.now() : checkedAt;
        if (endpoint.active()) {
            return Lifecycle.ACTIVE;
        }
        if (endpoint.serviceActiveFrom() != null
            && endpoint.serviceActiveFrom().isAfter(reference)) {
            return Lifecycle.FUTURE;
        }
        if (endpoint.serviceExpiresAt() != null
            && !endpoint.serviceExpiresAt().isAfter(reference)) {
            return Lifecycle.EXPIRED;
        }
        return Lifecycle.INACTIVE;
    }

    /**
     * Moves the document type the open invoice is published under to the front
     * of the list; every other type keeps its published order. {@code matchedRegistration}
     * is the registration the invoice-support check selected (blank when there is
     * no open invoice or nothing matched), so the list never invents a looser match.
     */
    static List<DocumentGroup> thisInvoiceFirst(List<DocumentGroup> groups, String matchedRegistration) {
        if (groups == null) {
            return List.of();
        }
        if (matchedRegistration == null || matchedRegistration.isBlank()) {
            return List.copyOf(groups);
        }
        List<DocumentGroup> ordered = new ArrayList<>(groups.size());
        groups.stream().filter(group -> isThisInvoice(group, matchedRegistration)).forEach(ordered::add);
        groups.stream().filter(group -> !isThisInvoice(group, matchedRegistration)).forEach(ordered::add);
        return List.copyOf(ordered);
    }

    /** Whether {@code group} is the registration selected for the open invoice (scheme and value, case-sensitive). */
    static boolean isThisInvoice(DocumentGroup group, String matchedRegistration) {
        if (group == null || matchedRegistration == null || matchedRegistration.isBlank()) {
            return false;
        }
        return splitIdentifier(group.documentType()).equals(splitIdentifier(matchedRegistration));
    }

    /**
     * Splits a friendly document-type name at its first {@code " — "} into the
     * main name and the remainder (the dash is not kept); a name without one is
     * all main name.
     */
    static NameParts splitName(String friendlyName) {
        String name = friendlyName == null ? "" : friendlyName;
        int separator = name.indexOf(NAME_SEPARATOR);
        if (separator < 0) {
            return new NameParts(name, "");
        }
        return new NameParts(name.substring(0, separator),
            name.substring(separator + NAME_SEPARATOR.length()));
    }

    /** {@code 1 process} or {@code N processes}; blank when the type has no process. */
    static String processCountText(int processCount) {
        if (processCount <= 0) {
            return "";
        }
        return Messages.text("count.process", processCount);
    }

    /**
     * The best lifecycle state among the endpoints: Active, then Not yet active,
     * then Inactive, then Expired. Blank when there is no endpoint.
     */
    static String bestStatus(List<PeppolEndpointDetails> endpoints, Instant checkedAt) {
        return bestLifecycle(endpoints, checkedAt).label();
    }

    static Lifecycle bestLifecycle(List<PeppolEndpointDetails> endpoints, Instant checkedAt) {
        if (endpoints == null) {
            return Lifecycle.NONE;
        }
        return endpoints.stream()
            .filter(endpoint -> endpoint != null)
            .map(endpoint -> lifecycle(endpoint, checkedAt))
            .min(Comparator.naturalOrder())
            .orElse(Lifecycle.NONE);
    }

    /** The accessible name of a document-type row: the name, then what the row shows besides it. */
    static String rowAccessibleText(String friendlyName, int processCount, String status,
        boolean thisInvoice) {
        StringBuilder text = new StringBuilder(friendlyName).append(Messages.text("document.type"));
        if (processCount > 0) {
            text.append(", ").append(processCountText(processCount));
            if (status != null && !status.isBlank()) {
                text.append(", ").append(status);
            }
        }
        if (thisInvoice) {
            text.append(Messages.text("this.invoice.suffix"));
        }
        return text.toString();
    }

    /**
     * One line for a period: {@code from – until} when both ends are known,
     * {@code from X} or {@code until X} when only one is, blank when neither.
     */
    static String periodText(Instant from, Instant until, DateTimeFormatter format) {
        if (from != null && until != null) {
            return format.format(from) + " – " + format.format(until);
        }
        if (from != null) {
            return Messages.text("date.from", format.format(from));
        }
        if (until != null) {
            return Messages.text("date.until", format.format(until));
        }
        return "";
    }

    /**
     * The hint at the right of the SMP signing certificate row: when the first
     * certificate stops being valid, or blank when that is not known.
     */
    static String signingCertificateHint(List<PeppolSmpCertificate> certificates,
        DateTimeFormatter dateFormat) {
        if (certificates == null || certificates.isEmpty() || certificates.getFirst() == null
            || certificates.getFirst().validUntil() == null) {
            return "";
        }
        return Messages.text("valid.until.format", dateFormat.format(certificates.getFirst().validUntil()));
    }


    private static void addDocumentType(Map<String, List<PeppolEndpointDetails>> grouped,
        String documentType) {
        if (documentType != null && !documentType.isBlank()) {
            grouped.putIfAbsent(documentType, new ArrayList<>());
        }
    }

    record DocumentGroup(String documentType, List<PeppolEndpointDetails> endpoints) {
        DocumentGroup {
            documentType = documentType == null ? "" : documentType;
            endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        }

        /**
         * Groups endpoint metadata by its exact process identifier.  This
         * keeps each process scheme/identifier pair together in the desktop
         * view while retaining multiple service endpoints for the same pair.
         */
        List<ProcessGroup> processGroups() {
            Map<String, List<PeppolEndpointDetails>> grouped = new LinkedHashMap<>();
            for (PeppolEndpointDetails endpoint : endpoints) {
                if (endpoint == null) {
                    continue;
                }
                grouped.computeIfAbsent(endpoint.process(), ignored -> new ArrayList<>()).add(endpoint);
            }
            return grouped.entrySet().stream()
                .map(entry -> new ProcessGroup(entry.getKey(), entry.getValue()))
                .toList();
        }
    }

    record ProcessGroup(String process, List<PeppolEndpointDetails> endpoints) {
        ProcessGroup {
            process = process == null ? "" : process;
            endpoints = endpoints == null ? List.of() : List.copyOf(endpoints);
        }
    }

    record NameParts(String main, String remainder) {
        NameParts {
            main = main == null ? "" : main;
            remainder = remainder == null ? "" : remainder;
        }
    }

    record IdentifierParts(String scheme, String value) {
        IdentifierParts {
            scheme = scheme == null ? "" : scheme;
            value = value == null ? "" : value;
        }
    }
}
