package com.facturxutils.core;

import com.helger.peppolid.factory.PeppolIdentifierFactory;
import com.helger.peppolid.peppol.doctype.EPredefinedDocumentTypeIdentifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Names Peppol document type identifiers.
 *
 * <p>An identifier in the Peppol code list gets its official common name from peppol-commons, the
 * name the Peppol Directory shows (for example {@code XRechnung UBL Invoice V3.0}). Any other
 * identifier gets a built name: its syntax, then its customization. A customization this class
 * does not know is shown as its own specification identifier, never folded into a broader one.
 */
public final class PeppolDocumentTypeFormatter {
    private PeppolDocumentTypeFormatter() {
    }

    public static String format(String documentType) {
        if (documentType == null || documentType.isBlank()) {
            return "Other document";
        }

        String officialName = officialName(documentType.strip());
        if (!officialName.isBlank()) {
            return officialName;
        }

        String lower = documentType.toLowerCase(Locale.ROOT);
        String syntax = syntax(lower);
        String profile = profile(lower, specification(documentType));
        List<String> qualifiers = new ArrayList<>();
        if (!profile.isBlank()) {
            qualifiers.add(profile);
        }
        // An extension anywhere in the chain leaves the document only conformant to EN 16931.
        if (lower.contains("#conformant#")) {
            qualifiers.add("EN 16931 conformant");
        } else if (lower.contains("#compliant#")) {
            qualifiers.add("EN 16931 compliant");
        }

        return qualifiers.isEmpty() ? syntax : syntax + " — " + String.join(" · ", qualifiers);
    }

    /**
     * The last specification identifier of the customization, after {@code #compliant#} or
     * {@code #conformant#} (for example {@code urn:xeinkauf.de:kosit:xrechnung_3.0}); blank when the
     * identifier has no customization or names only the EN 16931 core.
     */
    private static String specification(String documentType) {
        int customizationStart = documentType.indexOf("##");
        if (customizationStart < 0) {
            return "";
        }
        String customization = documentType.substring(customizationStart + 2);
        int versionStart = customization.lastIndexOf("::");
        if (versionStart >= 0) {
            customization = customization.substring(0, versionStart);
        }
        int extension = customization.lastIndexOf('#');
        String specification = extension < 0 ? customization : customization.substring(extension + 1);
        return specification.isBlank() || specification.equalsIgnoreCase("urn:cen.eu:en16931:2017")
            ? "" : specification;
    }

    private static String officialName(String documentType) {
        int separator = documentType.indexOf("::");
        if (separator <= 0 || separator + 2 >= documentType.length()) {
            return "";
        }
        var identifier = PeppolIdentifierFactory.INSTANCE.createDocumentTypeIdentifier(
            documentType.substring(0, separator), documentType.substring(separator + 2));
        if (identifier == null) {
            return "";
        }
        var predefined = EPredefinedDocumentTypeIdentifier.getFromDocumentTypeIdentifierOrNull(identifier);
        return predefined == null ? "" : predefined.getCommonName();
    }

    private static String syntax(String lower) {
        if (lower.contains("doctype:pdf+xml")) {
            return "Factur-X PDF + XML";
        }
        if (lower.contains("crossdomainacknowledgementandresponse")) {
            return "Cross-domain acknowledgement";
        }
        if (lower.contains("crossindustryinvoice")) {
            return "CII Invoice";
        }
        if (lower.contains("creditnote")) {
            return "UBL Credit Note";
        }
        if (lower.contains("invoice")) {
            return "UBL Invoice";
        }
        return "Other document";
    }

    /**
     * Names the last specification of the customization. Only that specification is matched, so an
     * extension built on a known profile (for example a national CIUS on Peppol BIS Billing) keeps
     * its own identifier instead of taking the profile's name.
     */
    private static String profile(String lower, String specification) {
        String spec = specification.toLowerCase(Locale.ROOT);
        if (spec.isBlank()) {
            int customizationStart = lower.indexOf("##");
            String customization = customizationStart < 0 ? "" : lower.substring(customizationStart + 2);
            return customization.startsWith("urn:cen.eu:en16931:2017::") ? "EN 16931" : "";
        }
        return switch (spec) {
            case "urn:fdc:peppol.eu:2017:poacc:selfbilling:3.0" -> "Peppol BIS Self-Billing 3.0";
            case "urn:fdc:peppol.eu:2017:poacc:billing:3.0" -> "Peppol BIS Billing 3.0";
            case "urn:peppol:france:billing:cius:1.0" -> "France CIUS 1.0";
            case "urn:peppol:france:billing:extended:1.0" -> "France Extended 1.0";
            case "urn:peppol:france:billing:factur-x:1.0" -> "Factur-X 1.0" + releaseSuffix(lower);
            case "urn:peppol:france:billing:cdv:1.0" -> "France CDV 1.0" + releaseSuffix(lower);
            case "urn:peppol:pint:billing-1" -> "PINT Billing";
            default -> spec.startsWith("urn:peppol:pint:billing-1@")
                ? "PINT Billing " + specification.substring("urn:peppol:pint:billing-1".length())
                : specification;
        };
    }

    private static String releaseSuffix(String lower) {
        int separator = lower.lastIndexOf("::");
        if (separator < 0 || separator + 2 >= lower.length()) {
            return "";
        }
        String release = lower.substring(separator + 2).toUpperCase(Locale.ROOT);
        return release.equals("2.1") ? "" : " (" + release + ")";
    }
}
