package com.facturxutils.core.internal;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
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

    @Test
    void theThemeSelectsTheTemplate() throws IOException {
        try (InputStream input = XmlVisualizationSupport.class.getResourceAsStream("visualization-theme.json")) {
            String theme = new String(input.readAllBytes(), StandardCharsets.UTF_8);
            assertTrue(theme.contains("\"template\": \"classpath:" + TEMPLATE + "\""), theme);
        }
    }
}
