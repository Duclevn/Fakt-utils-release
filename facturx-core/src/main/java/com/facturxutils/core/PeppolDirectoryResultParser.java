package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import com.helger.peppolid.IDocumentTypeIdentifier;
import com.helger.peppolid.factory.PeppolIdentifierFactory;
import java.io.IOException;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.NoSuchElementException;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/**
 * Reads a Peppol Directory search answer ({@code resultlist}, search API 1.0) with
 * the hardened XML parser. Unknown elements are ignored; every list and text is
 * bounded, so a hostile or broken answer cannot grow the result without limit.
 */
final class PeppolDirectoryResultParser {
    static final String PARTICIPANT_SCHEME = "iso6523-actorid-upis";
    static final int MAX_NAMES_PER_ENTITY = 8;
    static final int MAX_TEXT_LENGTH = 512;
    static final int MAX_DOCUMENT_TYPE_LENGTH = 1024;

    record Page(int totalCount, int firstIndex, List<PeppolDirectoryMatch> matches) {
        Page {
            matches = List.copyOf(matches);
        }
    }

    private PeppolDirectoryResultParser() {
    }

    static Page parse(byte[] xml) throws IOException {
        if (xml == null || xml.length == 0 || xml.length > HelgerPeppolDirectoryClient.MAX_RESPONSE_BYTES) {
            throw new IOException("The Peppol Directory answer is empty or too large.");
        }
        Document document;
        try {
            document = XmlSupport.parse(xml);
        } catch (FacturxException exception) {
            throw new IOException("The Peppol Directory answer is not well-formed XML.", exception);
        }
        Element root = document.getDocumentElement();
        if (root == null || !"resultlist".equals(localName(root)) || hasNamespace(root)) {
            throw new IOException("The Peppol Directory answer is not a search result list.");
        }
        int total = nonNegative(root, "total-result-count");
        int first = nonNegative(root, "first-result-index");
        List<PeppolDirectoryMatch> matches = new ArrayList<>();
        for (Element match : children(root, "match")) {
            if (matches.size() == PeppolDirectoryQuery.PAGE_SIZE) {
                break;
            }
            PeppolDirectoryMatch parsed = match(match);
            if (parsed == null) {
                // A result the panel could not show or open: the answer is unusable, not a smaller list.
                throw new IOException("The Peppol Directory answer holds a result without a participant ID.");
            }
            matches.add(parsed);
        }
        if (first == 0 && total > 0 && matches.isEmpty()) {
            throw new IOException("The Peppol Directory answer counts " + total + " results but lists none.");
        }
        return new Page(Math.max(total, first + matches.size()), first, matches);
    }

    private static PeppolDirectoryMatch match(Element match) {
        Element participant = firstChild(match, "participantID");
        if (participant == null) {
            return null;
        }
        String scheme = clip(participant.getAttribute("scheme"), MAX_TEXT_LENGTH);
        String value = clip(participant.getTextContent(), MAX_TEXT_LENGTH);
        if (value.isEmpty()) {
            return null;
        }
        String participantId = scheme.isEmpty() || PARTICIPANT_SCHEME.equalsIgnoreCase(scheme)
            ? value
            : scheme + "::" + value;

        List<String> documentTypes = new ArrayList<>();
        int documentTypeCount = 0;
        boolean billingInvoice = false;
        for (Element documentType : children(match, "docTypeID")) {
            String typeScheme = clip(documentType.getAttribute("scheme"), MAX_TEXT_LENGTH);
            String typeValue = clip(documentType.getTextContent(), MAX_DOCUMENT_TYPE_LENGTH);
            if (typeValue.isEmpty()) {
                continue;
            }
            documentTypeCount++;
            if (documentTypes.size() < PeppolDirectoryMatch.MAX_DOCUMENT_TYPES) {
                documentTypes.add(typeScheme.isEmpty() ? typeValue : typeScheme + "::" + typeValue);
            }
            billingInvoice |= isBillingInvoice(typeScheme, typeValue);
        }

        List<PeppolBusinessEntity> entities = new ArrayList<>();
        for (Element entity : children(match, "entity")) {
            if (entities.size() == PeppolDirectoryMatch.MAX_ENTITIES) {
                break;
            }
            if ("true".equalsIgnoreCase(entity.getAttribute("deleted").strip())) {
                continue;
            }
            List<PeppolBusinessName> names = new ArrayList<>();
            for (Element name : children(entity, "name")) {
                if (names.size() == MAX_NAMES_PER_ENTITY) {
                    break;
                }
                String text = clip(name.getTextContent(), MAX_TEXT_LENGTH);
                if (!text.isEmpty()) {
                    names.add(new PeppolBusinessName(clip(name.getAttribute("language"), 16), text));
                }
            }
            Element country = firstChild(entity, "countryCode");
            Element registered = firstChild(entity, "regDate");
            entities.add(new PeppolBusinessEntity(names,
                country == null ? "" : clip(country.getTextContent(), 8),
                registered == null ? null : date(registered.getTextContent())));
        }
        return new PeppolDirectoryMatch(participantId, documentTypes, documentTypeCount, billingInvoice, entities);
    }

