package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Control;
import javafx.scene.control.MenuButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import org.junit.jupiter.api.Test;

/** Pointing at a control that has no outline must not draw a box around it, and no click draws a thick one. */
class HoverOutlineTest {
    private static final PseudoClass HOVER = PseudoClass.getPseudoClass("hover");

    @Test
    void noStyleClassGetsAnOutlineOnlyWhileItIsPointedAt() throws Exception {
        assertEquals(List.of(), onFxThread(HoverOutlineTest::boxedOnHover));
    }

    /** The 2px ring is for keyboard work alone ({@link FocusRing}). */
    @Test
    void noStyleClassGetsAThickOutlineFromAClickOrThePointer() throws Exception {
        assertEquals(List.of(), onFxThread(HoverOutlineTest::thickOnClick));
    }

    @Test
    void drawerButtonGetsItsThickOutlineOnlyDuringNavigation() throws Exception {
        assertEquals(List.of(), onFxThread(() -> {
            Button toggle = new Button("Show validation");
            toggle.getStyleClass().add("quiet-icon-button");
            TextField field = new TextField();
            field.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
            VBox root = new VBox(toggle, field);
            Scene scene = new Scene(root);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            FocusRing ring = new FocusRing();
            for (boolean highContrast : List.of(false, true)) {
                HighContrastMode.apply(scene.getStylesheets(),
                    highContrast ? Color.BLACK : HighContrastMode.MODENA_DEFAULT_BASE, DesktopTheme.LIGHT);
                for (KeyCode code : List.of(KeyCode.TAB, KeyCode.ENTER, KeyCode.F5, KeyCode.DOWN, KeyCode.SPACE)) {
                    ring.keyPressed(new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
                    boolean navigation = code == KeyCode.TAB || code == KeyCode.DOWN;
                    if (!navigation) {
                        ring.focusMoved();
                    }
                    ring.update(toggle, true);
                    root.applyCss();
                    assertEquals(navigation, thicklyOutlined(toggle), code + " highContrast=" + highContrast);
                    ring.update(field, true);
                    root.applyCss();
                    // High Contrast always shows a focused field with 2px: there the colour alone says nothing.
                    assertEquals(highContrast, thicklyOutlined(field), code.toString());
                }
            }
            return List.of();
        }));
    }

    private static List<String> onFxThread(Callable<List<String>> work) throws Exception {
        FxToolkit.require();
        FutureTask<List<String>> verify = new FutureTask<>(work);
        Platform.runLater(verify);
        return verify.get(60, TimeUnit.SECONDS);
    }

    private static TreeSet<String> styleClasses() throws IOException {
        var classes = new TreeSet<String>();
        try (var input = HoverOutlineTest.class.getResourceAsStream("peppol-utils.css")) {
            String css = new String(input.readAllBytes(), StandardCharsets.UTF_8)
                .replaceAll("(?s)/\\*.*?\\*/", "").replaceAll("(?s)\\{[^}]*}", " ");
            var names = Pattern.compile("\\.([a-z][\\w-]*)").matcher(css);
            while (names.find()) {
                classes.add(names.group(1));
            }
        }
        classes.remove("root");
        assertTrue(classes.contains("drawer-result") && classes.contains("quiet-icon-button"));
        return classes;
    }

    private static List<String> thickOnClick() throws IOException {
        String base = HoverOutlineTest.class.getResource("peppol-utils.css").toExternalForm();
        List<Supplier<Control>> kinds = List.of(Button::new, ToggleButton::new, MenuButton::new, ComboBox<String>::new,
            TextField::new);
        List<String> thick = new ArrayList<>();
        for (DesktopTheme theme : DesktopTheme.values()) {
            VBox root = new VBox();
            for (String name : styleClasses()) {
                for (Supplier<Control> kind : kinds) {
                    Control control = kind.get();
                    control.setId(name);
                    control.getStyleClass().add(name);
                    root.getChildren().add(control);
                }
            }
            Scene scene = new Scene(root);
            scene.getStylesheets().add(base);
            HighContrastMode.apply(scene.getStylesheets(), HighContrastMode.MODENA_DEFAULT_BASE, theme);
            root.applyCss();
            // A mark drawn with a thicker line at rest, such as an out-of-date finding's dot, is no highlight.
            root.getChildren().removeIf(node -> thicklyOutlined((Region) node));
            for (String state : List.of("focused", "hover", "armed", "pressed", "showing")) {
                root.getChildren().forEach(node ->
                    node.pseudoClassStateChanged(PseudoClass.getPseudoClass(state), true));
                root.applyCss();
                for (Node node : root.getChildren()) {
                    if (thicklyOutlined((Region) node)) {
                        thick.add(theme.label + " " + node.getClass().getSimpleName() + " ." + node.getId()
                            + ":" + state);
                    }
                }
            }
        }
        return thick;
    }

    private static List<String> boxedOnHover() throws IOException {
        var classes = styleClasses();
        String base = HoverOutlineTest.class.getResource("peppol-utils.css").toExternalForm();
        List<Supplier<ButtonBase>> kinds = List.of(Button::new, ToggleButton::new, MenuButton::new);
        List<String> boxed = new ArrayList<>();
        for (DesktopTheme theme : DesktopTheme.values()) {
            VBox root = new VBox();
            for (String name : classes) {
                for (Supplier<ButtonBase> kind : kinds) {
                    ButtonBase control = kind.get();
                    control.setText(name);
                    control.getStyleClass().add(name);
                    root.getChildren().add(control);
                }
            }
            Scene scene = new Scene(root);
            scene.getStylesheets().add(base);
            HighContrastMode.apply(scene.getStylesheets(), HighContrastMode.MODENA_DEFAULT_BASE, theme);
            root.applyCss();
            List<Boolean> atRest = root.getChildren().stream().map(node -> outlined((Region) node)).toList();
            root.getChildren().forEach(node -> node.pseudoClassStateChanged(HOVER, true));
            root.applyCss();
            for (int i = 0; i < atRest.size(); i++) {
                ButtonBase control = (ButtonBase) root.getChildren().get(i);
                if (!atRest.get(i) && outlined(control)) {
                    boxed.add(theme.label + " " + control.getClass().getSimpleName() + " ." + control.getText());
                }
            }
        }
        return boxed;
    }

    private static boolean outlined(Region region) {
        return outlinedOver(0, region);
    }

    private static boolean thicklyOutlined(Region region) {
        return outlinedOver(1, region);
    }

    private static boolean outlinedOver(double width, Region region) {
        return region.getBorder() != null && region.getBorder().getStrokes().stream().anyMatch(stroke ->
            visible(stroke.getTopStroke()) && visible(stroke.getLeftStroke())
                && stroke.getWidths().getTop() > width && stroke.getWidths().getLeft() > width);
    }

    private static boolean visible(Paint paint) {
        return !(paint instanceof Color color) || color.getOpacity() > 0;
    }
}
