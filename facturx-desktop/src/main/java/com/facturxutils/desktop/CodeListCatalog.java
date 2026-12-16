package com.facturxutils.desktop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeSet;

/**
 * The OpenPeppol eDEC code lists the Tools menu shows, read from the copies bundled with the
 * application (JSON, version {@value #VERSION}, released {@value #RELEASE_DATE}). Nothing here
 * touches the network: a newer release is bundled with a newer application version.
 *
 * <p>Each list becomes rows with the same shape: a code to copy, a name, a state, the cells of its
 * table, the facets it can be filtered by, and the details shown for the selected row. Document
 * types and processes are linked both ways: a document type names its processes, and a process
 * lists the document types that use it.</p>
 */
final class CodeListCatalog {
    static final String VERSION = "9.8";
    static final String RELEASE_DATE = "2026-11-26";
    static final String SOURCE_URL = "https://docs.peppol.eu/edelivery/codelists/";
    private static final String RESOURCE_DIR = "/com/facturxutils/desktop/codelists/";

    static final String DOCUMENT_TYPES = "document-types";
    static final String PARTICIPANT_SCHEMES = "participant-identifier-schemes";
    static final String PROCESSES = "processes";
    static final String TRANSPORT_PROFILES = "transport-profiles";
    static final String SPIS_USE_CASES = "spis-use-cases";

    enum State {
        ACTIVE("Active", "May be used."),
        DEPRECATED("Deprecated", "Do not use for new documents; it is still accepted until it is removed."),
        REMOVED("Removed", "No longer accepted in the Peppol network.");

        private final String label;
        private final String meaning;

        State(String label, String meaning) {
            this.label = label;
            this.meaning = meaning;
        }

        String label() {
            return label;
        }

        String meaning() {
            return meaning;
        }

        static State of(String value) {
            return switch (value == null ? "" : value.strip().toLowerCase(Locale.ROOT)) {
                case "deprecated" -> DEPRECATED;
                case "removed" -> REMOVED;
                default -> ACTIVE;
            };
        }
    }

    /** A link from a detail to a row of another list: selecting it shows that list filtered by {@code query}. */
    record Link(String text, String listId, String query) {
    }

    /** One labelled value of the details; {@code monospace} marks identifiers, {@code links} other rows. */
    record Detail(String label, String value, boolean monospace, List<Link> links) {
        Detail {
            value = value == null ? "" : value;
            links = List.copyOf(links);
        }

        static Detail text(String label, String value) {
            return new Detail(label, value, false, List.of());
        }

        static Detail code(String label, String value) {
            return new Detail(label, value, true, List.of());
        }
    }

    record Column(String key, String header, double width, boolean monospace) {
    }

    record Facet(String key, String label) {
    }

    record Entry(String code, String name, State state, Map<String, String> cells, List<Detail> details,
        String searchText) {
        Entry {
            cells = Map.copyOf(cells);
            details = List.copyOf(details);
        }

        String cell(String key) {
            return cells.getOrDefault(key, "");
        }
    }

    record CodeList(String id, String title, String description, List<Column> columns, List<Facet> facets,
        List<Entry> entries) {
        CodeList {
            columns = List.copyOf(columns);
            facets = List.copyOf(facets);
            // Active rows first, then deprecated, then removed; the published order within each state.
            entries = entries.stream()
                .sorted(java.util.Comparator.comparingInt((Entry entry) -> entry.state().ordinal()))
                .toList();
        }

        /** The facet's values, sorted, for its filter. */
        List<String> facetValues(Facet facet) {
            TreeSet<String> values = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
            for (Entry entry : entries) {
                String value = entry.cell(facet.key());
                if (!value.isBlank()) {
                    values.add(value);
                }
            }
            return List.copyOf(values);
        }
    }

    /**
     * How a facet value reads in its filter: a country code carries its name ("DE - Germany"), any
     * other value is shown as it is. Filtering still compares the cell, not this text.
     */
    static String facetDisplay(Facet facet, String value) {
        return "country".equals(facet.key()) ? CountryNames.label(value) : value;
    }

    private static volatile List<CodeList> shared;

    private CodeListCatalog() {
    }

    static List<CodeList> load() {
        List<CodeList> current = shared;
        if (current == null) {
            synchronized (CodeListCatalog.class) {
                if (shared == null) {
                    shared = read();
                }
                current = shared;
            }
        }
        return current;
    }

    private static List<CodeList> read() {
        ObjectMapper mapper = new ObjectMapper();
        JsonNode documentTypes = resource(mapper, DOCUMENT_TYPES);
        JsonNode processes = resource(mapper, PROCESSES);
        return List.of(
            documentTypes(documentTypes),
            participantSchemes(resource(mapper, PARTICIPANT_SCHEMES)),
            processes(processes, documentTypes),
            transportProfiles(resource(mapper, TRANSPORT_PROFILES)),
            spisUseCases(resource(mapper, SPIS_USE_CASES)));
    }

