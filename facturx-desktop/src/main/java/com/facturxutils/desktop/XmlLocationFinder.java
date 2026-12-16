package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Best-effort mapping from a validator XPath such as
 * {@code /rsm:CrossIndustryInvoice/ram:ExchangedDocument/ram:ID[2]} to the
 * start tag of that element in the raw editor text. Matching is by local name
 * and position among same-named siblings; namespace prefixes and
 * {@code namespace-uri()} predicates are ignored, so an unusual document can
 * resolve to a different element or to none.
 */
final class XmlLocationFinder {
    /** Offsets of the located element's start tag, {@code end} being exclusive. */
    record Match(int start, int end) {
    }

    private static final String PREDICATE = "\\[(?:[^\\]'\"]|'[^']*'|\"[^\"]*\")*\\]";
    // The prefix may be empty: phive writes an element of the default namespace as /:Invoice[1].
    private static final Pattern STEP = Pattern.compile(
        "/(?:(?:\\*|[A-Za-z_][\\w.-]*)?:)?([A-Za-z_][\\w.-]*)((?:" + PREDICATE + ")*)");
    private static final Pattern POSITION = Pattern.compile("\\[\\s*(\\d+)\\s*\\]");

    private XmlLocationFinder() {
    }

    /** One step of a location path: the element's local name and its position among same-named siblings. */
    record Step(String localName, int position) {
    }

    private static final class Open {
        private final String localName;
        private final Map<String, Integer> childCounts = new HashMap<>();

        private Open(String localName) {
            this.localName = localName;
        }
    }

    /**
     * Every element of one text, found in a single pass, so that a run with thousands of findings
     * looks each one up instead of scanning the text once per finding. It finds what
     * {@link #locate(String, String)} finds for the same text and location.
     */
    static final class Index {
        private static final class Element {
            private final int start;
            private final int end;
            private Map<String, List<Element>> children;

            private Element(int start, int end) {
                this.start = start;
                this.end = end;
            }

            private void add(String localName, Element child) {
                if (children == null) {
                    children = new HashMap<>();
                }
                children.computeIfAbsent(localName, key -> new ArrayList<>(1)).add(child);
            }
        }

        private final Element root = new Element(-1, -1);

        private Index() {
        }

        static Index of(String xml) {
            Index index = new Index();
            if (xml == null || xml.isEmpty()) {
                return index;
            }
            List<Element> stack = new ArrayList<>();
            int position = 0;
            int length = xml.length();
            while (position < length) {
                int tagStart = xml.indexOf('<', position);
                if (tagStart < 0) {
                    break;
                }
                if (xml.startsWith("<!--", tagStart)) {
                    position = skipPast(xml, "-->", tagStart + 4);
                } else if (xml.startsWith("<![CDATA[", tagStart)) {
                    position = skipPast(xml, "]]>", tagStart + 9);
                } else if (xml.startsWith("<?", tagStart)) {
                    position = skipPast(xml, "?>", tagStart + 2);
                } else if (xml.startsWith("<!", tagStart)) {
                    position = skipPast(xml, ">", tagStart + 2);
                } else if (xml.startsWith("</", tagStart)) {
                    if (!stack.isEmpty()) {
                        stack.removeLast();
                    }
                    position = skipPast(xml, ">", tagStart + 2);
                } else {
                    int nameEnd = tagStart + 1;
                    while (nameEnd < length && !isNameTerminator(xml.charAt(nameEnd))) {
                        nameEnd++;
                    }
                    String localName = localName(xml.substring(tagStart + 1, nameEnd));
                    int tagEnd = endOfStartTag(xml, nameEnd);
                    if (tagEnd < 0) {
                        break;
                    }
                    Element element = new Element(tagStart, tagEnd);
                    (stack.isEmpty() ? index.root : stack.getLast()).add(localName, element);
                    if (xml.charAt(tagEnd - 2) != '/') {
                        stack.add(element);
                    }
                    position = tagEnd;
                }
                if (position < 0) {
                    break;
                }
            }
            return index;
        }

        Optional<Match> locate(String location) {
            if (location == null) {
                return Optional.empty();
            }
            List<Step> target = steps(location);
            if (target.isEmpty()) {
                return Optional.empty();
            }
            Element current = root;
            for (Step step : target) {
                List<Element> named = current.children == null ? null : current.children.get(step.localName());
                if (named == null || step.position() < 1 || step.position() > named.size()) {
                    return Optional.empty();
                }
                current = named.get(step.position() - 1);
            }
            return Optional.of(new Match(current.start, current.end));
        }
    }

