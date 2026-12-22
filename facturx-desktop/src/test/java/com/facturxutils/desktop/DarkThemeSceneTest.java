package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitMenuButton;
import javafx.scene.control.TextField;
import javafx.scene.layout.BorderWidths;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;
import org.junit.jupiter.api.Test;

class DarkThemeSceneTest {
    @Test
    void liveChangesReachControlsAndKeepThePageWhite() throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(() -> {
            Label count = new Label("2");
            count.getStyleClass().add("peppol-detail-tab-count");
            TextField field = new TextField("Invoice");
            Region paper = new Region();
            paper.getStyleClass().add("pdf-page-slot");
            ScrollPane scroll = new ScrollPane(paper);
            MenuButton convert = new MenuButton("Convert");
            convert.getStyleClass().add("convert-menu");
            SplitMenuButton validate = new SplitMenuButton();
            validate.setText("Validate · Auto");
            validate.getStyleClass().add("validate-split");
            HBox actions = new HBox(8, convert, validate);
            actions.getStyleClass().add("document-row");
            RadioButton environment = new RadioButton("Production");
            environment.getStyleClass().add("peppol-environment-option");
            CheckBox box = new CheckBox();
            var theme = new SimpleObjectProperty<>(DesktopTheme.LIGHT);
            Runnable noop = () -> {};
            var bar = new TopBar(theme, new SimpleBooleanProperty(true),
                noop, noop, noop, noop, noop, noop, noop, noop, noop, noop, noop, noop, value -> {});
            Button drawerToggle = new Button();
            drawerToggle.getStyleClass().add("quiet-icon-button");
            VBox root = new VBox(bar.node(), count, field, scroll, actions, environment, box, drawerToggle);
            // Emulate the platform independently of the test machine's accessibility settings.
            root.setStyle("-fx-base: #ececec;");
            Scene scene = new Scene(root);
            String base = getClass().getResource("peppol-utils.css").toExternalForm();
            scene.getStylesheets().add(base);
            bar.matchCaptionColor(scene);
            HighContrastMode.install(scene, root, theme);

            root.applyCss();
            assertActionStates(root, convert, validate);
            drawerToggle.pseudoClassStateChanged(PseudoClass.getPseudoClass("hover"), true);
            root.applyCss();
            assertEquals(Color.TRANSPARENT, drawerToggle.getBorder().getStrokes().getFirst().getTopStroke());
            drawerToggle.pseudoClassStateChanged(FocusRing.FOCUS_RING, true);
            root.applyCss();
            assertTrue(!Color.TRANSPARENT.equals(drawerToggle.getBorder().getStrokes().getFirst().getTopStroke()));
            var lightCount = count.getBackground();
            var lightBar = bar.node().getBackground();
            Text fieldText = (Text) field.lookup(".text");
            var lightInk = fieldText.getFill();
            assertEquals(Color.web("rgba(43, 51, 64, 0.08)"), lightCount.getFills().getFirst().getFill());
            // The page's soft edge is drawn, not an effect, which would blur the page in every frame of a scroll.
            assertNull(paper.getEffect());
            assertEquals(Color.web("rgba(16, 24, 40, 0.028)"), paper.getBackground().getFills().getFirst().getFill());

            theme.set(DesktopTheme.DARK);
            root.applyCss();
            assertEquals(List.of(base, HighContrastMode.DARK_SHEET), scene.getStylesheets());
            assertNavyBar(bar);
            assertEquals(Color.web("#fed875"), validate.getBackground().getFills().getFirst().getFill());
            assertEquals(Color.web("#2c313a"), count.getBackground().getFills().getFirst().getFill());
            assertEquals(Color.web("#d7dae0"), fieldText.getFill());
            assertEquals(Color.WHITE, paper.getBackground().getFills().getLast().getFill());
            Region corner = (Region) scroll.lookup(".corner");
            assertEquals(Color.web("#282c34"), corner.getBackground().getFills().getFirst().getFill());
            var inputEdge = Color.web("#8a909e");
            assertEquals(inputEdge, field.getBorder().getStrokes().getFirst().getTopStroke());
            Region radio = (Region) environment.lookup(".radio");
            assertEquals(inputEdge, radio.getBorder().getStrokes().getFirst().getTopStroke());
            Region square = (Region) box.lookup(".box");
            assertTrue(square.getBackground().getFills().stream().anyMatch(fill -> inputEdge.equals(fill.getFill())));

            assertActionStates(root, convert, validate);

            root.setStyle("-fx-base: black; -fx-box-border: white;");
            root.applyCss();
            assertEquals(List.of(base, HighContrastMode.PLATFORM_SHEET), scene.getStylesheets());
            // The probe installs the new sheet during the CSS pass. Resolve the bar on the next pass.
            root.applyCss();
            assertEquals(Color.BLACK, bar.node().getBackground().getFills().getFirst().getFill());
            assertEquals(Color.WHITE, ((Label) bar.node().lookup(".menu .label")).getTextFill());
            assertTrue(bar.themeButton().isDisabled());
            assertEquals(Messages.text("high.contrast.theme"), bar.themeButton().getAccessibleText());
            root.setStyle("-fx-base: #ececec;");
            root.applyCss();
            assertEquals(List.of(base, HighContrastMode.DARK_SHEET), scene.getStylesheets());
            root.applyCss();
            assertNavyBar(bar);
            assertTrue(!bar.themeButton().isDisabled());

            // The title bar's theme button lists the four themes and shares them with Tools > Appearance.
            MenuButton themes = bar.themeButton();
            assertEquals(List.of(Messages.text("light"), Messages.text("dark"), Messages.text("dimmed"), Messages.text("christmas")), themes.getItems().stream().map(MenuItem::getText).toList());
            assertTheme(bar, Messages.text("dark"), DesktopUi.MOON_ICON);
            assertEquals(Color.web("#f6c44d"), themeGlyph(bar).getFill());
            chooseTheme(appearanceItems(bar), Messages.text("dimmed"));
            root.applyCss();
            assertTheme(bar, Messages.text("dimmed"), DesktopUi.DIMMED_ICON);
            assertEquals(List.of(base, HighContrastMode.DIMMED_SHEET), scene.getStylesheets());
            assertEquals(Color.web("#505050"), bar.node().getBackground().getFills().getFirst().getFill());
            assertEquals(Color.web("#505050"), scene.getFill());
            assertEquals(Color.web("#b9bcba"), fieldText.getFill());
            assertEquals(Color.WHITE, paper.getBackground().getFills().getLast().getFill());
            assertTrue(appearanceItems(bar).getLast().isDisable());
            assertTrue(!ChristmasDecor.active().get());
            assertTrue(themes.getAccessibleHelp().contains(Messages.LANGUAGE.equals("en") ? "Light, Dark, Dimmed and Christmas" : Messages.text("opens.the.list.of.themes.light.dark")));
            root.setStyle("-fx-base: black; -fx-box-border: white;");
            root.applyCss();
            assertEquals(List.of(base, HighContrastMode.PLATFORM_SHEET), scene.getStylesheets());
            assertEquals(Messages.text("high.contrast.theme"), themes.getAccessibleText());
            root.setStyle("-fx-base: #ececec;");
            root.applyCss();
            root.applyCss();
            assertTheme(bar, Messages.text("dimmed"), DesktopUi.DIMMED_ICON);
            assertEquals(List.of(base, HighContrastMode.DIMMED_SHEET), scene.getStylesheets());
            chooseTheme(themes.getItems(), Messages.text("christmas"));
            root.applyCss();
            assertTheme(bar, Messages.text("christmas"), DesktopUi.SNOWFLAKE_ICON);
            assertTrue(ChristmasDecor.active().get());
            assertTrue(!appearanceItems(bar).getLast().isDisable());
            assertEquals(List.of(base, HighContrastMode.CHRISTMAS_SHEET), scene.getStylesheets());
            chooseTheme(themes.getItems(), Messages.text("light"));
            root.applyCss();
            assertTheme(bar, Messages.text("light"), DesktopUi.SUN_ICON);
            assertEquals(List.of(base, HighContrastMode.LIGHT_SHEET), scene.getStylesheets());
            chooseTheme(appearanceItems(bar), Messages.text("dark"));
            root.applyCss();
            assertEquals(DesktopTheme.DARK, theme.get());
            assertTheme(bar, Messages.text("dark"), DesktopUi.MOON_ICON);

            // The search field stays in the bar beside the open lookup panel, and both hold the same text.
            var panel = new LookupPage(new VBox(), value -> { }, noop, noop);
            bar.lookupField().setText("Acme");
            panel.shareText(bar.lookupField().textProperty());
            bar.foldLookup();
            assertTrue(bar.lookupField().getParent().isVisible());
            assertEquals("Acme", panel.text());
            panel.setIdentifier("0208:0105477107");
            assertEquals("0208:0105477107", bar.lookupField().getText());
            // In a narrow window the field is the magnifier until it is asked for, with the panel open too.
            bar.setCompact(true);
            assertTrue(!bar.lookupField().getParent().isVisible());
            bar.focusLookup();
            assertTrue(bar.lookupField().getParent().isVisible());
            bar.foldLookup();
            assertTrue(!bar.lookupField().getParent().isVisible());
            bar.setCompact(false);

            theme.set(DesktopTheme.LIGHT);
            root.applyCss();
            assertEquals(List.of(base, HighContrastMode.LIGHT_SHEET), scene.getStylesheets());
            assertEquals(lightCount, count.getBackground());
            assertEquals(lightInk, fieldText.getFill());
            assertEquals(lightBar, bar.node().getBackground());
            return null;
        });
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }

    private static SVGPath themeGlyph(TopBar bar) {
        return (SVGPath) bar.themeButton().lookup(".top-bar-theme-glyph");
    }

    private static List<MenuItem> appearanceItems(TopBar bar) {
        MenuBar menus = (MenuBar) bar.node().lookup(".top-bar-menu-bar");
        return menus.getMenus().stream().flatMap(menu -> menu.getItems().stream())
            .filter(item -> Messages.text("appearance").equals(item.getText()))
            .map(item -> (List<MenuItem>) ((Menu) item).getItems()).findFirst().orElseThrow();
    }

    private static void chooseTheme(List<MenuItem> items, String name) {
        items.stream().filter(item -> name.equals(item.getText())).map(RadioMenuItem.class::cast)
            .findFirst().orElseThrow().setSelected(true);
    }

    /** The button's name, tooltip and glyph, and the one checked item of both menus, agree on the theme. */
    private static void assertTheme(TopBar bar, String name, String icon) {
        assertEquals(Messages.text("theme.name", name), bar.themeButton().getAccessibleText());
        assertEquals(Messages.text("theme.format", name), bar.themeButton().getTooltip().getText());
        assertEquals(icon, themeGlyph(bar).getContent());
        for (List<MenuItem> items : List.of(bar.themeButton().getItems(), appearanceItems(bar))) {
            assertEquals(List.of(name), items.stream()
                .filter(item -> item instanceof RadioMenuItem choice && choice.isSelected())
                .map(MenuItem::getText).toList());
        }
    }

    private static void assertNavyBar(TopBar bar) {
        assertEquals(Color.web("#2f5d8a"), bar.node().getBackground().getFills().getFirst().getFill());
        var menus = bar.node().lookupAll(".menu");
        assertEquals(3, menus.size());
        for (var menu : menus) {
            assertEquals(Color.web("#f6c44d"), ((Label) menu.lookup(".label")).getTextFill());
        }
        Region menu = (Region) menus.iterator().next();
        for (String state : List.of("hover", "showing", "focused")) {
            var pseudo = PseudoClass.getPseudoClass(state);
            menu.pseudoClassStateChanged(pseudo, true);
            bar.node().applyCss();
            assertEquals(Color.web("#002349", 0.28), menu.getBackground().getFills().getFirst().getFill());
            menu.pseudoClassStateChanged(pseudo, false);
        }
        TextField lookup = bar.lookupField();
        assertEquals(Color.web("#002349", 0.32), lookup.getBackground().getFills().getFirst().getFill());
        assertEquals(Color.web("#ffffff", 0.28), lookup.getBorder().getStrokes().getFirst().getTopStroke());
        var glyph = (SVGPath) bar.node().lookup(".top-bar-lookup-glyph");
        assertEquals(Color.web("#dbe8f5"), glyph.getFill());
        var focused = PseudoClass.getPseudoClass("focused");
        lookup.pseudoClassStateChanged(focused, true);
        bar.node().applyCss();
        // A thin gold edge, as in the light theme.
        assertEquals(Color.web("#f6c44d"), lookup.getBorder().getStrokes().getFirst().getTopStroke());
        assertEquals(1.0, lookup.getBorder().getStrokes().getFirst().getWidths().getTop());
        lookup.pseudoClassStateChanged(focused, false);
        bar.node().applyCss();
    }

    private static void assertActionStates(VBox root, MenuButton convert, SplitMenuButton validate) {
        assertActionGeometry(root, convert, validate);
        for (String state : List.of("hover", "armed", "showing", "focus-ring", "disabled")) {
            var pseudo = PseudoClass.getPseudoClass(state);
            convert.pseudoClassStateChanged(pseudo, true);
            validate.pseudoClassStateChanged(pseudo, true);
            assertActionGeometry(root, convert, validate);
            convert.pseudoClassStateChanged(pseudo, false);
            validate.pseudoClassStateChanged(pseudo, false);
        }
    }

    private static void assertActionGeometry(VBox root, MenuButton convert, SplitMenuButton validate) {
        root.applyCss();
        root.autosize();
        root.layout();
        assertEquals(convert.getHeight(), validate.getHeight());
        assertTrue(convert.getHeight() > 0);
        var edge = convert.getBorder().getStrokes().getFirst();
        for (MenuButton action : List.of(convert, validate)) {
            assertEquals(1, action.getBorder().getStrokes().size());
            var stroke = action.getBorder().getStrokes().getFirst();
            assertEquals(edge.getWidths(), stroke.getWidths());
            assertEquals(edge.getRadii(), stroke.getRadii());
            assertEquals(edge.getInsets(), stroke.getInsets());
            for (String child : List.of(".label", ".arrow-button")) {
                Region region = (Region) action.lookup(child);
                assertTrue(region.getBackground().getFills().stream()
                    .allMatch(fill -> Color.TRANSPARENT.equals(fill.getFill())));
            }
            Region label = (Region) action.lookup(".label");
            assertTrue(label.getBorder() == null || label.getBorder().getInsets().equals(Insets.EMPTY));
            // One thin line sets the arrow apart from the command, on its left side only.
            var line = ((Region) action.lookup(".arrow-button")).getBorder().getStrokes().getFirst();
            assertEquals(new BorderWidths(0, 0, 0, 1), line.getWidths());
            assertTrue(((Color) line.getLeftStroke()).getOpacity() > 0.3);
        }
        Region arrow = (Region) convert.lookup(".arrow");
        Region splitArrow = (Region) validate.lookup(".arrow");
        assertEquals(assertInstanceOf(SVGPath.class, arrow.getShape()).getContent(),
            assertInstanceOf(SVGPath.class, splitArrow.getShape()).getContent());
        // The arrows have one shape; their colour is their own button's ink (white on red, navy on gold in Light).
        for (Region mark : List.of(arrow, splitArrow)) {
            assertEquals(1, mark.getBackground().getFills().size());
            assertEquals(Insets.EMPTY, mark.getBackground().getFills().getFirst().getInsets());
        }
        assertEquals(8, arrow.getWidth());
        assertEquals(4, arrow.getHeight());
        assertEquals(arrow.getWidth(), splitArrow.getWidth());
        assertEquals(arrow.getHeight(), splitArrow.getHeight());
    }
}
