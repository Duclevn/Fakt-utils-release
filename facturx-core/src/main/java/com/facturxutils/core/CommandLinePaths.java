package com.facturxutils.core;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Finds the paths a command-line argument names when the code page lost some of its characters.
 *
 * <p>On Windows a Java program receives its arguments through the ANSI code page. A character
 * the code page lacks becomes its "best fit" look-alike ({@code 'Đ'} becomes {@code 'Ð'},
 * {@code 'ơ'} becomes {@code 'o'}) or {@code '?'} (CJK characters). Such a path is found again
 * one name at a time: a name is matched against the entries of its directory, where each
 * non-ASCII character of an entry may stand for any one character of the argument.
 */
public final class CommandLinePaths {
    /** More candidates than this already make an argument ambiguous; the search stops there. */
    private static final int MAX_CANDIDATES = 8;

    private CommandLinePaths() {
    }

    /**
     * True when this JVM received its arguments through a code page that can lose characters:
     * on Windows, unless its ANSI code page is UTF-8.
     */
    public static boolean argumentsMayLoseCharacters() {
        if (!System.getProperty("os.name", "").toLowerCase(Locale.ROOT).startsWith("windows")) {
            return false;
        }
        String encoding = System.getProperty("sun.jnu.encoding", "").toUpperCase(Locale.ROOT);
        return !(encoding.equals("UTF-8") || encoding.equals("UTF8") || encoding.equals("CP65001"));
    }

    /**
     * Every existing path the argument can name: the path as written and every path whose
     * non-ASCII characters the code page could have turned into the argument. One element
     * means the argument is certain; more mean it is ambiguous and no file should be guessed.
     * The search stops a little after {@value #MAX_CANDIDATES} candidates, so a long list is
     * only a lower bound.
     */
    public static List<Path> candidates(String argument) {
        if (argument == null || argument.isBlank()) {
            return List.of();
        }
        if (argument.startsWith("\\\\") || argument.startsWith("//")) {
            return asWrittenIfExists(argument); // A network path: its server and share names are not guessed.
        }
        try {
            String[] names = argument.split("[\\\\/]+", -1);
            List<Path> current = new ArrayList<>(1);
            int next;
            if (names.length > 0 && names[0].matches("[A-Za-z]:")) {
                current.add(Path.of(names[0] + "\\"));
                next = 1;
            } else if (names.length > 0 && names[0].isEmpty()) {
                Path root = Path.of("").toAbsolutePath().getRoot();
                if (root == null) {
                    return List.of();
                }
                current.add(root);
                next = 1;
            } else {
                current.add(Path.of("").toAbsolutePath());
                next = 0;
            }
            for (int index = next; index < names.length; index++) {
                String name = names[index];
                if (name.isEmpty() || name.equals(".")) {
                    continue;
                }
                List<Path> found = new ArrayList<>(2);
                for (Path directory : current) {
                    if (name.equals("..")) {
                        Path parent = directory.toAbsolutePath().normalize().getParent();
                        if (parent != null && !found.contains(parent)) {
                            found.add(parent);
                        }
                        continue;
                    }
                    if (!collectMatches(directory, name, found)) {
                        return List.copyOf(found);
                    }
                }
                if (found.isEmpty()) {
                    return List.of();
                }
                current = found;
            }
            return current.stream().map(path -> path.toAbsolutePath().normalize()).distinct().toList();
        } catch (InvalidPathException | SecurityException ignored) {
            return List.of();
        }
    }

    /** Adds the entries of the directory the name can stand for; false once there are too many. */
    private static boolean collectMatches(Path directory, String name, List<Path> found) {
        if (!Files.isDirectory(directory)) {
            return true;
        }
        boolean listedByName = false;
        try (DirectoryStream<Path> entries = Files.newDirectoryStream(directory)) {
            for (Path entry : entries) {
                String entryName = entry.getFileName().toString();
                boolean sameName = entryName.equalsIgnoreCase(name);
                listedByName |= sameName;
                if (sameName || matchesLostCharacters(name, entryName)) {
                    found.add(entry);
                    if (found.size() > MAX_CANDIDATES) {
                        return false;
                    }
                }
            }
        } catch (IOException | SecurityException unreadable) {
            // A directory that cannot be listed may still be entered: the name as written is tried below.
        }
        if (!listedByName) {
            // The name as written can exist without being listed: a Windows short (8.3) name such as
            // RUNNER~1 names a directory entry that a listing shows only by its long name.
            Path child = existingChild(directory, name);
            if (child != null && !found.contains(child)) {
                found.add(child);
            }
        }
        return found.size() <= MAX_CANDIDATES;
    }

    private static List<Path> asWrittenIfExists(String argument) {
        try {
            Path path = Path.of(argument);
            return Files.exists(path) ? List.of(path.toAbsolutePath().normalize()) : List.of();
        } catch (InvalidPathException | SecurityException ignored) {
            return List.of();
        }
    }

