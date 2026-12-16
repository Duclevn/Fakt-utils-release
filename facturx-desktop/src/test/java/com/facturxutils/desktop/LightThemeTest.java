package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.PseudoClass;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.layout.Background;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

/** The Light theme's slate Document card with its light finding card, and the gaps that resize the panels. */
class LightThemeTest {
    private static final Color SLATE = Color.web("#2e3d4f");

    @Test
    void theDocumentCardReplacesEveryColourADarkThemeReplaces() throws IOException {
        var dimmed = new TreeSet<>(tokens("peppol-utils-dimmed.css", "\\.root").keySet());
        dimmed.removeIf(name -> name.startsWith("-bar-"));
        assertEquals(dimmed, new TreeSet<>(documentTokens().keySet()));
    }

    @Test
    void theXmlAndTheMessagesAreReadableOnTheSlate() throws IOException {
        var card = documentTokens();
        for (String ink : List.of("-app-text", "-app-text-secondary", "-app-link", "-app-error", "-app-warning",
            "-app-success", "-xml-tag", "-xml-attribute", "-xml-string", "-xml-comment", "-xml-punctuation",
            "-xml-cdata")) {
            double contrast = contrast(Color.web(card.get(ink)), Color.web(card.get("-app-surface")));
            assertTrue(contrast >= 4.5, ink + " " + contrast);
        }
    }

    /** The XML lies a step deeper than the slate card, so it does not look hazy, and stays readable. */
    @Test
    void theXmlEditorIsDarkerThanTheCard() throws IOException {
        var card = documentTokens();
        var editor = tokens("peppol-utils-light.css", "\\.document-pane \\.xml-editor-scroll");
        Color surface = Color.web(editor.get("-app-surface"));
        assertTrue(luminance(surface) < luminance(SLATE));
        assertTrue(luminance(surface) > luminance(Color.web("#1f1f1f")), "not as dark as Dimmed");
        for (String ink : List.of("-xml-tag", "-xml-attribute", "-xml-string", "-xml-comment", "-xml-punctuation",
            "-xml-cdata", "-app-text-secondary")) {
            assertTrue(contrast(Color.web(card.get(ink)), surface) >= 4.5, ink);
        }
        assertTrue(contrast(Color.web(editor.get("-app-text")), surface) >= 7, "-app-text");
    }

    @Test
    void theFindingCardRepeatsTheBaseColours() throws IOException {
        var base = tokens("peppol-utils.css", "\\.root");
        var finding = tokens("peppol-utils-light.css", "\\.document-pane \\.finding-notch");
        assertTrue(finding.containsKey("-finding-card-fill") && finding.containsKey("-app-text"));
        finding.forEach((name, value) -> assertEquals(base.get(name), value, name));
        var missing = new TreeSet<>(documentTokens().keySet());
        missing.retainAll(base.keySet());
        missing.removeAll(finding.keySet());
        assertEquals(new TreeSet<>(), missing);
    }

    @Test
    void lightDocumentHasOneForegroundOutlineOverAFlushToolbar() throws Exception {
        onFxThread(() -> {
            Region toolbar = styled("document-toolbar");
            toolbar.getStyleClass().add("document-pane");
            toolbar.setPrefHeight(36);
            VBox card = new VBox(toolbar);
            card.getStyleClass().addAll("invoice-card", "document-card");
            DesktopUi.coverCorners(card, 16);
            Region edge = DesktopUi.sheetEdge(card);
            Scene scene = new Scene(card, 440, 300);
            scene.getStylesheets().addAll(getClass().getResource("peppol-utils.css").toExternalForm(),
                getClass().getResource("peppol-utils-light.css").toExternalForm());
            card.applyCss();
            card.layout();
            assertEquals(0, toolbar.getLayoutX());
            assertEquals(0, toolbar.getLayoutY());
            assertEquals(card.getWidth(), toolbar.getWidth());
            assertEquals(Color.TRANSPARENT, fill(card));
            assertEquals(1, card.lookupAll(".sheet-edge").size());
            assertEquals(Color.web("#4d6178"), edge.getBorder().getStrokes().getFirst().getTopStroke());
            return null;
        });
    }

