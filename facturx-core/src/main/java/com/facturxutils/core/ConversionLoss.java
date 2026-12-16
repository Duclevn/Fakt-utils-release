package com.facturxutils.core;

import com.facturxutils.core.internal.XmlSupport;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.w3c.dom.Element;
import org.w3c.dom.NamedNodeMap;
import org.w3c.dom.Node;

/**
 * Finds what a conversion between UBL and CII left out. The converters map EN 16931 and drop the rest without a word,
 * and the one to CII keeps only one preceding invoice (BG-3), so the values of both documents are compared.
 */
final class ConversionLoss {
    /** Never converted. Their values, such as a line number, often occur elsewhere too, so the name decides. */
    private static final Set<String> NEVER_CONVERTED = Set.of("SubInvoiceLine", "SubCreditNoteLine",
        "BillingReferenceLine", "PrepaidPayment", "UBLExtensions", "ParentLineID",
        "ApplicableTradePaymentDiscountTerms");
    /** The invoice as a whole can refer to an earlier one; the same reference on a line is never converted. */
    private static final Set<String> NEVER_ON_A_LINE = Set.of("InvoiceLine/BillingReference",
        "CreditNoteLine/BillingReference", "SpecifiedLineTradeSettlement/InvoiceReferencedDocument");
    /** The VAT date (BT-8) has other codes in UBL than in CII. */
    private static final Map<String, String> VAT_DATE_CODES = Map.of("3", "5", "35", "29", "432", "72");
    /** About the XML itself, or expressed by the element in the other syntax. */
    private static final Set<String> NOT_CONTENT = Set.of("UBLVersionID", "ProfileExecutionID",
        "AdditionalReferencedDocument/TypeCode");
    /** Only these elements hold numbers: 2026.10 and 2026.1, or 0004711 and 4711, are different invoice numbers. */
    private static final Pattern NUMERIC_ELEMENT = Pattern.compile(".*(?:Amount|Quantity|Percent|Numeric|Rate)");
    private static final Pattern NUMBER = Pattern.compile("[+-]?(?:\\d{1,30}(?:\\.\\d{0,20})?|\\.\\d{1,20})");
    private static final Pattern DATE = Pattern.compile("\\d{4}-\\d\\d-\\d\\d");
    /** UBL keeps the subject code of a note (BT-21) in its text. */
    private static final Pattern NOTE = Pattern.compile("#([^#]+)#(.*)", Pattern.DOTALL);
    /** Fixed texts for elements that only one syntax requires: CII a project name, UBL a card network. */
    private static final Set<String> PLACEHOLDERS = Set.of("SpecifiedProcuringProject/Name: Project reference",
        "CardAccount/NetworkID: mapped-from-cii");
    private static final int MAX_VALUE = 60;

    private ConversionLoss() {
    }

    /**
     * Each lost value once, as "parent/element: value", in the order of {@code source}. Each value of the converted
     * document accounts for one value of {@code source}: a value the source holds twice and the result only once
     * is lost once, also when it is the same text as a value that was kept; the later of the two is named.
     */
    static List<String> find(byte[] source, byte[] converted) {
        Map<String, Integer> kept = new HashMap<>();
        walk(converted, element -> {
            NamedNodeMap attributes = element.getAttributes();
            for (int index = 0; index < attributes.getLength(); index++) {
                kept.merge(collapsed(attributes.item(index).getNodeValue()), 1, Integer::sum);
            }
            if (isLeaf(element)) {
                values(element).forEach(value -> kept.merge(value, 1, Integer::sum));
            }
        });
        // By the whole value: two long texts can begin alike.
        Map<String, String> lost = new LinkedHashMap<>();
        walk(source, element -> {
            if (isNeverConverted(element)) {
                // An indicator counts only when it is set: "false" says what its absence says.
                String value = text(element);
                if (!element.getLocalName().endsWith("Indicator") || !value.equals("false") && !value.equals("0")) {
                    lost.put(name(element) + ": " + value, name(element) + ": " + shown(value));
                }
                return;
            }
            String scheme = element.getAttribute("schemeID");
            // SEPA marks the creditor identifier (BT-90), which has an element of its own in CII; VA and FC mark the
            // tax registrations (BT-31, BT-32), which UBL tells apart by their tax scheme.
            if (!scheme.isBlank() && !scheme.equals("SEPA") && !name(element).equals("SpecifiedTaxRegistration/ID")
                && !kept.containsKey(collapsed(scheme))) {
                lost.put(name(element) + " schemeID: " + scheme, name(element) + " schemeID: " + shown(scheme));
            }
            if (isLeaf(element) && !NOT_CONTENT.contains(element.getLocalName())
                && !NOT_CONTENT.contains(name(element)) && !isTaxRegistrationScheme(element)
                && !PLACEHOLDERS.contains(name(element) + ": " + text(element)) && !isProjectNameCopy(element)
                && !takeAll(kept, values(element))) {
                lost.put(name(element) + ": " + text(element), name(element) + ": " + shown(text(element)));
            }
        });
        return List.copyOf(lost.values());
    }

