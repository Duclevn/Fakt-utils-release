package com.facturxutils.core;

import java.util.Locale;
import java.util.Objects;
import java.util.regex.Pattern;

/**
 * One page of a Peppol Directory search: the text the user typed, an optional
 * country filter, an optional "receives Peppol BIS Billing invoices" filter and
 * the zero-based result page. The text is the only free input; it is sent to the
 * Directory as typed (with runs of white space collapsed).
 */
public record PeppolDirectoryQuery(String text, String countryCode, boolean billingInvoicesOnly, int pageIndex) {
    /** Results per page; the Directory's own default. */
    public static final int PAGE_SIZE = 20;
    /** The Directory serves at most this many results for one query. */
    public static final int MAX_RESULTS = 1_000;
    /** The last page the Directory serves for {@link #PAGE_SIZE} results per page. */
    public static final int MAX_PAGE_INDEX = MAX_RESULTS / PAGE_SIZE - 1;
    /** Longest search text, in characters. */
    public static final int MAX_TEXT_LENGTH = 200;

    private static final Pattern WHITE_SPACE = Pattern.compile("\\s+");
    private static final Pattern COUNTRY = Pattern.compile("[A-Z]{2}");
    private static final Pattern PARTICIPANT_ID_INPUT = Pattern.compile(
        "(?i)(iso6523-actorid-upis::)?\\s*\\d{4}\\s*:\\s*\\S+");

    public PeppolDirectoryQuery {
        text = normalizeText(text);
        if (text.isEmpty()) {
            throw new IllegalArgumentException("Type a name, a VAT number or a participant ID to search.");
        }
        if (text.length() > MAX_TEXT_LENGTH) {
            throw new IllegalArgumentException("The search text is longer than " + MAX_TEXT_LENGTH + " characters.");
        }
        for (int index = 0; index < text.length(); index++) {
            if (Character.isISOControl(text.charAt(index))) {
                throw new IllegalArgumentException("The search text contains a control character.");
            }
        }
        countryCode = countryCode == null ? "" : countryCode.strip().toUpperCase(Locale.ROOT);
        if (!countryCode.isEmpty() && !COUNTRY.matcher(countryCode).matches()) {
            throw new IllegalArgumentException("A country filter is a two-letter ISO 3166 code.");
        }
        if (pageIndex < 0 || pageIndex > MAX_PAGE_INDEX) {
            throw new IllegalArgumentException("The Directory serves result pages 0 to " + MAX_PAGE_INDEX + ".");
        }
    }

    /**
     * True when the input has the shape of a Peppol participant identifier (an
     * ISO 6523 code, a colon and a value, optionally after
     * {@code iso6523-actorid-upis::}): such input is looked up live, not searched.
     * Kept here, in a class with no network code, so the window can classify input
     * without loading the search client.
     */
    public static boolean looksLikeParticipantId(String input) {
        return input != null && PARTICIPANT_ID_INPUT.matcher(input.strip()).matches();
    }

    /** A first-page query for the text alone. */
    public PeppolDirectoryQuery(String text) {
        this(text, "", false, 0);
    }

    /** The same query one page further on. */
    public PeppolDirectoryQuery nextPage() {
        return new PeppolDirectoryQuery(text, countryCode, billingInvoicesOnly, pageIndex + 1);
    }

    /** Zero-based index of the first result this page asks for. */
    public int firstResultIndex() {
        return pageIndex * PAGE_SIZE;
    }

    private static String normalizeText(String value) {
        return WHITE_SPACE.matcher(Objects.requireNonNullElse(value, "")).replaceAll(" ").strip();
    }
}
