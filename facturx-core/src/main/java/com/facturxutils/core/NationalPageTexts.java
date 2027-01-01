package com.facturxutils.core;

import com.facturxutils.core.internal.VisualizationLabels;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.FormatStyle;
import java.util.Locale;
import java.util.Properties;

/**
 * What Visualize from XML calls the fields and codes of a national format, in one language, from
 * {@code national-labels*.properties}. A field without a name there goes by its name in the XML, so every field can be
 * shown, translated or not.
 */
final class NationalPageTexts {
    private final Properties texts;
    private final Locale locale;
    private final String format;

    /** @param format the country prefix of the format's keys: at, it or pl */
    NationalPageTexts(Locale language, String format) {
        String code = VisualizationLabels.languageOf(language);
        this.texts = load(code);
        this.locale = VisualizationLabels.localeOf(code);
        this.format = format;
    }

    static Properties load(String language) {
        String file = "national-labels" + (language.equals("en") ? "" : "_" + language) + ".properties";
        try (InputStream input = NationalPageTexts.class.getResourceAsStream(file)) {
            if (input == null) {
                throw new IOException(file + " is missing from the application.");
            }
            Properties texts = new Properties();
            texts.load(new InputStreamReader(input, StandardCharsets.UTF_8));
            return texts;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** A text for all formats. */
    String common(String key) {
        return texts.getProperty("all." + key, key);
    }

    /** The name of a field, or its name in the XML. */
    String field(String name) {
        return texts.getProperty(format + "." + name, name);
    }

    /** What a code of that field means followed by the code, or the code alone. */
    String value(String field, String code) {
        String name = meaning(field, code);
        return name.isEmpty() ? code : name + " (" + code + ")";
    }

    /** What a code of that field means, or empty. */
    String meaning(String field, String code) {
        return texts.getProperty(format + "." + field + "." + code.replace(' ', '_'), "");
    }

    String date(LocalDate date) {
        return date == null ? "" : DateTimeFormatter.ofLocalizedDate(FormatStyle.MEDIUM).withLocale(locale).format(date);
    }

    /** A number with its own digits, save zeros after the second decimal, and the decimal sign of the language. */
    String number(BigDecimal number) {
        if (number == null) {
            return "";
        }
        int decimals = Math.max(0, number.stripTrailingZeros().scale());
        NumberFormat numbers = NumberFormat.getNumberInstance(locale);
        numbers.setMinimumFractionDigits(Math.max(decimals, Math.min(2, number.scale())));
        numbers.setMaximumFractionDigits(Math.max(decimals, 2));
        return numbers.format(number);
    }

    String money(BigDecimal amount, String currency) {
        return amount == null ? "" : (currency + " " + number(amount)).strip();
    }
}