    /** CII requires a project name (BT-11 has none), and a conversion from UBL repeats the project ID in it. */
    private static boolean isProjectNameCopy(Element element) {
        if (!name(element).equals("SpecifiedProcuringProject/Name")) {
            return false;
        }
        for (Node sibling = element.getParentNode().getFirstChild(); sibling != null; sibling = sibling.getNextSibling()) {
            if (sibling instanceof Element id && "ID".equals(id.getLocalName())) {
                return text(id).equals(text(element));
            }
        }
        return false;
    }

    /** Whether {@code kept} still holds every one of {@code values}; if so, they are taken from it. */
    private static boolean takeAll(Map<String, Integer> kept, List<String> values) {
        Map<String, Integer> wanted = new HashMap<>();
        values.forEach(value -> wanted.merge(value, 1, Integer::sum));
        for (Map.Entry<String, Integer> value : wanted.entrySet()) {
            if (kept.getOrDefault(value.getKey(), 0) < value.getValue()) {
                return false;
            }
        }
        wanted.forEach((value, count) -> kept.merge(value, -count, Integer::sum));
        return true;
    }

    /** Every element in document order, without what is inside an element that is never converted. */
    private static void walk(byte[] xml, Consumer<Element> visitor) {
        Element root = XmlSupport.parse(xml).getDocumentElement();
        Node node = root;
        while (node != null) {
            boolean inside = true;
            if (node instanceof Element element) {
                visitor.accept(element);
                inside = !isNeverConverted(element);
            }
            Node next = inside ? node.getFirstChild() : null;
            while (next == null && node != root) {
                next = node.getNextSibling();
                if (next == null) {
                    node = node.getParentNode();
                }
            }
            node = next;
        }
    }

    private static boolean isNeverConverted(Element element) {
        String name = element.getLocalName();
        // Of the indicators (test, copy, free of charge), only the one of an allowance or charge is converted.
        return NEVER_CONVERTED.contains(name) || NEVER_ON_A_LINE.contains(name(element))
            || name.endsWith("Indicator") && !name.equals("ChargeIndicator") && !name(element).equals("ChargeIndicator/Indicator");
    }

    /** Any scheme but VAT marks the tax registration (BT-32), which CII marks with FC. */
    private static boolean isTaxRegistrationScheme(Element element) {
        return name(element).equals("TaxScheme/ID")
            && "PartyTaxScheme".equals(element.getParentNode().getParentNode().getLocalName());
    }

    private static boolean isLeaf(Element element) {
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element) {
                return false;
            }
        }
        return true;
    }

    private static List<String> values(Element leaf) {
        String text = leaf.getTextContent().strip();
        List<String> values = new ArrayList<>();
        if (leaf.getLocalName().equals("DescriptionCode")) {
            text = VAT_DATE_CODES.getOrDefault(text, text);
        }
        Matcher note = NOTE.matcher(text);
        if (note.matches()) {
            values.add(note.group(1));
            text = note.group(2);
        }
        if (!text.isBlank() && !text.equals("true") && !text.equals("false")) {
            values.add(normalized(leaf.getLocalName(), text));
        }
        return values;
    }

    private static String normalized(String element, String text) {
        if (element.endsWith("BinaryObject")) {
            return text.replaceAll("\\s+", "");
        }
        if (element.endsWith("Date") && DATE.matcher(text).matches()) {
            return text.replace("-", "");
        }
        return NUMERIC_ELEMENT.matcher(element).matches() && NUMBER.matcher(text).matches()
            ? new BigDecimal(text).stripTrailingZeros().toPlainString() : collapsed(text);
    }

    private static String collapsed(String text) {
        return text.strip().replaceAll("\\s+", " ");
    }

    private static String name(Element element) {
        return element.getParentNode() instanceof Element parent && parent.getParentNode() instanceof Element
            ? parent.getLocalName() + "/" + element.getLocalName() : element.getLocalName();
    }

    /** The text with one space between words and between elements, also when the XML is not indented. */
    static String text(Element element) {
        StringBuilder text = new StringBuilder();
        append(element, text);
        return collapsed(text.toString());
    }

    private static void append(Element element, StringBuilder text) {
        if (isLeaf(element)) {
            text.append(element.getTextContent()).append(' ');
            return;
        }
        for (Node child = element.getFirstChild(); child != null; child = child.getNextSibling()) {
            if (child instanceof Element inner) {
                append(inner, text);
            }
        }
    }

    private static String shown(String text) {
        return text.codePointCount(0, text.length()) <= MAX_VALUE ? text
            : text.substring(0, text.offsetByCodePoints(0, MAX_VALUE)) + "…";
    }
}
