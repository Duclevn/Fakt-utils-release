package com.facturxutils.desktop;

import com.facturxutils.core.ValidationIssue;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds the element a finding says is missing and where it would go. The business term comes
 * from the rule ID or the message, its expected path from {@link BtPathTable}, and the place from
 * the child order of the deepest ancestor that exists. A term whose element is in the document
 * (even with a wrong value) is not missing: that finding keeps pointing at the element itself.
 * The scan is tolerant: it reads the text as it stands and never throws on malformed XML.
 */
final class MissingElementFinder {
    /**
     * A missing element. {@code lineBefore} is the 1-based line before which it would go, so the
     * ghost line sits between {@code lineBefore - 1} and {@code lineBefore}; {@code indent} is the
     * number of leading blanks the line would have; {@code tag} is the start tag to show.
     */
    record Missing(String termId, String termName, int lineBefore, int indent, String tag, int offset,
                   String parentName, String elementName, int scopeFirstLine, int scopeLastLine) {
        /**
         * Whether the lines of the element the missing one belongs in ({@code scopeFirstLine} to
         * {@code scopeLastLine}, 1-based) are known. They are not for the document element, whose
         * scope would be the whole file.
         */
        boolean hasScope() {
            return scopeFirstLine > 0 && scopeLastLine >= scopeFirstLine;
        }

        /** "SellerTradeParty / URIUniversalCommunication": the deepest existing ancestor and the missing element. */
        String shortPath() {
            return parentName + " / " + elementName;
        }

        /** "BT-34 Seller electronic address". */
        String termLabel() {
            return termName == null || termName.isBlank() ? termId : termId + " " + termName;
        }
    }

    private static final String NS_RAM = "urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100";
    private static final String NS_RSM = "urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100";
    private static final String NS_UDT = "urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100";
    private static final String NS_CAC = "urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2";
    private static final String NS_CBC = "urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2";
    private static final Map<String, String> CONVENTIONAL_NAMESPACES = Map.of(
        "ram", NS_RAM, "rsm", NS_RSM, "udt", NS_UDT, "cac", NS_CAC, "cbc", NS_CBC);
    private static final Pattern NAMESPACE_DECLARATION = Pattern.compile(
        "xmlns(?::([A-Za-z_][\\w.-]*))?\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    private MissingElementFinder() {
    }

    private static final class Node {
        private final String localName;
        private final Node parent;
        private final int start;
        private int startTagEnd;
        private int end;
        private final List<Node> children = new ArrayList<>();

        private Node(String qualifiedName, Node parent, int start) {
            this.localName = localName(qualifiedName);
            this.parent = parent;
            this.start = start;
        }

        private int depth() {
            int depth = 0;
            for (Node node = parent; node != null; node = node.parent) {
                depth++;
            }
            return depth;
        }
    }

    /**
     * A text and its element tree. The tree is built on first use and then shared, so the findings
     * of one validation run scan the XML once instead of once per finding.
     */
    static final class Source {
        private final String xml;
        private Node root;
        private boolean parsed;
        private LineIndex lines;

        Source(String xml) {
            this.xml = xml == null ? "" : xml;
        }

        private synchronized Node root() {
            if (!parsed) {
                root = xml.isEmpty() ? null : parse(xml);
                parsed = true;
            }
            return root;
        }

        synchronized LineIndex lines() {
            if (lines == null) {
                lines = new LineIndex(xml);
            }
            return lines;
        }
    }

    /** The missing element a finding is about, or empty when it names no term or the element exists. */
    static Optional<Missing> find(String xml, BtPathTable table, ValidationIssue issue) {
        return find(new Source(xml), table, issue);
    }

    /** As {@link #find(String, BtPathTable, ValidationIssue)}, on a text whose tree may already be built. */
    static Optional<Missing> find(Source source, BtPathTable table, ValidationIssue issue) {
        if (source == null || source.xml.isEmpty() || issue == null) {
            return Optional.empty();
        }
        Optional<String> termId = table.termOf(issue.code(), issue.message());
        if (termId.isEmpty()) {
            return Optional.empty();
        }
        return find(source, table, termId.get(), issue.location());
    }

