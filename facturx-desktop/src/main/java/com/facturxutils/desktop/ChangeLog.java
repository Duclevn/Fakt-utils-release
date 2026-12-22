package com.facturxutils.desktop;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/**
 * What changed for users in each version, for the About page. The bundled text {@value #RESOURCE} is English in
 * every UI language, newest version first: a line with the version, then one "title :: description" line per change.
 */
final class ChangeLog {
    static final String RESOURCE = "/com/facturxutils/desktop/changelog.txt";
    private static final String SEPARATOR = " :: ";

    record Change(String title, String description) {
    }

    record Release(String version, List<Change> changes) {
        Release {
            changes = List.copyOf(changes);
        }
    }

    private ChangeLog() {
    }

    /** The versions in the order of the resource, or an empty list when this build has none. */
    static List<Release> load() {
        try (InputStream input = ChangeLog.class.getResourceAsStream(RESOURCE)) {
            return input == null ? List.of() : parse(new String(input.readAllBytes(), StandardCharsets.UTF_8));
        } catch (IOException failure) {
            return List.of();
        }
    }

    static List<Release> parse(String text) {
        List<Release> releases = new ArrayList<>();
        String version = null;
        List<Change> changes = new ArrayList<>();
        for (String line : text.lines().map(String::strip).filter(line -> !line.isEmpty()).toList()) {
            int separator = line.indexOf(SEPARATOR);
            if (separator >= 0) {
                changes.add(new Change(line.substring(0, separator), line.substring(separator + SEPARATOR.length())));
                continue;
            }
            if (version != null) {
                releases.add(new Release(version, changes));
                changes.clear();
            }
            version = line;
        }
        if (version != null) {
            releases.add(new Release(version, changes));
        }
        return List.copyOf(releases);
    }
}
