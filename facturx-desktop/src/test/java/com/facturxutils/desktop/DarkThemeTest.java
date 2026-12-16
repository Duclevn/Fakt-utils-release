package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.Test;

class DarkThemeTest {
    private static Map<String, String> palette(String file) throws IOException {
        try (var input = DarkThemeTest.class.getResourceAsStream(file)) {
            assertNotNull(input, file);
            String css = new String(input.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
            var block = Pattern.compile("\\.root\\s*\\{([^}]*)}").matcher(css);
            assertTrue(block.find(), file);
            var declarations = Pattern.compile("(-[\\w-]+)\\s*:\\s*([^;]+);").matcher(block.group(1));
            Map<String, String> tokens = new HashMap<>();
            while (declarations.find()) {
                tokens.put(declarations.group(1), declarations.group(2).strip());
            }
            return tokens;
        }
    }

    @Test
    void everyWorkbenchColourHasADarkValueAndModenaStillOwnsTheProbeColour() throws IOException {
        var base = palette("peppol-utils.css");
        var dark = palette("peppol-utils-dark.css");
        base.keySet().removeIf(name -> name.startsWith("-fx-"));
        base.keySet().removeAll(dark.keySet());
        assertTrue(base.isEmpty(), "Missing dark tokens " + base.keySet());
        assertFalse(dark.containsKey("-fx-base"));
    }

    @Test
    void dimmedCoversDarkTokensAndKeepsTextAndControlsLegible() throws IOException {
        var dimmed = palette("peppol-utils-dimmed.css");
        var missing = palette("peppol-utils-dark.css").keySet();
        missing.removeAll(dimmed.keySet());
        assertTrue(missing.isEmpty(), "Missing Dimmed tokens " + missing);
        assertFalse(dimmed.containsKey("-fx-base"));
        for (String surface : List.of("app-surface", "app-canvas", "finding-card-fill", "app-selection",
            "app-hover-bg", "app-canvas-deep")) {
            check(dimmed, 4.5, surface, "app-text app-text-secondary app-link app-accent-ink app-warning");
            check(dimmed, 3, surface, """
                app-error app-success
                app-control-edge app-control-edge-hover app-border-strong app-border-hover app-tool-border-strong
                app-accent-border app-focus app-scroll-thumb app-scroll-thumb-hover""");
        }
        // Strong state colours. Their text sits on the panels, cards and washes, not on selections.
        for (String surface : List.of("app-surface", "app-canvas", "finding-card-fill", "app-error-bg")) {
            check(dimmed, 4.5, surface, "app-error-ink app-success");
        }
        for (String sheet : List.of("peppol-utils.css", "peppol-utils-dark.css", "peppol-utils-dimmed.css")) {
            check(palette(sheet), 4.5, "state-badge-fill", "state-badge-error state-badge-warning state-badge-success");
        }
        check(dimmed, 4.5, "app-on-accent", "app-accent peppol-accent");
        check(dimmed, 4.5, "amber-action-ink", "amber-action amber-action-hover amber-action-armed validate-fill validate-hover validate-armed");
        check(dimmed, 3, "validate-glyph", "validate-fill validate-hover validate-armed");
        check(dimmed, 3, "app-dropdown-arrow", "app-canvas app-surface-subtle app-canvas-deep");
        check(dimmed, 3, "app-surface", "xml-caret");
        check(dimmed, 4, "app-surface", "xml-tag xml-prefix xml-attribute xml-string xml-comment xml-processing xml-punctuation xml-cdata");
        for (String surface : List.of("bar-surface", "bar-field", "bar-hover", "bar-menu-hover", "bar-armed")) {
            check(dimmed, 4.5, surface, "bar-text bar-menu-text bar-muted bar-disabled-text");
            check(dimmed, 3, surface, "bar-border bar-focus-ring bar-field-focus bar-field-hover-edge");
        }
        check(dimmed, 4.5, "bar-field-active", "app-amber-ink");
    }

    @Test
    void storedThemeRoundTripsAndReadsLegacyPreferences() throws Exception {
        var prefs = java.util.prefs.Preferences.userRoot().node("peppol-utils-theme-test-" + java.util.UUID.randomUUID());
        try {
            assertEquals(DesktopTheme.LIGHT, DesktopTheme.read(prefs));
            prefs.putBoolean("christmas-theme", true);
            assertEquals(DesktopTheme.CHRISTMAS, DesktopTheme.read(prefs));
            prefs.putBoolean("dark-theme", true);
            assertEquals(DesktopTheme.DARK, DesktopTheme.read(prefs));
            for (DesktopTheme theme : List.of(DesktopTheme.DIMMED, DesktopTheme.CHRISTMAS, DesktopTheme.DARK, DesktopTheme.LIGHT)) {
                theme.save(prefs);
                assertEquals(theme, DesktopTheme.read(prefs));
            }
        } finally {
            prefs.removeNode();
        }
    }

    @Test
    void highContrastAlwaysWinsAndLeavingItRestoresTheCurrentChoice() {
        String base = "peppol-utils.css";
        var sheets = new ArrayList<>(List.of(base));
        var normal = HighContrastMode.MODENA_DEFAULT_BASE;
        HighContrastMode.apply(sheets, normal, DesktopTheme.LIGHT);
        assertEquals(List.of(base, HighContrastMode.LIGHT_SHEET), sheets);
        HighContrastMode.apply(sheets, normal, DesktopTheme.DARK);
        HighContrastMode.apply(sheets, normal, DesktopTheme.DARK);
        assertEquals(List.of(base, HighContrastMode.DARK_SHEET), sheets);
        HighContrastMode.apply(sheets, Color.BLACK, DesktopTheme.DARK);
        assertEquals(List.of(base, HighContrastMode.PLATFORM_SHEET), sheets);
        HighContrastMode.apply(sheets, Color.WHITE, DesktopTheme.LIGHT);
        assertEquals(List.of(base, HighContrastMode.PLATFORM_SHEET), sheets);
        HighContrastMode.apply(sheets, normal, DesktopTheme.LIGHT);
        assertEquals(List.of(base, HighContrastMode.LIGHT_SHEET), sheets);
        HighContrastMode.apply(sheets, Color.BLACK, DesktopTheme.DARK);
        HighContrastMode.apply(sheets, normal, DesktopTheme.DARK);
        assertEquals(List.of(base, HighContrastMode.DARK_SHEET), sheets);
        HighContrastMode.apply(sheets, normal, DesktopTheme.LIGHT);
        assertEquals(List.of(base, HighContrastMode.LIGHT_SHEET), sheets);
    }

    @Test
    void darkTextAndControlEdgesKeepTheirContrast() throws IOException {
        var dark = palette("peppol-utils-dark.css");
        // The selection is the brightest dark surface, including semantic washes and hover fills.
        for (String surface : """
            app-canvas app-canvas-deep app-surface app-surface-subtle app-surface-header app-tool-surface
            app-tool-surface-deep app-finding-surface finding-card-fill app-button-hover app-button-armed
            app-disabled-bg app-row-hover app-row-selected app-hover-bg app-accent-soft app-error-bg
            app-warning-bg""".split("\\s+")) {
            assertTrue(luminance(colour(dark, surface)) <= luminance(colour(dark, "app-selection")), surface);
        }
        // The Peppol zone uses the workbench surfaces: its text keeps 4.5:1 on every Peppol surface.
        for (String surface : List.of("peppol-wash", "peppol-soft", "peppol-hover", "peppol-count-bg")) {
            for (String ink : List.of("app-text", "app-text-secondary", "app-link", "peppol-ink")) {
                assertContrast(colour(dark, ink), colour(dark, surface), 4.5, ink + " on " + surface);
            }
        }
        for (String ink : List.of("app-error-ink", "app-warning", "app-success")) {
            assertContrast(colour(dark, ink), colour(dark, "peppol-wash"), 4.5, ink + " on peppol-wash");
        }
        check(dark, 4.5, "app-selection", """
            app-text app-text-strong app-text-secondary app-text-value app-text-value-accent
            app-text-placeholder app-text-muted app-disabled-text app-link app-link-hover app-accent
            app-accent-hover app-accent-ink peppol-ink app-error-ink app-warning app-warning-icon
            app-info app-success xml-punctuation""");
        check(dark, 4.5, "app-surface", "xml-punctuation");
        // Keep true One Dark Pro syntax colours at 3:1 on the editor background.
        check(dark, 3, "app-surface", "xml-tag xml-prefix xml-attribute xml-string xml-comment xml-processing xml-cdata");
        check(dark, 3, "app-selection", """
            app-control-edge app-control-edge-hover fx-text-box-border app-accent-underline app-error app-focus app-row-selected-edge""");
        check(dark, 4.5, "app-tooltip-ink", "app-tooltip-bg");
        check(dark, 4.5, "app-on-accent", "app-accent app-accent-hover peppol-accent peppol-ink");
        check(dark, 4.5, "amber-action-ink", """
            amber-action amber-action-hover amber-action-armed validate-fill validate-hover validate-armed""");
        check(dark, 4.5, "validate-glyph", "validate-fill validate-hover validate-armed");
        check(dark, 3, "app-dropdown-arrow", """
            app-canvas app-surface-subtle app-canvas-deep validate-fill validate-hover validate-armed""");
    }

    @Test
    void darkBarIsLightsAndKeepsMenusLookupAndFocusLegible() throws IOException {
        var dark = palette("peppol-utils-dark.css");
        var light = palette("peppol-utils.css");
        for (String token : List.of("bar-surface", "bar-menu-text", "bar-text", "bar-muted", "bar-disabled-text", "bar-field",
            "bar-border", "bar-hover", "bar-menu-hover", "bar-armed", "bar-focus-ring", "bar-field-active",
            "bar-field-focus", "bar-field-hover-edge")) {
            assertEquals(colour(light, token), colour(dark, token), token);
        }
        check(dark, 4.5, "app-text-value", "app-canvas-deep app-button-hover app-button-armed");
        // The washes are translucent, so every pair is measured on the composite over the bar.
        Color navy = colour(dark, "bar-surface");
        // The logo's own gold on the logo's own blue.
        assertContrast(colour(dark, "bar-menu-text"), navy, 4.2, "menu on the bar");
        assertContrast(colour(dark, "bar-focus-ring"), navy, 3, "focus on navy");
        Color field = composite(colour(dark, "bar-field"), navy);
        Color hover = composite(colour(dark, "bar-hover"), navy);
        Color armed = composite(colour(dark, "bar-armed"), navy);
        Color menuHover = composite(colour(dark, "bar-menu-hover"), navy);
        assertContrast(colour(dark, "bar-menu-text"), menuHover, 4.5, "menu on open wash");
        assertContrast(colour(dark, "bar-text"), field, 4.5, "lookup text on field");
        assertContrast(colour(dark, "bar-muted"), field, 4.5, "prompt on field");
        // The compact magnifier is a graphic: 3:1 applies (it is the same pair as in Light).
        assertContrast(colour(dark, "bar-muted"), hover, 3, "glyph on hover");
        assertContrast(colour(dark, "bar-muted"), armed, 3, "glyph on press");
        // Disabled text is exempt from WCAG contrast; it must stay distinct from the prompt.
        assertContrast(colour(dark, "bar-disabled-text"), field, 2.5, "disabled on field");
        assertContrast(colour(dark, "app-amber-ink"), colour(dark, "bar-field-active"), 4.5, "selected lookup text");
        assertContrast(colour(dark, "bar-focus-ring"), field, 3, "focus on field");
        assertContrast(composite(colour(dark, "bar-border"), navy), navy, 1.2, "lookup edge is visible");
    }

    @Test
    void decorativeLinesStayCloseToTheirSurfaces() throws IOException {
        var dark = palette("peppol-utils-dark.css");
        for (String token : """
            app-border app-border-strong app-tool-border app-tool-border-strong""".split("\\s+")) {
            assertTrue(contrast(colour(dark, token), colour(dark, "app-surface")) <= 1.5, token);
        }
        // A scroll thumb is a control the user drags, not a decorative line: 3:1 on the surfaces it sits on
        // (shown only while the pointer or focus is in its pane).
        for (String surface : List.of("app-surface", "app-canvas", "app-surface-header")) {
            assertContrast(colour(dark, "app-scroll-thumb"), colour(dark, surface), 3, "app-scroll-thumb on " + surface);
        }
        // The Peppol edge sits on the panel wash, not on the invoice surface.
        assertTrue(contrast(colour(dark, "peppol-border"), colour(dark, "peppol-wash")) <= 1.5, "peppol-border");
        for (String token : List.of("app-finding-rule", "app-finding-edge", "app-border-hover")) {
            assertTrue(contrast(colour(dark, token), colour(dark, "finding-card-fill")) <= 1.25, token);
        }
        assertEquals(Color.TRANSPARENT, colour(dark, "app-faint-edge"));
    }

    private static void check(Map<String, String> dark, double minimum, String reference, String tokens) {
        Color first = colour(dark, reference);
        for (String token : tokens.split("\\s+")) {
            assertContrast(first, colour(dark, token), minimum, token + " against " + reference);
        }
    }

    @Test
    void findingBandsPreserveTextAndPunctuationContrast() throws IOException {
        checkFindingBands(palette("peppol-utils-dark.css"));
        checkFindingBands(palette("peppol-utils-dimmed.css"));
    }

    private static void checkFindingBands(Map<String, String> dark) {
        for (String band : List.of("app-error-line", "app-warning-line")) {
            Color overlay = colour(dark, band);
            for (String surface : List.of("app-selection", "app-surface")) {
                Color background = composite(overlay, colour(dark, surface));
                for (String ink : List.of("app-text", "app-text-secondary")) {
                    assertContrast(background, composite(overlay, colour(dark, ink)), 4.5, ink + " under " + band);
                }
                // Only punctuation under a finding band on selected text needs the lower floor.
                assertContrast(background, composite(overlay, colour(dark, "xml-punctuation")),
                    surface.equals("app-selection") ? 3 : 4.5, "xml-punctuation on " + surface + " under " + band);
            }
        }
    }

    private static Color composite(Color overlay, Color base) {
        double alpha = overlay.getOpacity();
        return Color.color(base.getRed() * (1 - alpha) + overlay.getRed() * alpha,
            base.getGreen() * (1 - alpha) + overlay.getGreen() * alpha,
            base.getBlue() * (1 - alpha) + overlay.getBlue() * alpha);
    }

    private static void assertContrast(Color foreground, Color background, double minimum, String pair) {
        double ratio = contrast(foreground, background);
        assertTrue(ratio >= minimum, () -> pair + " = " + ratio);
    }

    private static double contrast(Color foreground, Color background) {
        double first = luminance(foreground);
        double second = luminance(background);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static Color colour(Map<String, String> dark, String token) {
        String value = dark.get("-" + token);
        while (value.startsWith("-")) {
            value = dark.get(value);
        }
        return Color.web(value);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }
}
