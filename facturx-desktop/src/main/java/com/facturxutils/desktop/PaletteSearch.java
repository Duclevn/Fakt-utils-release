package com.facturxutils.desktop;

import com.facturxutils.desktop.CodeListCatalog.CodeList;
import com.facturxutils.desktop.CodeListCatalog.Entry;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * What the command palette lists for a text. Plain text finds commands, {@code #} searches the bundled
 * Peppol code lists and {@code @} prepares one Peppol lookup or Directory search. Listing never runs
 * anything and never touches the network; only the row the user runs does.
 */
final class PaletteSearch {
    /** The most code-list rows shown for one text; the code lists page shows them all. */
    static final int CODE_LIMIT = 50;
    private static final int RECENT_LIMIT = 5;
    /** A longer code (a document type or process identifier) gives its place in the row to the name. */
    private static final int SHORT_CODE = 24;

    /**
     * A command of the palette. {@code unavailable} gives the reason it cannot run now, or null;
     * {@code shortcut} its keys, or an empty text.
     */
    record Command(String id, String title, String keywords, Supplier<String> shortcut, Supplier<String> unavailable,
        Runnable run) {
    }

    /** One line of the palette. {@code reason} is why it cannot run, or null when it can. */
    record Row(String title, String detail, String shortcut, String reason, Runnable run) {
        boolean available() {
            return reason == null;
        }

        /** The whole line in words, for a screen reader. */
        String spoken() {
            StringBuilder text = new StringBuilder(title);
            for (String part : List.of(detail, shortcut, available() ? "" : "unavailable: " + reason)) {
                if (!part.isEmpty()) {
                    text.append(", ").append(part);
                }
            }
            return text.toString();
        }
    }

    /** The rows for a text, and what to say when there are none. */
    record Result(List<Row> rows, String message) {
    }

    private record CommandMatch(Command command, Row row, int score) {
    }

    private record CodeMatch(CodeList list, Entry entry, int rank) {
    }

    private final List<Command> commands;
    private final Supplier<List<CodeList>> codeLists;
    private final BiConsumer<String, String> openCode;
    private final Consumer<String> searchPeppol;
    /** The commands run in this session, the latest first. Nothing is stored. */
    private final List<String> recent = new ArrayList<>();

    /** {@code openCode} takes a list's id and a code; {@code searchPeppol} the text to look up or search. */
    PaletteSearch(List<Command> commands, Supplier<List<CodeList>> codeLists, BiConsumer<String, String> openCode,
        Consumer<String> searchPeppol) {
        this.commands = List.copyOf(commands);
        this.codeLists = codeLists;
        this.openCode = openCode;
        this.searchPeppol = searchPeppol;
    }

    Result find(String input) {
        String text = input == null ? "" : input.strip();
        if (text.startsWith("#")) {
            return codes(text.substring(1).strip());
        }
        if (text.startsWith("@")) {
            return peppol(text.substring(1).strip());
        }
        // VS Code's own prefix for commands is accepted, out of habit.
        return commands(text.startsWith(">") ? text.substring(1).strip() : text);
    }

    private Result commands(String query) {
        List<CommandMatch> matches = new ArrayList<>();
        for (Command command : commands) {
            int score = score(command, query);
            if (score > 0) {
                matches.add(new CommandMatch(command, row(command), score));
            }
        }
        if (matches.isEmpty()) {
            // Letters in order ("vldt" for Validate) help only when nothing matches better.
            for (Command command : commands) {
                if (inOrder(command.title(), query)) {
                    matches.add(new CommandMatch(command, row(command), 1));
                }
            }
        }
        // Keep a list of themes in menu order, including the theme in use. Other searches rank by
        // match, availability and recency.
        if (!matches.stream().allMatch(match -> match.command().id().startsWith("Theme: "))) {
            matches.sort(Comparator.comparingInt((CommandMatch match) -> -match.score())
                .thenComparing(match -> !match.row().available())
                .thenComparingInt(match -> recency(match.command())));
        }
        return new Result(matches.stream().map(CommandMatch::row).toList(),
            "No command matches. Start with # for a Peppol code, or @ to search Peppol.");
    }

    private Row row(Command command) {
        return new Row(command.title(), "", command.shortcut().get(), command.unavailable().get(), () -> {
            recent.remove(command.id());
            recent.addFirst(command.id());
            command.run().run();
        });
    }

    private int recency(Command command) {
        int index = recent.indexOf(command.id());
        return index < 0 ? RECENT_LIMIT : Math.min(index, RECENT_LIMIT);
    }

    /** 0 when a word of the query is missing; a word that starts the title counts most. */
    private static int score(Command command, String query) {
        if (query.isEmpty()) {
            return 1;
        }
        String title = command.title().toLowerCase(Locale.ROOT);
        List<String> titleWords = words(title);
        List<String> keywords = words(command.keywords());
        List<String> wanted = words(query);
        int total = 0;
        for (String word : wanted) {
            int best = titleWords.getFirst().startsWith(word) ? 100
                : titleWords.stream().anyMatch(part -> part.startsWith(word)) ? 60
                : keywords.stream().anyMatch(part -> part.startsWith(word)) ? 30
                : word.length() > 1 && title.contains(word) ? 20 : 0;
            if (best == 0) {
                return 0;
            }
            total += best;
        }
        return total;
    }

    private static List<String> words(String text) {
        return Arrays.stream(text.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+"))
            .filter(word -> !word.isEmpty())
            .toList();
    }

    private static boolean inOrder(String title, String query) {
        String text = title.toLowerCase(Locale.ROOT);
        String letters = query.toLowerCase(Locale.ROOT).replaceAll("\\s+", "");
        int from = 0;
        for (int i = 0; i < letters.length(); i++) {
            int at = text.indexOf(letters.charAt(i), from);
            if (at < 0) {
                return false;
            }
            from = at + 1;
        }
        return letters.length() > 1;
    }

    private Result codes(String query) {
        if (query.isEmpty()) {
            return new Result(List.of(), "Type a code or a name from the Peppol code lists, such as #0225 or #siret.");
        }
        String lower = query.toLowerCase(Locale.ROOT);
        List<CodeMatch> matches = new ArrayList<>();
        try {
            for (CodeList list : codeLists.get()) {
                for (Entry entry : list.entries()) {
                    if (CodeListCatalog.matches(entry, query)) {
                        matches.add(new CodeMatch(list, entry, rank(entry, lower)));
                    }
                }
            }
        } catch (RuntimeException failure) {
            return new Result(List.of(), "The code lists could not be read: " + failure.getMessage());
        }
        return new Result(matches.stream()
            .sorted(Comparator.comparingInt(CodeMatch::rank))
            .limit(CODE_LIMIT)
            .map(match -> codeRow(match.list(), match.entry()))
            .toList(), "No code matches in the Peppol code lists.");
    }

    private static int rank(Entry entry, String query) {
        String code = entry.code().toLowerCase(Locale.ROOT);
        return code.equals(query) ? 0
            : code.startsWith(query) ? 1
            : entry.name().toLowerCase(Locale.ROOT).contains(query) ? 2 : 3;
    }

    private Row codeRow(CodeList list, Entry entry) {
        boolean named = !entry.name().isBlank() && !entry.name().equals(entry.code());
        String title = !named ? entry.code()
            : entry.code().length() <= SHORT_CODE ? entry.code() + " · " + entry.name() : entry.name();
        String state = entry.state() == CodeListCatalog.State.ACTIVE ? "" : " · " + entry.state().label();
        return new Row(title, list.title() + state, "", null, () -> openCode.accept(list.id(), entry.code()));
    }

    private Result peppol(String query) {
        if (query.isEmpty()) {
            return new Result(List.of(),
                "Type a participant ID, a company name or a VAT number. Nothing is sent until you press Enter.");
        }
        String title = LookupPage.isSearchText(query)
            ? "Search the Peppol Directory for “" + query + "”"
            : "Look up " + query + " in Peppol";
        return new Result(List.of(new Row(title, "Sent when you press Enter", "", null,
            () -> searchPeppol.accept(query))), "");
    }
}