    private static JsonNode resource(ObjectMapper mapper, String id) {
        String path = RESOURCE_DIR + id + "-v" + VERSION + ".json";
        try (InputStream input = CodeListCatalog.class.getResourceAsStream(path)) {
            if (input == null) {
                throw new IllegalStateException("The code list " + path + " is missing from the application.");
            }
            JsonNode root = mapper.readTree(input);
            if (!VERSION.equals(root.path("version").asText())) {
                throw new IllegalStateException("The code list " + path + " is not version " + VERSION + ".");
            }
            return root.path("values");
        } catch (IOException exception) {
            throw new IllegalStateException("Could not read the code list " + path + ".", exception);
        }
    }

    private static CodeList documentTypes(JsonNode values) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : values) {
            String scheme = text(node, "scheme");
            String value = text(node, "value");
            List<Link> processLinks = new ArrayList<>();
            for (JsonNode process : node.path("process-ids")) {
                String processId = text(process, "value");
                String processScheme = text(process, "scheme");
                processLinks.add(new Link(processScheme + "::" + processId, PROCESSES, processId));
            }
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("name", text(node, "name"));
            cells.put("category", text(node, "category"));
            cells.put("community", text(node, "domain-community"));
            cells.put("bis", text(node, "bis-version"));
            cells.put("state", State.of(text(node, "state")).label());
            cells.put("since", text(node, "initial-release"));
            List<Detail> details = new ArrayList<>();
            details.add(Detail.code("Identifier", value));
            details.add(Detail.code("Scheme", scheme));
            details.add(Detail.code("Full identifier", scheme + "::" + value));
            details.add(new Detail("Processes", processLinks.isEmpty() ? "None" : "", true, processLinks));
            details.add(Detail.text("Category", text(node, "category")));
            details.add(Detail.text("Community", text(node, "domain-community")));
            details.add(Detail.text("BIS version", text(node, "bis-version")));
            details.add(Detail.text("Abstract", yesNo(node, "abstract")));
            details.add(Detail.text("Issued by OpenPeppol", yesNo(node, "issued-by-openpeppol")));
            addLifecycle(details, node);
            details.add(Detail.text("Comment", text(node, "comment")));
            entries.add(entry(value, text(node, "name"), text(node, "state"), cells, details));
        }
        return new CodeList(DOCUMENT_TYPES, "Document types",
            "The document type identifiers a Peppol message may carry, with the processes each belongs to.",
            List.of(
                new Column("name", "Name", 300, false),
                new Column("category", "Category", 150, false),
                new Column("community", "Community", 120, false),
                new Column("bis", "BIS", 60, false),
                new Column("state", "State", 100, false),
                new Column("since", "Since", 70, false)),
            List.of(new Facet("category", "Category"), new Facet("community", "Community")),
            entries);
    }

    private static CodeList participantSchemes(JsonNode values) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : values) {
            String icd = text(node, "iso6523");
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("icd", icd);
            cells.put("schemeid", text(node, "schemeid"));
            cells.put("name", text(node, "scheme-name"));
            cells.put("country", text(node, "country"));
            cells.put("state", State.of(text(node, "state")).label());
            List<Detail> details = new ArrayList<>();
            details.add(Detail.code("ICD (ISO 6523)", icd));
            details.add(Detail.code("Scheme ID", text(node, "schemeid")));
            details.add(Detail.code("Participant identifier", "iso6523-actorid-upis::" + icd + ":…"));
            details.add(Detail.text("Country", CountryNames.label(text(node, "country"))));
            details.add(Detail.text("Issuing agency", text(node, "issuing-agency")));
            details.add(Detail.text("Structure", text(node, "structure")));
            details.add(Detail.text("Display", text(node, "display")));
            details.add(Detail.code("Examples", text(node, "examples")));
            details.add(Detail.code("Validation rules", text(node, "validation-rules")));
            details.add(Detail.text("Usage", text(node, "usage")));
            details.add(Detail.text("Registrable in SMP", yesNo(node, "registrable")));
            addLifecycle(details, node);
            entries.add(entry(icd, text(node, "scheme-name"), text(node, "state"), cells, details));
        }
        return new CodeList(PARTICIPANT_SCHEMES, "Participant identifier schemes",
            "The ISO 6523 schemes (ICD) a Peppol participant identifier may use, such as 0009 (SIRET) or 0208 (Belgian KBO).",
            List.of(
                new Column("icd", "ICD", 70, true),
                new Column("schemeid", "Scheme ID", 140, true),
                new Column("name", "Name", 340, false),
                new Column("country", "Country", 100, false),
                new Column("state", "State", 100, false)),
            List.of(new Facet("country", "Country")),
            entries);
    }

    private static CodeList processes(JsonNode values, JsonNode documentTypes) {
        Map<String, List<Link>> usedBy = new LinkedHashMap<>();
        for (JsonNode documentType : documentTypes) {
            for (JsonNode process : documentType.path("process-ids")) {
                String key = text(process, "scheme") + "::" + text(process, "value");
                usedBy.computeIfAbsent(key, ignored -> new ArrayList<>()).add(new Link(
                    text(documentType, "name"), DOCUMENT_TYPES, text(documentType, "value")));
            }
        }
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : values) {
            String scheme = text(node, "scheme");
            String value = text(node, "value");
            List<Link> documents = usedBy.getOrDefault(scheme + "::" + value, List.of());
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("value", value);
            cells.put("scheme", scheme);
            cells.put("used", Integer.toString(documents.size()));
            cells.put("state", State.of(text(node, "state")).label());
            List<Detail> details = new ArrayList<>();
            details.add(Detail.code("Identifier", value));
            details.add(Detail.code("Scheme", scheme));
            details.add(Detail.code("Full identifier", scheme + "::" + value));
            details.add(new Detail("Used by " + documents.size() + " document "
                + (documents.size() == 1 ? "type" : "types"), documents.isEmpty() ? "None" : "", false, documents));
            entries.add(entry(value, value, text(node, "state"), cells, details));
        }
        return new CodeList(PROCESSES, "Processes",
            "The process identifiers a document type is exchanged in, such as the Peppol BIS Billing 3.0 process.",
            List.of(
                new Column("value", "Identifier", 420, true),
                new Column("scheme", "Scheme", 150, true),
                new Column("used", "Document types", 110, false),
                new Column("state", "State", 100, false)),
            List.of(new Facet("scheme", "Scheme")),
            entries);
    }

    private static CodeList transportProfiles(JsonNode values) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : values) {
            String id = text(node, "profile-id");
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("protocol", text(node, "protocol"));
            cells.put("version", text(node, "profile-version"));
            cells.put("id", id);
            cells.put("state", State.of(text(node, "state")).label());
            cells.put("since", text(node, "initial-release"));
            List<Detail> details = new ArrayList<>();
            details.add(Detail.code("Profile ID", id));
            details.add(Detail.text("Protocol", text(node, "protocol")));
            details.add(Detail.text("Profile version", text(node, "profile-version")));
            addLifecycle(details, node);
            details.add(Detail.text("Comment", text(node, "comment")));
            entries.add(entry(id, text(node, "protocol") + " " + text(node, "profile-version"),
                text(node, "state"), cells, details));
        }
        return new CodeList(TRANSPORT_PROFILES, "Transport profiles",
            "The transport protocols an access point may publish in an SMP endpoint.",
            List.of(
                new Column("protocol", "Protocol", 90, false),
                new Column("version", "Version", 80, false),
                new Column("id", "Profile ID", 300, true),
                new Column("state", "State", 100, false),
                new Column("since", "Since", 70, false)),
            List.of(),
            entries);
    }

    private static CodeList spisUseCases(JsonNode values) {
        List<Entry> entries = new ArrayList<>();
        for (JsonNode node : values) {
            String id = text(node, "use-case-id");
            Map<String, String> cells = new LinkedHashMap<>();
            cells.put("id", id);
            cells.put("state", State.of(text(node, "state")).label());
            cells.put("since", text(node, "initial-release"));
            cells.put("comment", text(node, "comment"));
            List<Detail> details = new ArrayList<>();
            details.add(Detail.code("Use case ID", id));
            addLifecycle(details, node);
            details.add(Detail.text("Comment", text(node, "comment")));
            entries.add(entry(id, id, text(node, "state"), cells, details));
        }
        return new CodeList(SPIS_USE_CASES, "SPIS use cases",
            "The use case identifiers of the Service Provider Identification Scheme (SPIS).",
            List.of(
                new Column("id", "Use case ID", 120, true),
                new Column("state", "State", 100, false),
                new Column("since", "Since", 70, false),
                new Column("comment", "Comment", 200, false)),
            List.of(),
            entries);
    }

    private static void addLifecycle(List<Detail> details, JsonNode node) {
        details.add(Detail.text("Since release", text(node, "initial-release")));
        details.add(Detail.text("Deprecated in release", text(node, "deprecation-release")));
        details.add(Detail.text("Removal date", text(node, "removal-date")));
    }

    private static Entry entry(String code, String name, String state, Map<String, String> cells,
        List<Detail> details) {
        StringBuilder search = new StringBuilder();
        for (String cell : cells.values()) {
            search.append(cell).append('\n');
        }
        for (Detail detail : details) {
            search.append(detail.value()).append('\n');
            for (Link link : detail.links()) {
                search.append(link.text()).append('\n');
            }
        }
        List<Detail> shown = details.stream()
            .filter(detail -> !detail.value().isBlank() || !detail.links().isEmpty())
            .toList();
        return new Entry(code, name, State.of(state), cells, shown, search.toString().toLowerCase(Locale.ROOT));
    }

    /**
     * True when every word of {@code query} is in the row (case-insensitive); a blank query matches
     * every row.
     */
    static boolean matches(Entry entry, String query) {
        if (query == null || query.isBlank()) {
            return true;
        }
        for (String word : query.toLowerCase(Locale.ROOT).strip().split("\\s+")) {
            if (!entry.searchText().contains(word)) {
                return false;
            }
        }
        return true;
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asText().strip();
    }

    private static String yesNo(JsonNode node, String field) {
        JsonNode value = node.get(field);
        return value == null || value.isNull() ? "" : value.asBoolean() ? "Yes" : "No";
    }
}