    @Test
    void onlyTheDocumentCardIsSlateAndOnlyInLight() throws Exception {
        onFxThread(() -> {
            Region backdrop = styled("pdf-page-viewport");
            Region paper = styled("pdf-page-slot");
            Region finding = styled("finding-card");
            VBox card = new VBox(backdrop, paper, finding);
            card.getStyleClass().addAll("invoice-card", "document-pane");
            Region otherCard = styled("invoice-card");
            Region otherFinding = styled("finding-card");
            VBox root = new VBox(card, otherCard, otherFinding);
            root.setStyle("-fx-base: #ececec;");
            Scene scene = new Scene(root);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            var theme = new SimpleObjectProperty<>(DesktopTheme.LIGHT);
            HighContrastMode.install(scene, root, theme);
            root.applyCss();
            root.applyCss();
            assertEquals(SLATE, fill(card));
            // A token that names another token (the backdrop is the surface) follows the card too.
            assertEquals(SLATE, fill(backdrop));
            assertEquals(Color.WHITE, fill(paper));
            assertEquals(Color.WHITE, fill(otherCard));
            assertEquals(fill(otherFinding), fill(finding));
            assertNotEquals(SLATE, fill(finding));

            theme.set(DesktopTheme.CHRISTMAS);
            root.applyCss();
            assertEquals(Color.WHITE, fill(card));
            for (var dark : new DesktopTheme[] {DesktopTheme.DARK, DesktopTheme.DIMMED}) {
                theme.set(dark);
                root.applyCss();
                assertEquals(fill(otherCard), fill(card));
            }
            theme.set(DesktopTheme.LIGHT);
            root.applyCss();
            assertEquals(SLATE, fill(card));
            return null;
        });
    }

    @Test
    void lookupHeaderAndScrollingResultsShareAReadableThemeTint() throws Exception {
        onFxThread(() -> {
            Text note = new Text("Results from the Peppol Directory");
            note.getStyleClass().add("directory-note-text");
            Label checked = new Label("Last checked");
            checked.getStyleClass().add("lookup-result-checked");
            VBox canvas = new VBox(note, checked);
            canvas.getStyleClass().add("utility-canvas");
            ScrollPane scroll = new ScrollPane(canvas);
            scroll.getStyleClass().add("utility-scroll");
            Region panel = (Region) new LookupPage(scroll, text -> {}, () -> {}, () -> {}).node();
            VBox root = new VBox(panel);
            Scene scene = new Scene(root);
            var themes = Map.of("light", "#fcfbfb", "dark", "#191f2b", "dimmed", "#191b1d", "christmas", "#f0f6f0");
            for (var theme : themes.entrySet()) {
                scene.getStylesheets().setAll(getClass().getResource("peppol-utils.css").toExternalForm(),
                    getClass().getResource("peppol-utils-" + theme.getKey() + ".css").toExternalForm());
                root.applyCss();
                Color tint = Color.web(theme.getValue());
                for (Region surface : List.of(panel, scroll, (Region) scroll.lookup(".viewport"), canvas)) {
                    assertEquals(tint, fill(surface), theme.getKey() + " " + surface.getStyleClass());
                }
                Label title = (Label) panel.lookup(".lookup-page-title");
                for (var ink : List.of(title.getTextFill(), checked.getTextFill(), note.getFill())) {
                    double ratio = contrast((Color) ink, tint);
                    assertTrue(ratio >= 4.5, theme.getKey() + " " + ink + " contrast " + ratio);
                }
            }
            return null;
        });
    }

    /** The badge says the verdict; a pale fill behind it only looked like a stain. */
    @Test
    void theValidationLineKeepsItsTintWhateverTheVerdict() throws Exception {
        onFxThread(() -> {
            for (String tone : List.of("failed", "warning", "passed")) {
                Region open = styled("validation-drawer-bar");
                Region collapsed = styled("validation-drawer-bar");
                collapsed.getStyleClass().add("drawer-collapsed");
                VBox root = new VBox(open, collapsed);
                root.getChildren().forEach(bar -> bar.getStyleClass().add("drawer-tone-" + tone));
                root.setStyle("-fx-base: #ececec;");
                Scene scene = new Scene(root);
                scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
                HighContrastMode.install(scene, root, new SimpleObjectProperty<>(DesktopTheme.LIGHT));
                root.applyCss();
                root.applyCss();
                assertEquals(Color.web("#e8eef6"), fill(open), tone);
                assertEquals(Color.web("#e8eef6"), fill(collapsed), tone);
            }
            return null;
        });
    }

