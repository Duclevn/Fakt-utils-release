package com.facturxutils.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The EN 16931 business terms (BT-n) with their English names, their element
 * paths in CII and UBL, and the child order of the elements on those paths.
 * The data is the checked-in resource {@code en16931-bt-paths.json}, generated
 * at development time by {@code tools/bt-paths/generate_bt_paths.py}; nothing is
 * parsed from an XSD at run time.
 */
final class BtPathTable {
    private static final String RESOURCE = "/com/facturxutils/desktop/en16931-bt-paths.json";
    private static final Pattern BT = Pattern.compile("(?<![A-Za-z0-9])BT-(\\d{1,3})(?!\\d)");
    private static final Pattern STEP_NAME = Pattern.compile("^(?:([A-Za-z_][\\w.-]*):)?([A-Za-z_][\\w.-]*)$");

    /** The syntax of an invoice document, from its root element. */
    enum Syntax {
        CII,
        UBL
    }

    /** One step of a path: the conventional prefix ({@code ram}) and the local name. */
    record Step(String prefix, String localName) {
    }

    /**
     * A business term: its id ({@code BT-34}), English name and paths. An empty {@code ublCreditNote}
     * means a UBL 2.1 credit note has no element of its own for the term (BT-11 shares
     * {@code cac:AdditionalDocumentReference} with BT-122), so nothing is reported as missing there.
     */
    record Term(String id, String name, String cii, String ubl, String ublCreditNote) {
        /** The element path in the given syntax; {@code creditNote} only matters for UBL. */
        String path(Syntax syntax, boolean creditNote) {
            if (syntax == Syntax.CII) {
                return cii;
            }
            if (creditNote) {
                return ublCreditNote != null ? ublCreditNote : ubl.replaceFirst("^/Invoice/", "/CreditNote/");
            }
            return ubl;
        }

        /** The name in the UI language; the English one, which rule messages are matched with, when it has none. */
        String localName() {
            return LocalNames.NAMES.getProperty(id, name == null ? "" : name).strip();
        }

        /** "BT-34 Seller electronic address". */
        String label() {
            return (id + " " + localName()).strip();
        }
    }

    /** The term names that phlox, which draws Visualize from XML, has in the languages of the app. */
    private static final class LocalNames {
        static final Properties NAMES = new Properties();

        static {
            if (!Messages.LANGUAGE.equals("en")) {
                try (InputStream in = BtPathTable.class.getResourceAsStream(
                    "/phlox-labels_" + Messages.LANGUAGE + ".properties")) {
                    if (in != null) {
                        NAMES.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                    }
                } catch (IOException failure) {
                    throw new UncheckedIOException(failure);
                }
            }
        }
    }

    private static BtPathTable shared;

    private final Map<String, Term> terms;
    private final Map<String, List<String>> ciiOrder;
    private final Map<String, List<String>> ublOrder;

    private BtPathTable(Map<String, Term> terms, Map<String, List<String>> ciiOrder,
                        Map<String, List<String>> ublOrder) {
        this.terms = terms;
        this.ciiOrder = ciiOrder;
        this.ublOrder = ublOrder;
    }

    /** The table bundled with the application, read once. */
    static synchronized BtPathTable bundled() {
        if (shared == null) {
            try (InputStream in = BtPathTable.class.getResourceAsStream(RESOURCE)) {
                if (in == null) {
                    throw new IllegalStateException("Missing resource " + RESOURCE);
                }
                shared = parse(new ObjectMapper().readTree(in));
            } catch (IOException failure) {
                throw new UncheckedIOException(failure);
            }
        }
        return shared;
    }

    static BtPathTable parse(JsonNode root) {
        Map<String, Term> terms = new HashMap<>();
        root.path("terms").fields().forEachRemaining(entry -> {
            JsonNode value = entry.getValue();
            terms.put(entry.getKey(), new Term(
                entry.getKey(),
                value.path("name").asText(""),
                value.path("cii").asText(null),
                value.path("ubl").asText(null),
                value.path("ublCreditNote").asText(null)));
        });
        return new BtPathTable(Map.copyOf(terms), orders(root.path("ciiOrder")), orders(root.path("ublOrder")));
    }

    private static Map<String, List<String>> orders(JsonNode node) {
        Map<String, List<String>> orders = new HashMap<>();
        node.fields().forEachRemaining(entry -> {
            List<String> names = new ArrayList<>();
            entry.getValue().forEach(name -> names.add(name.asText()));
            orders.put(entry.getKey(), List.copyOf(names));
        });
        return Map.copyOf(orders);
    }

    Optional<Term> term(String id) {
        return Optional.ofNullable(terms.get(id));
    }

    private Map<String, List<Term>> byPath;