    static boolean isXPath(String location) {
        return location != null && location.strip().startsWith("/") && !steps(location).isEmpty();
    }

    static Optional<Match> locate(String xml, String location) {
        if (xml == null || xml.isEmpty() || location == null) {
            return Optional.empty();
        }
        List<Step> target = steps(location);
        if (target.isEmpty()) {
            return Optional.empty();
        }

        List<Open> stack = new ArrayList<>();
        Open root = new Open("");
        int matchedDepth = 0;
        int index = 0;
        int length = xml.length();
        while (index < length) {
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
                if (!stack.isEmpty()) {
                    stack.removeLast();
                    matchedDepth = Math.min(matchedDepth, stack.size());
                }
                index = skipPast(xml, ">", tagStart + 2);
            } else {
                int nameEnd = tagStart + 1;
                while (nameEnd < length && !isNameTerminator(xml.charAt(nameEnd))) {
                    nameEnd++;
                }
                String localName = localName(xml.substring(tagStart + 1, nameEnd));
                int tagEnd = endOfStartTag(xml, nameEnd);
                if (tagEnd < 0) {
                    break;
                }
                Open parent = stack.isEmpty() ? root : stack.getLast();
                int position = parent.childCounts.merge(localName, 1, Integer::sum);
                int depth = stack.size();
                boolean selfClosing = xml.charAt(tagEnd - 2) == '/';
                if (matchedDepth == depth && depth < target.size()
                    && target.get(depth).localName().equals(localName)
                    && target.get(depth).position() == position) {
                    if (depth + 1 == target.size()) {
                        return Optional.of(new Match(tagStart, tagEnd));
                    }
                    if (!selfClosing) {
                        matchedDepth = depth + 1;
                    }
                }
                if (!selfClosing) {
                    stack.add(new Open(localName));
                }
                index = tagEnd;
            }
            if (index < 0) {
                break;
            }
        }
        return Optional.empty();
    }

    /**
     * The range of attribute {@code name} ({@code schemeID="ANONYMIZED"}, name, equals sign and value)
     * inside the start tag at {@code tag}, matched by local name; empty when the tag has no such attribute.
     */
    static Optional<Match> locateAttribute(String xml, Match tag, String name) {
        if (xml == null || tag == null || name == null || name.isBlank()
            || tag.start() < 0 || tag.end() > xml.length() || tag.start() >= tag.end()) {
            return Optional.empty();
        }
        Matcher matcher = Pattern.compile(
            "(?<![\\w:.-])(?:[\\w.-]+:)?" + Pattern.quote(name) + "\\s*=\\s*(?:\"[^\"]*\"|'[^']*')")
            .matcher(xml.substring(tag.start(), tag.end()));
        return matcher.find()
            ? Optional.of(new Match(tag.start() + matcher.start(), tag.start() + matcher.end()))
            : Optional.empty();
    }

    /** The steps of a location path; empty when it is not one this finder understands. */
    static List<Step> steps(String location) {
        List<Step> steps = new ArrayList<>();
        // A trailing attribute step (/cbc:EndpointID/@schemeID) is about its element: the element is the place.
        String value = location.strip().replaceFirst("/@[A-Za-z_][\\w.:-]*$", "");
        Matcher matcher = STEP.matcher(value);
        int consumed = 0;
        while (matcher.find()) {
            if (matcher.start() != consumed) {
                return List.of();
            }
            consumed = matcher.end();
            int position = 1;
            Matcher positions = POSITION.matcher(matcher.group(2));
            while (positions.find()) {
                position = Integer.parseInt(positions.group(1));
            }
            steps.add(new Step(matcher.group(1), position));
        }
        return consumed == value.length() ? steps : List.of();
    }

    private static boolean isNameTerminator(char value) {
        return Character.isWhitespace(value) || value == '/' || value == '>';
    }

    private static String localName(String qualifiedName) {
        int colon = qualifiedName.indexOf(':');
        return colon >= 0 ? qualifiedName.substring(colon + 1) : qualifiedName;
    }

    /** Index just past the closing {@code >} of a start tag, honouring quoted attribute values. */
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