    /** The gap between two panels is the divider itself: top and bottom padding once left it 0px thick. */
    @Test
    void theWholeGapBetweenPanelsCanBeDragged() throws Exception {
        onFxThread(() -> {
            String name = "work-area-split";
            SplitPane split = new SplitPane(new VBox(), new VBox());
            split.getStyleClass().add(name);
            Scene scene = new Scene(split, 600, 600);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            split.applyCss();
            split.layout();
            Region divider = (Region) split.lookup(".split-pane-divider");
            assertEquals(DesktopUi.ZONE_GAP, divider.getWidth(), 1.0, name);

            // Only the pointer says that the gap can be dragged: nothing is drawn in it.
            Region grip = (Region) divider.lookup(".horizontal-grabber");
            Background rest = divider.getBackground();
            divider.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            divider.pseudoClassStateChanged(PseudoClass.getPseudoClass("pressed"), true);
            split.applyCss();
            assertEquals(rest, divider.getBackground(), name);
            assertTrue(grip.getBackground() == null || grip.getBackground().getFills().stream()
                .allMatch(fill -> Color.TRANSPARENT.equals(fill.getFill())), name);
            return null;
        });
    }

    @Test
    void darkThemesKeepConvertRedAndReadableInEveryActiveState() throws Exception {
        onFxThread(() -> {
            var convert = new javafx.scene.control.MenuButton("Convert");
            convert.getStyleClass().add("convert-menu");
            var glyph = new javafx.scene.shape.SVGPath();
            glyph.getStyleClass().add("convert-glyph");
            convert.setGraphic(glyph);
            VBox root = new VBox(convert);
            root.setStyle("-fx-base: #ececec;");
            root.getStyleClass().add("document-row");
            Scene scene = new Scene(root);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            var theme = new SimpleObjectProperty<>(DesktopTheme.DARK);
            HighContrastMode.install(scene, root, theme);
            root.applyCss();
            for (var appearance : List.of(DesktopTheme.DARK, DesktopTheme.DIMMED)) {
                theme.set(appearance);
                var fills = new java.util.HashSet<Color>();
                for (String state : List.of("rest", "hover", "pressed", "focus-ring")) {
                    PseudoClass pseudo = PseudoClass.getPseudoClass(state);
                    convert.pseudoClassStateChanged(pseudo, true);
                    root.applyCss();
                    Color face = fill(convert);
                    Color ink = (Color) ((javafx.scene.control.Label) convert.lookup(".label")).getTextFill();
                    assertTrue(face.getRed() > face.getGreen() * 1.4, appearance + " " + state + " " + face);
                    assertTrue(contrast(ink, face) >= 4.5, appearance + " " + state + " " + contrast(ink, face));
                    assertEquals(ink, glyph.getFill());
                    assertEquals(ink, fill((Region) convert.lookup(".arrow")));
                    fills.add(face);
                    convert.pseudoClassStateChanged(pseudo, false);
                }
                assertEquals(3, fills.size(), "rest, hover and pressed have distinct fills");
                convert.setDisable(true);
                root.applyCss();
                assertTrue(!fills.contains(fill(convert)));
                convert.setDisable(false);
            }
            return null;
        });
    }

