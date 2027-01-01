package com.facturxutils.core;

import com.helger.phlox.api.model.PhloxAdditionalTerm;
import com.helger.phlox.api.model.PhloxInvoice;
import com.helger.phlox.api.model.PhloxInvoiceLine;
import com.helger.phlox.api.model.PhloxInvoiceNote;
import com.helger.phlox.api.model.PhloxItemAttribute;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import org.w3c.dom.Attr;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Lifts an invoice of a national format into the EN 16931 model that the visualizer draws, and keeps account of what it
 * took. What has no place in that model is listed by its name instead ({@link #rest}, {@link #notes}), so the pages
 * never leave a value of the invoice out without saying so.
 */
abstract class NationalPageReader {
    private static final int MAX_VALUE_LENGTH = 2_000;
    private static final Set<String> TECHNICAL_NAMESPACES = Set.of("http://www.w3.org/2000/xmlns/",
        "http://www.w3.org/2001/XMLSchema-instance", "http://www.w3.org/XML/1998/namespace");
    /** The fields that hold a number to be written as in the language. Any other digits may be an identifier. */
    private static final Pattern NUMBERS = Pattern.compile(
        ".*(Amount|Percent|Percentage|Payment|ExchangeRate|Weight|Size)" // ebInterface
            + "|(Importo|Aliquota|Peso|Spese|Arrotondamento|Capitale|Sconto|Penalita).*" // FatturaPA
            + "|(Kwota|Kurs|Suma|Wartosc|DoRozliczenia|DoZaplaty|Udzial|P_9|P_1[0145]|P_12Z?_XII).*"); // KSeF
    private static final Set<String> YES = Set.of("1", "true", "SI");
    private static final Set<String> NO = Set.of("0", "2", "false");
    private static final String SIGNATURE_NAMESPACE = "http://www.w3.org/2000/09/xmldsig#";

    /** A value without a place of its own, with its name in the language of the pages. */
    record Entry(String name, String value) {
        @Override
        public String toString() {
            return name + ": " + value;
        }
    }

    final NationalPageTexts texts;
    private final Set<Node> taken = Collections.newSetFromMap(new IdentityHashMap<>());

    NationalPageReader(NationalPageTexts texts) {
        this.texts = texts;
    }

    /** Yes and no fields. A no says nothing and is left out. */
    abstract Set<String> flags();

    /** Elements that only group others: what is left in one goes by the names of its children. */
    abstract Set<String> groups();

    // ---- Reading ----

    static List<Element> children(Element parent, String name) {
        return NationalFormat.children(parent, name);
    }

    static Element child(Element parent, String... path) {
        return NationalFormat.child(parent, path);
    }

    static boolean has(Element parent, String... path) {
        return child(parent, path) != null;
    }

    /** The text of an element that the page shows, or empty. */
    String text(Element parent, String... path) {
        return own(child(parent, path));
    }

    String own(Element element) {
        if (element == null) {
            return "";
        }
        taken.add(element);
        return element.getTextContent().strip();
    }

    String attribute(Element element, String name) {
        if (element == null) {
            return "";
        }
        Attr attribute = element.getAttributeNode(name);
        if (attribute == null) {
            attribute = element.getAttributeNodeNS(element.getNamespaceURI(), name);
        }
        if (attribute == null) {
            return "";
        }
        taken.add(attribute);
        return attribute.getValue().strip();
    }

    /** The number an element holds, or null. Any other text stays for {@link #rest}. */
    BigDecimal number(Element parent, String... path) {
        Element element = child(parent, path);
        BigDecimal number = element == null ? null : NationalFormat.decimal(element.getTextContent().strip());
        if (number != null) {
            taken.add(element);
        }
        return number;
    }

    /** The day an element holds, or null. Any other text stays for {@link #rest}. */
    LocalDate date(Element parent, String... path) {
        Element element = child(parent, path);
        LocalDate day = element == null ? null : NationalFormat.day(element.getTextContent().strip());
        if (day != null) {
            taken.add(element);
        }
        return day;
    }

    /** Leaves an element out of the pages on purpose, with all it holds. */
    void leaveOut(Element element) {
        if (element != null) {
            taken.add(element);
            attributes(element).forEach(taken::add);
            elements(element).forEach(this::leaveOut);
        }
    }

    private static List<Element> elements(Element parent) {
        List<Element> elements = new ArrayList<>();
        for (Node node = parent.getFirstChild(); node != null; node = node.getNextSibling()) {
            if (node instanceof Element element) {
                elements.add(element);
            }
        }
        return elements;
    }

    private static List<Attr> attributes(Element element) {
        List<Attr> attributes = new ArrayList<>();
        NamedNodeMap all = element.getAttributes();
        for (int index = 0; index < all.getLength(); index++) {
            attributes.add((Attr) all.item(index));
        }
        return attributes;
    }

    // ---- What has no place of its own ----

    /** What the page has not shown of an element yet, one entry for each child. */
    List<Entry> rest(Element element) {
        List<Entry> entries = new ArrayList<>();
        if (element == null || SIGNATURE_NAMESPACE.equals(element.getNamespaceURI())) {
            return entries;
        }
        for (Attr attribute : attributes(element)) {
            if (!TECHNICAL_NAMESPACES.contains(Objects.toString(attribute.getNamespaceURI(), ""))) {
                add(entries, attribute, attribute.getLocalName() == null ? attribute.getName() : attribute.getLocalName(),
                    attribute.getValue());
            }
        }
        for (Element child : elements(element)) {
            String name = child.getLocalName();
            if (elements(child).isEmpty()) {
                List<Entry> attributes = rest(child);
                add(entries, child, name, child.getTextContent());
                attributes.forEach(attribute -> entries.add(new Entry(texts.field(name) + ", " + attribute.name(), attribute.value())));
            } else {
                String inside = joined(rest(child));
                if (!inside.isEmpty()) {
                    entries.add(new Entry(texts.field(name), inside));
                }
            }
        }
        return entries;
    }

    private void add(List<Entry> entries, Node node, String name, String text) {
        String value = text.strip();
        if (!taken.add(node) || value.isEmpty()) {
            return;
        }
        if (flags().contains(name)) {
            if (NO.contains(value)) {
                return;
            }
            if (YES.contains(value)) {
                entries.add(new Entry(texts.field(name), texts.common("yes")));
                return;
            }
        }
        entries.add(new Entry(texts.field(name), written(name, value)));
    }

    private String written(String name, String value) {
        if (value.length() > MAX_VALUE_LENGTH) {
            return value.substring(0, MAX_VALUE_LENGTH) + " ...";
        }
        // A time stays as it is written.
        LocalDate day = value.length() == 10 ? NationalFormat.day(value) : null;
        BigDecimal number = NUMBERS.matcher(name).matches() ? NationalFormat.decimal(value) : null;
        return day != null ? texts.date(day) : number != null ? texts.number(number) : texts.value(name, value);
    }

    static String joined(List<Entry> entries) {
        return entries.stream().map(Entry::toString).collect(Collectors.joining("; "));
    }

    /** Lists the rest of an element as notes: one for the values of the element itself, one for each group in it. */
    void notes(PhloxInvoice invoice, Element element) {
        if (element == null) {
            return;
        }
        List<Element> groups = elements(element).stream()
            .filter(child -> !elements(child).isEmpty()).toList();
        for (Element group : groups) {
            if (groups().contains(group.getLocalName())) {
                notes(invoice, group);
            } else {
                note(invoice, texts.field(group.getLocalName()), joined(rest(group)));
            }
        }
        note(invoice, texts.field(element.getLocalName()), joined(rest(element)));
    }

    static void note(PhloxInvoice invoice, String subject, String text) {
        if (!text.isEmpty()) {
            invoice.invoiceNotes().add(new PhloxInvoiceNote(subject, text));
        }
    }

    static void terms(List<PhloxAdditionalTerm> terms, List<Entry> entries) {
        entries.forEach(entry -> term(terms, entry.name(), entry.value()));
    }

    static void term(List<PhloxAdditionalTerm> terms, String name, String value) {
        if (!value.isEmpty()) {
            terms.add(new PhloxAdditionalTerm(name, value));
        }
    }

    static void attributes(PhloxInvoiceLine line, List<Entry> entries) {
        entries.forEach(entry -> line.getItem().attributes().add(new PhloxItemAttribute(entry.name(), entry.value())));
    }

    // ---- Small helpers ----

    /** The parts that say something, with a dot between them. */
    static String dotted(String... parts) {
        return joined(" · ", parts);
    }

    static String joined(String separator, String... parts) {
        return Arrays.stream(parts).filter(part -> part != null && !part.isEmpty()).collect(Collectors.joining(separator));
    }

    static String orNull(String text) {
        return text == null || text.isEmpty() ? null : text;
    }

    /** The sum of the numbers that are there, or null when there is none. */
    static BigDecimal sum(Stream<BigDecimal> numbers) {
        return numbers.filter(Objects::nonNull).reduce(BigDecimal::add).orElse(null);
    }

    static BigDecimal zeroIfNull(BigDecimal number) {
        return number == null ? BigDecimal.ZERO : number;
    }

    static BigDecimal nullIfZero(BigDecimal number) {
        return number == null || number.signum() == 0 ? null : number;
    }

    static boolean same(BigDecimal one, BigDecimal other) {
        return one != null && other != null && one.compareTo(other) == 0;
    }
}
