package com.facturxutils.core;

import com.facturxutils.core.internal.VesRegistries;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * An invoice format of one country that is neither CII nor UBL: what the app reads from it, and the checks that the
 * country's portal makes beyond the schema. The library brings the schemas only, so the checks are written here,
 * from what the portal publishes.
 */
abstract class NationalFormat {
    static final List<NationalFormat> ALL = List.of(new EbInterfaceSupport(), new FatturaPaSupport(), new KsefSupport());

    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)");
    private static final int MAX_NUMBER_LENGTH = 40;

    /** The format of the document, or null for any other XML. */
    static NationalFormat of(Document document) {
        return document.getDocumentElement() == null ? null
            : ALL.stream().filter(format -> format.matches(document.getDocumentElement())).findFirst().orElse(null);
    }

    abstract boolean matches(Element root);

    /** What {@link InvoiceSummary#syntaxId()} says for this format. */
    abstract String syntax();

    /** Where the findings of {@link #addRules} belong. */
    abstract ValidationLayer layer();

    /** The name of the document's version, such as {@code ebInterface 6.1}. */
    abstract String profileName(Element root);

    /** The rule set of the document's version, or empty when there is none here. */
    abstract String vesId(Element root);

    abstract InvoiceSummary summarize(Element root, FacturxService.DocumentIdentity identity);

    abstract InvoicePartyDetails partyDetails(Element root, PeppolParty party);

    /** The invoices of the document as the visualizer draws them, with their texts in {@code language}. */
    abstract List<NationalPage> pages(Element root, Locale language);

    /** The code and text of the finding for a version without a rule set here. */
    abstract Finding unsupported(String profileName);

    /** Whether the schema has releases of its own to choose from, which the document does not name. */
    boolean hasSchemaReleases() {
        return false;
    }

    /** Adds what the portal checks beyond the schema, for a document that meets the schema. */
    abstract void addRules(ValidationReport report, Element root, byte[] xml);

    /** The code and text of the finding that says what was checked. */
    abstract Finding scope(String profileName);

    record Finding(String code, String message) {
    }

    FacturxService.DocumentIdentity identity(Element root) {
        return new FacturxService.DocumentIdentity(syntax(), profileName(root), vesId(root));
    }

    /** One run of the portal's checks on a document. */
    abstract static class Rules {
        final Element root;
        private final ValidationReport report;
        private final ValidationLayer layer;

        Rules(ValidationReport report, ValidationLayer layer, Element root) {
            this.report = report;
            this.layer = layer;
            this.root = root;
        }

        void warn(String code, Element element, String message) {
            report.add(Severity.WARNING, layer, code, message, SchemaErrorLocator.path(element));
        }

        void error(String code, Element element, String message) {
            report.add(Severity.ERROR, layer, code, message, SchemaErrorLocator.path(element));
        }

        void info(String code, Element element, String message) {
            report.add(Severity.INFO, layer, code, message, SchemaErrorLocator.path(element));
        }
    }

    /** The child elements of that name, in the namespace of their parent or, as in FatturaPA, in none. */
    static List<Element> children(Element parent, String name) {
        List<Element> found = new ArrayList<>();
        for (Node node = parent == null ? null : parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name.equals(element.getLocalName())
                && (element.getNamespaceURI() == null
                    || element.getNamespaceURI().equals(parent.getNamespaceURI()))) {
                found.add(element);
            }
        }
        return found;
    }

    static Element child(Element parent, String... path) {
        Element element = parent;
        for (String name : path) {
            List<Element> found = children(element, name);
            element = found.isEmpty() ? null : found.getFirst();
        }
        return element;
    }

    static String text(Element parent, String... path) {
        Element element = child(parent, path);
        return element == null ? "" : element.getTextContent().strip();
    }

    /** Attributes are in the namespace of the format in ebInterface 4 and in none elsewhere. */
    static String attribute(Element element, String name) {
        if (element == null) {
            return "";
        }
        String plain = element.getAttribute(name);
        return (plain.isEmpty() ? element.getAttributeNS(element.getNamespaceURI(), name) : plain).strip();
    }

    /** A plain number of the document, or null: an exponent or a very long number is no amount. */
    static BigDecimal decimal(String value) {
        return value.length() <= MAX_NUMBER_LENGTH && NUMBER.matcher(value).matches() ? new BigDecimal(value) : null;
    }

    /** The sum of the values that are numbers, or null when none is. */
    static BigDecimal sum(List<String> values) {
        return values.stream().map(NationalFormat::decimal).filter(Objects::nonNull)
            .reduce(BigDecimal::add).orElse(null);
    }

    static String plain(BigDecimal value) {
        return value == null ? "" : value.toPlainString();
    }

    /** The day of an XML date, whose time zone does not count, or null. */
    static LocalDate day(String value) {
        try {
            return value.length() < 10 ? null : LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    /** A portal that refuses an invoice dated after the day it arrives will take it on its date, so this can wait. */
    static boolean inFuture(String date) {
        LocalDate day = day(date);
        return day != null && day.isAfter(VesRegistries.referenceDate());
    }
}