    /** The live lookup's rule ({@link HelgerPeppolNetworkClient#isBillingInvoice}), on the listed identifier. */
    static boolean isBillingInvoice(String scheme, String value) {
        try {
            IDocumentTypeIdentifier identifier = PeppolIdentifierFactory.INSTANCE
                .createDocumentTypeIdentifier(scheme.isEmpty() ? null : scheme, value);
            return identifier != null && HelgerPeppolNetworkClient.isBillingInvoice(identifier);
        } catch (RuntimeException exception) {
            return false;
        }
    }

    private static LocalDate date(String text) {
        String value = text == null ? "" : text.strip();
        if (value.length() < 10) {
            return null;
        }
        try {
            // xs:date may carry a time zone after the day.
            return LocalDate.parse(value.substring(0, 10));
        } catch (DateTimeParseException exception) {
            return null;
        }
    }

    private static int nonNegative(Element element, String attribute) throws IOException {
        String text = element.getAttribute(attribute).strip();
        try {
            int value = Integer.parseInt(text);
            if (value < 0) {
                throw new IOException("The Peppol Directory answer has a negative " + attribute + ".");
            }
            return value;
        } catch (NumberFormatException exception) {
            throw new IOException("The Peppol Directory answer has no valid " + attribute + ".", exception);
        }
    }

    /** The children called {@code name}, found one at a time, so a loop that stops at a cap reads no further. */
    private static Iterable<Element> children(Element parent, String name) {
        return () -> new Iterator<>() {
            private Element next = following(parent.getFirstChild(), name);

            @Override
            public boolean hasNext() {
                return next != null;
            }

            @Override
            public Element next() {
                if (next == null) {
                    throw new NoSuchElementException();
                }
                Element current = next;
                next = following(current.getNextSibling(), name);
                return current;
            }
        };
    }

    private static Element firstChild(Element parent, String name) {
        return following(parent.getFirstChild(), name);
    }

    /** {@code node} or the first sibling after it that is an element called {@code name}; null when none is. */
    private static Element following(Node node, String name) {
        for (; node != null; node = node.getNextSibling()) {
            if (node instanceof Element element && name.equals(localName(element)) && !hasNamespace(element)) {
                return element;
            }
        }
        return null;
    }

    private static String localName(Element element) {
        return element.getLocalName() == null ? element.getNodeName() : element.getLocalName();
    }

    private static boolean hasNamespace(Element element) {
        return element.getNamespaceURI() != null && !element.getNamespaceURI().isEmpty();
    }

    /** Trimmed, with runs of white space collapsed and control characters dropped, at most {@code limit} characters. */
    static String clip(String text, int limit) {
        if (text == null) {
            return "";
        }
        StringBuilder result = new StringBuilder(Math.min(text.length(), limit));
        boolean space = false;
        for (int index = 0; index < text.length() && result.length() < limit; index++) {
            char character = text.charAt(index);
            if (Character.isWhitespace(character) || Character.isISOControl(character)) {
                space = result.length() > 0;
                continue;
            }
            if (space) {
                result.append(' ');
                space = false;
                if (result.length() == limit) {
                    break;
                }
            }
            result.append(character);
        }
        return result.toString();
    }
}
