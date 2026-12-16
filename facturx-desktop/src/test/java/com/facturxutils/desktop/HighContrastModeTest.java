package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Stop;
import org.junit.jupiter.api.Test;

class HighContrastModeTest {
    private static final Pattern TOKEN = Pattern.compile("^\s+(-[a-z0-9-]+):", Pattern.MULTILINE);

    @Test
    void modenaDefaultBaseIsNotHighContrast() {
        assertFalse(HighContrastMode.isHighContrastBase(Color.web("#ececec")));
        assertFalse(HighContrastMode.isHighContrastBase(null));
        assertFalse(HighContrastMode.isHighContrastBase(
            new LinearGradient(0, 0, 1, 1, true, CycleMethod.NO_CYCLE,
                new Stop(0, Color.RED), new Stop(1, Color.BLUE))));
    }

    @Test
    void modenaHighContrastBasesAreDetected() {
        assertTrue(HighContrastMode.isHighContrastBase(Color.WHITE));
        assertTrue(HighContrastMode.isHighContrastBase(Color.BLACK));
    }

    @Test
    void highContrastSheetRemapsEveryColourTokenOfTheApplicationSheet() throws IOException {
        List<String> missing = new ArrayList<>(tokens(rootBlock(resource("peppol-utils.css"))));
        // The French flag stays a flag; the font tokens are not colours.
        missing.removeIf(token -> token.startsWith("-fx-") || token.startsWith("-flag-"));
        List<String> remapped = tokens(rootBlock(resource("peppol-utils-high-contrast.css")));
        missing.removeAll(remapped);
        assertEquals(List.of(), missing, "tokens missing from peppol-utils-high-contrast.css");
    }

    private static String resource(String name) throws IOException {
        try (var in = HighContrastModeTest.class.getResourceAsStream(name)) {
            assertNotNull(in, name);
            return new String(in.readAllBytes(), StandardCharsets.UTF_8);
        }
    }

    private static String rootBlock(String css) {
        int start = css.indexOf(".root {");
        return css.substring(start, css.indexOf("\n}", start));
    }

    private static List<String> tokens(String block) {
        List<String> found = new ArrayList<>();
        Matcher matcher = TOKEN.matcher(block);
        while (matcher.find()) {
            found.add(matcher.group(1));
        }
        return found;
    }
}
