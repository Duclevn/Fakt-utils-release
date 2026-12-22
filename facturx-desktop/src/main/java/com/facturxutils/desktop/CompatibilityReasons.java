package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The core explains an invoice's process and endpoint support in English sentences, which this says in the UI
 * language. A reason is one or more of the sentences below, in order; anything else is shown as it is.
 */
final class CompatibilityReasons {
    private record Sentence(String key, Pattern english) {
    }

    private static final List<Sentence> SENTENCES = List.of(
        sentence("lookup.in.progress", "Participant lookup in progress."),
        sentence("unavailable", "Invoice document type or SMP lookup result is unavailable."),
        sentence("not.published", "The SMP does not publish the invoice document type."),
        sentence("inconclusive", "The SMP document-type result is inconclusive because one or more lookups failed."),
        sentence("business.process", "The invoice's business process (BT-23) {0} is not a Peppol transport process."),
        sentence("no.definition", "The matched document type has no bundled eDEC definition; allowed processes cannot be inferred."),
        sentence("deprecated", "The matched document type is deprecated but remains usable for existing documents."),
        sentence("wildcard", "The SMP registration is a Peppol Wildcard Scheme entry."),
        sentence("removed", "The matched Peppol document type is removed from the current eDEC code list; it cannot establish current compatibility."),
        sentence("abstract", "The matched Peppol document type is abstract and cannot be used as a concrete invoice type."),
        sentence("registration.removed", "The matched SMP document-type registration is removed from the current eDEC code list; it cannot establish current compatibility."),
        sentence("cannot.verify", "The concrete document type definition is unavailable, so the supplied process cannot be verified."),
        sentence("not.allowed", "The supplied process is not an allowed process for the matched document type; choose one of the allowed processes. Active allowed AS4 v2 processes: {0}."),
        sentence("metadata.unavailable", "The document type is published, but SMP process/endpoint metadata is unavailable."),
        sentence("unresolved", "The transport process is unresolved; select an allowed process."),
        sentence("no.allowed.set", "No authoritative allowed process set is available from the bundled eDEC definition."),
        sentence("active.processes", "Active allowed AS4 v2 processes: {0}."),
        sentence("no.endpoint.for.process", "The document type is published, but no endpoint advertises the requested allowed process."),
        sentence("no.active.endpoint", "The document type and process are published, but no active advertised Peppol AS4 v2 endpoint metadata is available."),
        sentence("supported", "The document type and requested process have active advertised Peppol AS4 v2 endpoint metadata."));

    private CompatibilityReasons() {
    }

    private static Sentence sentence(String key, String english) {
        String[] parts = english.split(Pattern.quote("{0}"), -1);
        String regex = parts.length == 1 ? Pattern.quote(english)
            // The value holds no sentence end of its own: process identifiers have dots but no dot and space.
            : Pattern.quote(parts[0]) + "(.+?)" + Pattern.quote(parts[1]) + (parts[1].equals(".") ? "(?= |$)" : "");
        return new Sentence("compatibility." + key, Pattern.compile(regex));
    }

    static String text(String reason) {
        if (reason == null || Messages.LANGUAGE.equals("en")) {
            return reason;
        }
        List<String> said = new ArrayList<>();
        int at = 0;
        while (at < reason.length()) {
            int start = at;
            for (Sentence sentence : SENTENCES) {
                Matcher matcher = sentence.english().matcher(reason).region(start, reason.length());
                if (matcher.lookingAt()) {
                    said.add(matcher.groupCount() == 0 ? Messages.text(sentence.key())
                        : Messages.text(sentence.key(), matcher.group(1)));
                    at = matcher.end();
                    break;
                }
            }
            if (at == start) {
                return reason;
            }
            while (at < reason.length() && reason.charAt(at) == ' ') {
                at++;
            }
        }
        return String.join(" ", said);
    }
}
