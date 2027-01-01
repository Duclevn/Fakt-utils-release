package com.facturxutils.core.internal;

import com.helger.phlox.api.i18n.DefaultPhloxLabelResolver;
import com.helger.phlox.api.i18n.IPhloxLabelResolver;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.text.DecimalFormatSymbols;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * What Visualize from XML says in one language: the texts of the app's own template and the code names that phlox
 * has in English only, from {@code visualization-labels*.properties}, and phlox's own names for everything else.
 */
public final class VisualizationLabels implements IPhloxLabelResolver {
    /** The languages of the desktop. Any other one gets English. */
    static final List<String> LANGUAGES = List.of("en", "fr", "de", "es", "nl");
    /** The footer's note that names the program. */
    static final String MADE_WITH = "app.made.with";

    /** The template's "code list" for a plain number, which phlox prints with a decimal point in every language. */
    private static final String NUMBER = "number";

    private final Locale locale;
    private final Properties texts;
    private final boolean namesProgram;
    private final boolean unitedArabEmirates;

    VisualizationLabels(Locale language, boolean namesProgram, boolean unitedArabEmirates) {
        String code = languageOf(language);
        this.locale = localeOf(code);
        this.texts = load(code);
        this.namesProgram = namesProgram;
        this.unitedArabEmirates = unitedArabEmirates;
    }

    /** The language of the pages for a language of the user: the same, or English when the app has no such language. */
    public static String languageOf(Locale language) {
        return language != null && LANGUAGES.contains(language.getLanguage()) ? language.getLanguage() : "en";
    }

    /** English dates and amounts are written the British way: 29 Dec 2026. */
    public static Locale localeOf(String code) {
        return code.equals("en") ? Locale.UK : Locale.forLanguageTag(code);
    }

    /** Has the template say something else for one invoice. */
    void rename(Map<String, String> labels) {
        labels.forEach(texts::setProperty);
    }

    static Properties load(String language) {
        String file = "visualization-labels" + (language.equals("en") ? "" : "_" + language) + ".properties";
        try (InputStream input = VisualizationLabels.class.getResourceAsStream(file)) {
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

    Locale locale() {
        return locale;
    }

    /** A text of the app's own, or {@code fallback} when there is none for the key. */
    String text(String key, String fallback) {
        return texts.getProperty(key, fallback);
    }

    @Override
    public String getLabel(String key, Locale requested) {
        if (MADE_WITH.equals(key) && !namesProgram) {
            return "";
        }
        String text = texts.getProperty(key);
        return text == null ? DefaultPhloxLabelResolver.INSTANCE.getLabel(key, requested) : text;
    }

    @Override
    public String getCodeLabel(String list, String code, Locale requested) {
        if (NUMBER.equals(list)) {
            // The digits stay as the invoice has them; a German reader would take 1.000 for a thousand.
            // phlox hands over BigDecimal.toString(), which writes 0.0000001 as 1E-7.
            return new BigDecimal(code).toPlainString()
                .replace('.', DecimalFormatSymbols.getInstance(locale).getDecimalSeparator());
        }
        String text = unitedArabEmirates ? texts.getProperty("ae." + list + "." + code) : null;
        if (text == null) {
            text = texts.getProperty("code." + list + "." + code);
        }
        return text == null ? DefaultPhloxLabelResolver.INSTANCE.getCodeLabel(list, code, requested) : text;
    }
}