    /**
     * Whether the element of a business term is missing from the document, and where it would go.
     * {@code location} is the finding's XPath, or {@code null}: when it names an element on the
     * term's path (an invoice line, a party), the search starts there, so a term missing from the
     * second line is not satisfied by the first.
     */
    static Optional<Missing> find(String xml, BtPathTable table, String termId, String location) {
        return find(new Source(xml), table, termId, location);
    }

    private static Optional<Missing> find(Source source, BtPathTable table, String termId, String location) {
        Optional<BtPathTable.Term> term = table.term(termId);
        if (term.isEmpty()) {
            return Optional.empty();
        }
        String xml = source.xml;
        Node root = source.root();
        if (root == null) {
            return Optional.empty();
        }
        BtPathTable.Syntax syntax;
        boolean creditNote = false;
        switch (root.localName) {
            case "CrossIndustryInvoice" -> syntax = BtPathTable.Syntax.CII;
            case "Invoice" -> syntax = BtPathTable.Syntax.UBL;
            case "CreditNote" -> {
                syntax = BtPathTable.Syntax.UBL;
                creditNote = true;
            }
            default -> {
                return Optional.empty();
            }
        }
        List<BtPathTable.Step> steps = BtPathTable.steps(term.get().path(syntax, creditNote));
        if (steps.size() < 2 || !steps.getFirst().localName().equals(root.localName)) {
            return Optional.empty();
        }

        Node current = root;
        int index = 1;
        Node located = nodeAt(root, location);
        if (located != null) {
            int depth = located.depth();
            if (depth > 0 && depth < steps.size() - 1 && steps.get(depth).localName().equals(located.localName)) {
                current = located;
                index = depth + 1;
            }
        }
        while (index < steps.size()) {
            Node next = null;
            for (Node child : current.children) {
                if (child.localName.equals(steps.get(index).localName())) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                break;
            }
            current = next;
            index++;
        }
        if (index >= steps.size()) {
            return Optional.empty();
        }
        return Optional.of(place(xml, source.lines(), table, syntax, term.get(), current, steps.get(index), root));
    }

    private static Missing place(String xml, LineIndex lines, BtPathTable table, BtPathTable.Syntax syntax, BtPathTable.Term term,
                                 Node ancestor, BtPathTable.Step missing, Node root) {
        List<String> order = table.childOrder(syntax, ancestor.localName);
        int wanted = order.indexOf(missing.localName());
        Node next = null;
        if (wanted >= 0) {
            for (Node child : ancestor.children) {
                int rank = order.indexOf(child.localName);
                if (rank > wanted) {
                    next = child;
                    break;
                }
            }
        }
        Node previous = null;
        for (Node child : ancestor.children) {
            if (child == next) {
                break;
            }
            previous = child;
        }
        int previousEnd = previous != null ? previous.end : ancestor.startTagEnd > 0 ? ancestor.startTagEnd : ancestor.end;
        int lineAfter = lines.lineAt(previousEnd);
        int indent;
        if (next != null) {
            indent = indentOf(xml, next.start);
        } else if (previous != null) {
            indent = indentOf(xml, previous.start);
        } else {
            indent = indentOf(xml, ancestor.start) + 2;
        }
        int offset = lines.startOfLine(lineAfter + 1);
        int scopeFirst = 0;
        int scopeLast = 0;
        if (ancestor != root) {
            scopeFirst = lines.lineAt(ancestor.start);
            scopeLast = lines.lineAt(Math.max(ancestor.start, ancestor.end - 1));
        }
        return new Missing(term.id(), term.localName(), lineAfter + 1, indent,
            "<" + qualify(xml, root, missing) + ">", offset, ancestor.localName, missing.localName(),
            scopeFirst, scopeLast);
    }

    /** The step's prefix as this document spells it: by namespace, falling back to the conventional one. */
    private static String qualify(String xml, Node root, BtPathTable.Step step) {
        String conventional = step.prefix();
        if (conventional == null) {
            return step.localName();
        }
        String namespace = CONVENTIONAL_NAMESPACES.get(conventional);
        String prefix = conventional;
        if (namespace != null) {
            Map<String, String> declared = declarations(xml, root);
            if (declared.containsKey(namespace)) {
                prefix = declared.get(namespace);
            }
        }
        return prefix.isEmpty() ? step.localName() : prefix + ":" + step.localName();
    }

