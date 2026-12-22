package com.facturxutils.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The libraries bundled in this build, for the About dialog's Dependencies tab. The list is
 * written at build time by the maven-dependency-plugin {@code list} goal into the class-path
 * resource {@value #RESOURCE}, so it describes exactly the libraries this version was built
 * with. A build without the resource shows a plain "not available" message instead.
 */
final class DependencyList {
    static final String RESOURCE = "/com/facturxutils/desktop/dependencies.txt";

    /** One bundled library: its Maven group, artifact name and version. */
    record Entry(String group, String name, String version) {
        /** {@code group:artifact:version}, the line "Copy list" puts on the clipboard. */
        String coordinates() {
            return group + ":" + name + ":" + version;
        }

        boolean matches(String filter) {
            if (filter == null || filter.isBlank()) {
                return true;
            }
            String haystack = coordinates().toLowerCase(Locale.ROOT);
            for (String word : filter.toLowerCase(Locale.ROOT).trim().split("\\s+")) {
                if (!haystack.contains(word)) {
                    return false;
                }
            }
            return true;
        }
    }

    private DependencyList() {
    }

    /** The bundled libraries, or an empty list when this build has no dependency list resource. */
    static List<Entry> load() {
        try (InputStream input = DependencyList.class.getResourceAsStream(RESOURCE)) {
            if (input == null) {
                return List.of();
            }
            return parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException | RuntimeException failure) {
            return List.of();
        }
    }

    /**
     * Reads the {@code dependency:list} output: {@code group:artifact:type[:classifier]:version:scope},
     * optionally followed by " -- module ...". Lines that are not coordinates (the header, blank lines)
     * are ignored. The result is sorted by group, then name, and has one entry per group, name and
     * version (JavaFX, for one, is listed once per platform classifier).
     */
    static List<Entry> parse(String text) {
        Set<Entry> found = new LinkedHashSet<>();
        for (String line : text.split("\\R")) {
            String trimmed = line.strip();
            int space = trimmed.indexOf(' ');
            String coordinates = space < 0 ? trimmed : trimmed.substring(0, space);
            String[] parts = coordinates.split(":");
            if (parts.length < 5) {
                continue;
            }
            // group:artifact:type[:classifier]:version:scope
            String version = parts[parts.length - 2];
            if (parts[0].isBlank() || parts[1].isBlank() || version.isBlank()) {
                continue;
            }
            found.add(new Entry(parts[0], parts[1], version));
        }
        List<Entry> entries = new ArrayList<>(found);
        entries.sort(Comparator.comparing((Entry entry) -> entry.group().toLowerCase(Locale.ROOT))
            .thenComparing(entry -> entry.name().toLowerCase(Locale.ROOT))
            .thenComparing(Entry::version));
        return List.copyOf(entries);
    }

    /** The "Copy list" text: one {@code group:artifact:version} line per library. */
    static String copyText(List<Entry> entries) {
        StringBuilder text = new StringBuilder();
        for (Entry entry : entries) {
            text.append(entry.coordinates()).append('\n');
        }
        return text.toString();
    }

    /** "146 libraries", "1 library", or "12 of 146 libraries" while a filter narrows the list. */
    static String countText(int shown, int total) {
        String count = Messages.text("count.libraries", total);
        return shown == total ? count : Messages.text("libraries.filtered", shown, count);
    }
}
