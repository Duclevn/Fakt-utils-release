package com.facturxutils.desktop;

import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.prefs.Preferences;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;

/** The last three invoice paths, in opening/saving order. All comparisons are lexical. */
final class RecentInvoices {
    static final int LIMIT = 3;
    /** The first 2.3.0 kept eight; the next change of the list forgets the others. */
    private static final int FORMER_LIMIT = 8;
    private static final String KEY = "recent-invoice-";
    private final Preferences preferences;
    private final ObservableList<Path> paths = FXCollections.observableArrayList();
    private final ObservableList<Path> view = FXCollections.unmodifiableObservableList(paths);

    RecentInvoices(Preferences preferences) {
        this.preferences = preferences;
        for (int i = 0; i < LIMIT; i++) {
            try {
                String stored = preferences.get(KEY + i, null);
                if (stored != null) {
                    Path path = Path.of(stored).normalize();
                    if (path.isAbsolute() && path.getFileName() != null && !paths.contains(path)) {
                        paths.add(path);
                    }
                }
            } catch (InvalidPathException ignored) {
                // Skip an unreadable entry without losing the others.
            } catch (SecurityException denied) {
                break;
            }
        }
    }

    ObservableList<Path> paths() {
        return view;
    }

    void remember(Path invoice) {
        Path path = invoice.toAbsolutePath().normalize();
        List<Path> updated = new ArrayList<>(paths);
        // Path.equals follows the platform, including case-insensitive Windows paths.
        updated.remove(path);
        updated.addFirst(path);
        paths.setAll(updated.subList(0, Math.min(LIMIT, updated.size())));
        persist();
    }

    void remove(Path path) {
        paths.remove(path.toAbsolutePath().normalize());
        persist();
    }

    void clear() {
        paths.clear();
        persist();
    }

    private void persist() {
        try {
            int slot = 0;
            for (Path path : paths) {
                String value = path.toString();
                // A path over the Preferences limit stays available for this session.
                if (value.length() <= Preferences.MAX_VALUE_LENGTH) {
                    preferences.put(KEY + slot++, value);
                }
            }
            while (slot < FORMER_LIMIT) {
                preferences.remove(KEY + slot++);
            }
        } catch (SecurityException ignored) {
            // History is optional. Opening and saving still succeed.
        }
    }
}