    /**
     * The regular file the argument names: the path as written when it is one, otherwise the
     * file found one name at a time, a name that does not exist being matched against the
     * entries of its directory and used only when exactly one entry matches.
     */
    public static Optional<Path> findFile(String argument) {
        if (argument == null || argument.isBlank()) {
            return Optional.empty();
        }
        try {
            Path literal = Path.of(argument).toAbsolutePath().normalize();
            if (Files.isRegularFile(literal)) {
                return Optional.of(literal);
            }
        } catch (InvalidPathException | SecurityException ignored) {
            // On Windows a '?' makes the path invalid: try the lost-character match below. Best fit
            // can also leave a pure ASCII path ("đơn" becomes "don"), so every argument is tried.
        }
        try {
            return resolveLostCharacters(argument);
        } catch (IOException | InvalidPathException | SecurityException ignored) {
            return Optional.empty();
        }
    }

    private static Optional<Path> resolveLostCharacters(String argument) throws IOException {
        if (argument.startsWith("\\\\") || argument.startsWith("//")) {
            return Optional.empty(); // A network path: its server and share names are not guessed.
        }
        String[] names = argument.split("[\\\\/]+", -1);
        Path current;
        int next;
        if (names.length > 0 && names[0].matches("[A-Za-z]:")) {
            current = Path.of(names[0] + "\\");
            next = 1;
        } else if (names.length > 0 && names[0].isEmpty()) {
            current = Path.of("").toAbsolutePath().getRoot();
            if (current == null) {
                return Optional.empty();
            }
            next = 1;
        } else {
            current = Path.of("").toAbsolutePath();
            next = 0;
        }
        for (int index = next; index < names.length; index++) {
            String name = names[index];
            if (name.isEmpty()) {
                continue;
            }
            Path exact = existingChild(current, name);
            if (exact != null) {
                current = exact;
                continue;
            }
            List<Path> matches = new ArrayList<>(2);
            try (DirectoryStream<Path> entries = Files.newDirectoryStream(current)) {
                for (Path entry : entries) {
                    if (matchesLostCharacters(name, entry.getFileName().toString())) {
                        matches.add(entry);
                        if (matches.size() > 1) {
                            return Optional.empty(); // Ambiguous: never open a guessed file.
                        }
                    }
                }
            }
            if (matches.isEmpty()) {
                return Optional.empty();
            }
            current = matches.getFirst();
        }
        Path path = current.toAbsolutePath().normalize();
        return Files.isRegularFile(path) ? Optional.of(path) : Optional.empty();
    }

    private static Path existingChild(Path directory, String name) {
        try {
            Path child = directory.resolve(name);
            return Files.exists(child) ? child : null;
        } catch (InvalidPathException exception) {
            return null; // A '?' is never part of a Windows name.
        }
    }

    /**
     * True when {@code name} can be what the code page turned into {@code pattern}: a non-ASCII
     * character of {@code name} may stand for any one character of {@code pattern} (its best-fit
     * look-alike, or {@code '?'}, which may also stand for a surrogate pair), and every other
     * character is the same, ignoring case as Windows does.
     */
    public static boolean matchesLostCharacters(String pattern, String name) {
        // Positions in the name that the pattern read so far can reach. One pass per pattern
        // character keeps this linear in each length; the former recursion tried the same pairs
        // of positions again and took exponential time on a long name of non-ASCII characters.
        int length = name.length();
        boolean[] reached = new boolean[length + 1];
        reached[0] = true;
        for (int at = 0; at < pattern.length(); at++) {
            char expected = pattern.charAt(at);
            boolean[] next = new boolean[length + 1];
            boolean any = false;
            for (int position = 0; position < length; position++) {
                if (!reached[position]) {
                    continue;
                }
                char actual = name.charAt(position);
                if (actual >= 0x80 || sameIgnoringCase(expected, actual)) {
                    next[position + 1] = true;
                    any = true;
                }
                if (expected == '?' && Character.isHighSurrogate(actual) && position + 1 < length
                    && Character.isLowSurrogate(name.charAt(position + 1))) {
                    next[position + 2] = true;
                    any = true;
                }
            }
            if (!any) {
                return false;
            }
            reached = next;
        }
        return reached[length];
    }

    /** Only the complete path as written may replace an existing output. */
    public static boolean namesExactly(String argument, Path path) {
        if (argument == null || argument.isBlank() || path == null || path.getFileName() == null) {
            return false;
        }
        try {
            return Path.of(argument).toAbsolutePath().normalize().equals(path.toAbsolutePath().normalize());
        } catch (InvalidPathException invalid) {
            return false;
        }
    }

    private static boolean sameIgnoringCase(char left, char right) {
        return left == right
            || Character.toUpperCase(left) == Character.toUpperCase(right)
            || Character.toLowerCase(left) == Character.toLowerCase(right);
    }
}