    /**
     * The business term whose element sits at the given path, matched by local names from the root
     * ({@code Invoice, AccountingSupplierParty, Party, EndpointID} is BT-34) in any of the three
     * syntaxes. A path two terms share (BT-11 and BT-122 share one element) or that no term has gives
     * none; the prefixes and positions of a validator's location do not matter.
     */
    synchronized Optional<Term> termAtPath(List<String> localNames) {
        if (localNames == null || localNames.isEmpty()) {
            return Optional.empty();
        }
        if (byPath == null) {
            Map<String, List<Term>> index = new HashMap<>();
            for (Term term : terms.values()) {
                for (String path : new String[] {
                    term.path(Syntax.CII, false), term.path(Syntax.UBL, false), term.path(Syntax.UBL, true)}) {
                    String key = keyOf(steps(path).stream().map(Step::localName).toList());
                    if (!key.isEmpty()) {
                        List<Term> list = index.computeIfAbsent(key, ignored -> new ArrayList<>());
                        if (!list.contains(term)) {
                            list.add(term);
                        }
                    }
                }
            }
            byPath = index;
        }
        List<Term> found = byPath.getOrDefault(keyOf(localNames), List.of());
        return found.size() == 1 ? Optional.of(found.get(0)) : Optional.empty();
    }

    private static String keyOf(List<String> names) {
        return String.join("/", names);
    }

    /** The child element names of an element, in schema order; empty when the order is not known. */
    List<String> childOrder(Syntax syntax, String parentLocalName) {
        Map<String, List<String>> orders = syntax == Syntax.CII ? ciiOrder : ublOrder;
        return orders.getOrDefault(parentLocalName, List.of());
    }

    /**
     * The business term a finding is about, taken from its rule ID and then from its message
     * ({@code BR-FR-13_BT-34}, "... (BT-34) ..."). A finding that names no term, or several, has none.
     */
    static Optional<String> termIdOf(String code, String message) {
        Optional<String> fromCode = onlyTerm(code);
        return fromCode.isPresent() ? fromCode : onlyTerm(message);
    }

    /**
     * The business term a finding is about: by id as in {@link #termIdOf}, and when the rule ID and
     * the message carry no id, by the term's English name in the message ("Seller electronic address
     * MUST be provided"). A name inside a longer matched name does not count ("Seller address" in
     * "Seller electronic address" is not a second term); two different terms leave none.
     */
    Optional<String> termOf(String code, String message) {
        Optional<String> byId = termIdOf(code, message);
        if (byId.isPresent() || message == null || message.isBlank()) {
            return byId;
        }
        String text = message.toLowerCase(Locale.ROOT);
        List<Term> found = new ArrayList<>();
        for (Term term : terms.values()) {
            if (term.name().length() >= 6 && containsWords(text, term.name().toLowerCase(Locale.ROOT))) {
                found.add(term);
            }
        }
        found.removeIf(term -> found.stream().anyMatch(other -> other != term
            && other.name().length() > term.name().length()
            && other.name().toLowerCase(Locale.ROOT).contains(term.name().toLowerCase(Locale.ROOT))));
        return found.size() == 1 ? Optional.of(found.get(0).id()) : Optional.empty();
    }

    private static boolean containsWords(String text, String name) {
        int from = 0;
        while (true) {
            int at = text.indexOf(name, from);
            if (at < 0) {
                return false;
            }
            int end = at + name.length();
            boolean startsWord = at == 0 || !Character.isLetterOrDigit(text.charAt(at - 1));
            boolean endsWord = end == text.length() || !Character.isLetterOrDigit(text.charAt(end));
            if (startsWord && endsWord) {
                return true;
            }
            from = at + 1;
        }
    }

    private static Optional<String> onlyTerm(String text) {
        if (text == null) {
            return Optional.empty();
        }
        String found = null;
        Matcher matcher = BT.matcher(text);
        while (matcher.find()) {
            String id = "BT-" + Integer.parseInt(matcher.group(1));
            if (found != null && !found.equals(id)) {
                return Optional.empty();
            }
            found = id;
        }
        return Optional.ofNullable(found);
    }

    /** Splits a table path such as {@code /rsm:CrossIndustryInvoice/ram:ID} into its steps. */
    static List<Step> steps(String path) {
        List<Step> steps = new ArrayList<>();
        if (path == null) {
            return steps;
        }
        for (String part : path.split("/")) {
            if (part.isEmpty()) {
                continue;
            }
            Matcher matcher = STEP_NAME.matcher(part);
            if (!matcher.matches()) {
                return List.of();
            }
            steps.add(new Step(matcher.group(1), matcher.group(2)));
        }
        return steps;
    }
}