    @Test
    void drawerResultIsPlainAndRulePickerKeepsKeyboardFocusInEveryTheme() throws Exception {
        onFxThread(() -> {
            var result = new javafx.scene.control.Label("Validation results: passed");
            result.getStyleClass().add("drawer-result");
            var picker = new javafx.scene.control.ComboBox<String>();
            picker.getStyleClass().add("drawer-version-box");
            picker.getItems().add("France CTC CII 1.3.1");
            picker.setValue(picker.getItems().getFirst());
            VBox root = new VBox(result, picker);
            root.getStyleClass().add("validation-drawer-bar");
            Scene scene = new Scene(root);
            for (String theme : List.of("light", "dark", "dimmed", "christmas", "high-contrast")) {
                scene.getStylesheets().setAll(getClass().getResource("peppol-utils.css").toExternalForm(),
                    getClass().getResource("peppol-utils-" + theme + ".css").toExternalForm());
                boolean highContrast = theme.equals("high-contrast");
                root.applyCss();
                if (!highContrast) {
                    assertTrue(contrast((Color) result.getTextFill(), fill(root)) >= 4.5, theme);
                }
                assertEquals(0, borderWidth(result), theme);
                for (boolean selected : List.of(false, true)) {
                    for (boolean hover : List.of(false, true)) {
                        picker.pseudoClassStateChanged(PseudoClass.getPseudoClass("older"), selected);
                        picker.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), hover);
                        root.applyCss();
                        if (!highContrast) {
                            var cell = (javafx.scene.control.ListCell<?>) picker.lookup(".list-cell");
                            assertTrue(contrast((Color) cell.getTextFill(), selected ? fill(picker) : fill(root)) >= 4.5, theme + " rule");
                        }
                    }
                    picker.pseudoClassStateChanged(FocusRing.FOCUS_RING, true);
                    root.applyCss();
                    assertEquals(2, borderWidth(picker), theme);
                    picker.pseudoClassStateChanged(FocusRing.FOCUS_RING, false);
                    picker.setDisable(true);
                    root.applyCss();
                    assertEquals(1, picker.getOpacity(), theme);
                    assertEquals(1, picker.lookup(".list-cell").getOpacity(), theme);
                    picker.setDisable(false);
                }
            }
            return null;
        });
    }

    @Test
    void findingTextStaysReadableOnEveryRowFill() throws Exception {
        onFxThread(() -> {
            var row = new javafx.scene.layout.HBox();
            row.getStyleClass().addAll("list-cell", "finding-line");
            row.pseudoClassStateChanged(PseudoClass.getPseudoClass("filled"), true);
            for (String style : List.of("issue-rule", "issue-message", "issue-element", "issue-line")) {
                var text = new javafx.scene.control.Label("Finding");
                text.getStyleClass().add(style);
                row.getChildren().add(text);
            }
            var missing = FindingCard.missingTag(false);
            row.getChildren().add(missing);
            VBox list = new VBox(row);
            list.getStyleClass().add("validation-list");
            Scene scene = new Scene(list);
            for (String theme : List.of("light", "dark", "dimmed", "christmas")) {
                scene.getStylesheets().setAll(getClass().getResource("peppol-utils.css").toExternalForm(),
                    getClass().getResource("peppol-utils-" + theme + ".css").toExternalForm());
                for (boolean selected : List.of(false, true)) {
                    row.pseudoClassStateChanged(PseudoClass.getPseudoClass("selected"), selected);
                    for (boolean hover : List.of(false, true)) {
                        row.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), hover);
                        FindingCard.setMissingTagSeverity(missing, hover);
                        list.applyCss();
                        for (var node : row.getChildren()) {
                            var label = (javafx.scene.control.Label) node;
                            Color face = label == missing ? fill(missing) : fill(row);
                            double ratio = contrast((Color) label.getTextFill(), face);
                            assertTrue(ratio >= 4.5, theme + " " + label.getStyleClass() + " contrast " + ratio);
                        }
                    }
                }
            }
            return null;
        });
    }

    private static double borderWidth(Region region) {
        var border = region.getBorder();
        return border == null || border.getStrokes().isEmpty() ? 0 : border.getStrokes().getFirst().getWidths().getTop();
    }

    private static void onFxThread(Callable<Void> check) throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(check);
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }

    private static Map<String, String> documentTokens() throws IOException {
        return tokens("peppol-utils-light.css", "\\.document-pane,\\s*\\.busy-overlay-in-card");
    }

    private static Map<String, String> tokens(String file, String selector) throws IOException {
        try (var input = LightThemeTest.class.getResourceAsStream(file)) {
            assertNotNull(input, file);
            String css = new String(input.readAllBytes(), StandardCharsets.UTF_8).replaceAll("(?s)/\\*.*?\\*/", "");
            var block = Pattern.compile(selector + "\\s*\\{([^}]*)}").matcher(css);
            assertTrue(block.find(), file);
            var declarations = Pattern.compile("(-[\\w-]+)\\s*:\\s*([^;]+);").matcher(block.group(1));
            Map<String, String> tokens = new TreeMap<>();
            while (declarations.find()) {
                tokens.put(declarations.group(1), declarations.group(2).strip());
            }
            return tokens;
        }
    }

    private static double contrast(Color a, Color b) {
        double first = luminance(a);
        double second = luminance(b);
        return (Math.max(first, second) + 0.05) / (Math.min(first, second) + 0.05);
    }

    private static double luminance(Color color) {
        return 0.2126 * linear(color.getRed()) + 0.7152 * linear(color.getGreen()) + 0.0722 * linear(color.getBlue());
    }

    private static double linear(double channel) {
        return channel <= 0.04045 ? channel / 12.92 : Math.pow((channel + 0.055) / 1.055, 2.4);
    }

    private static Region styled(String styleClass) {
        Region region = new Region();
        region.getStyleClass().add(styleClass);
        return region;
    }

    private static Color fill(Region region) {
        return (Color) region.getBackground().getFills().getLast().getFill();
    }
}