    /** Namespace URI to prefix ("" for the default namespace) from the root start tag. */
    private static Map<String, String> declarations(String xml, Node root) {
        Map<String, String> declared = new HashMap<>();
        Matcher matcher = NAMESPACE_DECLARATION.matcher(xml.substring(root.start, Math.max(root.start, root.startTagEnd)));
        while (matcher.find()) {
            String uri = matcher.group(2) != null ? matcher.group(2) : matcher.group(3);
            declared.putIfAbsent(uri, matcher.group(1) == null ? "" : matcher.group(1));
        }
        return declared;
    }

    /**
     * The element a finding's location path names, found in the tree (local names and sibling
     * positions, as {@link XmlLocationFinder} counts them); null when the path leads nowhere.
     */
    private static Node nodeAt(Node root, String location) {
        if (location == null || !location.strip().startsWith("/")) {
            return null;
        }
        List<XmlLocationFinder.Step> path = XmlLocationFinder.steps(location);
        if (path.isEmpty() || !path.getFirst().localName().equals(root.localName) || path.getFirst().position() != 1) {
            return null;
        }
        Node current = root;
        for (XmlLocationFinder.Step step : path.subList(1, path.size())) {
            Node next = null;
            int seen = 0;
            for (Node child : current.children) {
                if (child.localName.equals(step.localName()) && ++seen == step.position()) {
                    next = child;
                    break;
                }
            }
            if (next == null) {
                return null;
            }
            current = next;
        }
        return current;
    }

    private static int indentOf(String xml, int offset) {
        int lineStart = xml.lastIndexOf('\n', Math.max(0, offset - 1)) + 1;
        int blanks = 0;
        while (lineStart + blanks < xml.length() && (xml.charAt(lineStart + blanks) == ' '
            || xml.charAt(lineStart + blanks) == '\t')) {
            blanks++;
        }
        return blanks;
    }

    // --- a small, tolerant element tree -----------------------------------------------------

    private static Node parse(String xml) {
        Node root = null;
        Node open = null;
        int index = 0;
        int length = xml.length();
        while (index >= 0 && index < length) {
            int tagStart = xml.indexOf('<', index);
            if (tagStart < 0) {
                break;
            }
            if (xml.startsWith("<!--", tagStart)) {
                index = skipPast(xml, "-->", tagStart + 4);
            } else if (xml.startsWith("<![CDATA[", tagStart)) {
                index = skipPast(xml, "]]>", tagStart + 9);
            } else if (xml.startsWith("<?", tagStart)) {
                index = skipPast(xml, "?>", tagStart + 2);
            } else if (xml.startsWith("<!", tagStart)) {
                index = skipPast(xml, ">", tagStart + 2);
            } else if (xml.startsWith("</", tagStart)) {
                int close = skipPast(xml, ">", tagStart + 2);
                if (open != null) {
                    open.end = close < 0 ? length : close;
                    open = open.parent;
                }
                index = close;
            } else {
                int nameEnd = tagStart + 1;
                while (nameEnd < length && !isNameTerminator(xml.charAt(nameEnd))) {
                    nameEnd++;
                }
                int tagEnd = endOfStartTag(xml, nameEnd);
                if (tagEnd < 0) {
                    break;
                }
                Node node = new Node(xml.substring(tagStart + 1, nameEnd), open, tagStart);
                node.startTagEnd = tagEnd;
                node.end = tagEnd;
                if (open != null) {
                    open.children.add(node);
                } else if (root == null) {
                    root = node;
                }
                if (xml.charAt(tagEnd - 2) != '/') {
                    open = node;
                }
                index = tagEnd;
            }
        }
        return root;
    }

    private static String localName(String qualifiedName) {
        int colon = qualifiedName.indexOf(':');
        return colon >= 0 ? qualifiedName.substring(colon + 1) : qualifiedName;
    }

    private static boolean isNameTerminator(char value) {
        return Character.isWhitespace(value) || value == '/' || value == '>';
    }

    private static int endOfStartTag(String xml, int from) {
        char quote = 0;
        for (int index = from; index < xml.length(); index++) {
            char value = xml.charAt(index);
            if (quote != 0) {
                if (value == quote) {
                    quote = 0;
                }
            } else if (value == '"' || value == '\'') {
                quote = value;
            } else if (value == '>') {
                return index + 1;
            }
        }
        return -1;
    }

    private static int skipPast(String xml, String terminator, int from) {
        int end = xml.indexOf(terminator, from);
        return end < 0 ? -1 : end + terminator.length();
    }
}
