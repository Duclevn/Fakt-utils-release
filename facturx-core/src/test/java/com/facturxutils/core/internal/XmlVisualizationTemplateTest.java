package com.facturxutils.core.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.helger.phlox.template.EPhloxTemplateCoverageMode;
import com.helger.phlox.template.PhloxTemplate;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

class XmlVisualizationTemplateTest {
    private static final String TEMPLATE = "com/facturxutils/core/internal/visualization-template.ptpl";

    @Test
    void theTemplateShowsEveryBusinessTerm() {
        // REJECT lists the EN 16931:2017 and :2026 terms the template does not print; a phlox
        // upgrade that adds a term fails here until the template shows it.
        PhloxTemplate template = assertDoesNotThrow(
            () -> PhloxTemplate.fromClasspath(TEMPLATE, EPhloxTemplateCoverageMode.REJECT));
        assertTrue(template.getMissingBTs().isEmpty(), () -> "Missing: " + template.getMissingBTs());
    }

    /** The label is empty in the PDFs that are sent to others, so the program is named nowhere else. */
    @Test
    void theTemplateNamesTheProgramInItsFooterOnly() throws IOException {
        try (InputStream input = XmlVisualizationSupport.class.getResourceAsStream("visualization-template.ptpl")) {
            String template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            // The first mention is the comment at the top.
            assertTrue(template.indexOf("{{label:" + VisualizationLabels.MADE_WITH + "}}")
                > template.indexOf("{{footer}}"), template);
            assertFalse(template.toLowerCase(java.util.Locale.ROOT).contains("with fakt-utils"), template);
        }
    }

    @Test
    void everyLanguageHasEveryTextOfTheTemplate() throws IOException {
        java.util.Properties english = VisualizationLabels.load("en");
        try (InputStream input = XmlVisualizationSupport.class.getResourceAsStream("visualization-template.ptpl")) {
            String template = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            var used = java.util.regex.Pattern.compile("\\{\\{label:(app\\.[a-z][a-z.]*)}}").matcher(template).results()
                .map(match -> match.group(1)).collect(java.util.stream.Collectors.toSet());
            assertEquals(english.stringPropertyNames().stream().filter(key -> key.startsWith("app."))
                .collect(java.util.stream.Collectors.toSet()), used);
        }
        for (String language : VisualizationLabels.LANGUAGES) {
            java.util.Properties texts = VisualizationLabels.load(language);
            assertEquals(english.stringPropertyNames(), texts.stringPropertyNames(), language);
            texts.stringPropertyNames().forEach(key -> assertFalse(texts.getProperty(key).isBlank(), language + " " + key));
        }
    }

    /** The codes named here are the ones phlox knows in English only; a release that translates them may drop ours. */
    @Test
    void theEnglishCodeNamesAreThoseOfPhlox() {
        java.util.Properties english = VisualizationLabels.load("en");
        for (String key : english.stringPropertyNames()) {
            if (key.startsWith("code.")) {
                String[] parts = key.split("\\.");
                assertEquals(com.helger.phlox.api.i18n.DefaultPhloxLabelResolver.INSTANCE.getCodeLabel(
                    parts[1], parts[2], java.util.Locale.UK), english.getProperty(key), key);
            }
        }
    }

    @Test
    void theThemeSelectsTheTemplate() throws IOException {
        try (InputStream input = XmlVisualizationSupport.class.getResourceAsStream("visualization-theme.json")) {
            String theme = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(theme.contains("\"template\": \"classpath:" + TEMPLATE + "\""), theme);
        }
    }
}
