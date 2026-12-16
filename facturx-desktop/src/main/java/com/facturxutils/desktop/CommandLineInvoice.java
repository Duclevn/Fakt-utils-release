package com.facturxutils.desktop;

import com.facturxutils.core.CommandLinePaths;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Finds the invoice named on the command line, for example by a double-click in Explorer.
 *
 * <p>An argument whose characters the Windows code page lost is found again by
 * {@link CommandLinePaths#findFile(String)}, which never guesses between several matches.
 */
final class CommandLineInvoice {
    private CommandLineInvoice() {
    }

    /** The invoice to open, or else the first invoice argument that named no file. */
    record Result(Optional<Path> invoice, Optional<String> notFound) {
    }

    /** The first argument that names an existing .pdf or .xml file; other arguments are ignored. */
    static Result find(List<String> arguments) {
        String notFound = null;
        for (String raw : arguments == null ? List.<String>of() : arguments) {
            String argument = raw == null ? "" : raw.strip();
            String lower = argument.toLowerCase(Locale.ROOT);
            if (!lower.endsWith(".pdf") && !lower.endsWith(".xml")) {
                continue;
            }
            Optional<Path> invoice = resolve(argument);
            if (invoice.isPresent()) {
                return new Result(invoice, Optional.empty());
            }
            if (notFound == null) {
                notFound = argument;
            }
        }
        return new Result(Optional.empty(), Optional.ofNullable(notFound));
    }

    /** The regular file the argument names, finding lost characters again where needed. */
    static Optional<Path> resolve(String argument) {
        return CommandLinePaths.findFile(argument);
    }

    static boolean matchesLostCharacters(String pattern, String name) {
        return CommandLinePaths.matchesLostCharacters(pattern, name);
    }
}
