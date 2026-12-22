package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.prefs.Preferences;
import javax.imageio.ImageIO;
import javafx.application.Platform;
import javafx.scene.AccessibleAttribute;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.image.Image;
import javafx.scene.image.PixelFormat;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class StartScreenTest {
    private final Preferences prefs = Preferences.userRoot().node("peppol-utils-start-test-" + UUID.randomUUID());

    @BeforeAll
    static void toolkit() throws Exception {
        FxToolkit.require();
    }

    @AfterEach
    void cleanup() throws Exception {
        prefs.removeNode();
    }

    @Test
    void christmasMotionFollowsHiddenAncestorsAndReparenting() throws Exception {
        onFx(() -> {
            Region lights = new Region();
            StackPane village = new StackPane(lights);
            StackPane start = new StackPane(village);
            var visible = ChristmasDecor.visibleInTree(lights);
            assertTrue(visible.getValue());
            start.setVisible(false);
            assertFalse(visible.getValue());
            start.getChildren().clear();
            assertTrue(visible.getValue());
            start.getChildren().add(village);
            assertFalse(visible.getValue());
            start.setVisible(true);
            assertTrue(visible.getValue());
            assertFalse(ChristmasDecor.animate(lights).get()); // No window.
            return null;
        });
    }

    @Test
    void commandsAndRecentActionsHaveNamesAndRunFromAnEmptyWorkbench() throws Exception {
        onFx(() -> {
            RecentInvoices recent = new RecentInvoices(prefs);
            List<Object> ran = new ArrayList<>();
            StartScreen screen = new StartScreen(null, recent, ran::add, () -> ran.add("open"), () -> ran.add("test"), () -> ran.add("lookup"),
                () -> ran.add("codes"), () -> ran.add("palette"));
            layout(screen, DesktopTheme.LIGHT, 1120, 640, 1, false);
            assertEquals(Messages.text("open.invoice"), screen.openButton().queryAccessibleAttribute(AccessibleAttribute.TEXT));
            for (String name : List.of(Messages.text("open.invoice"), Messages.text("new.test.invoice.beta"), Messages.text("peppol.lookup"), Messages.text("peppol.code.lists"), Messages.text("all.commands"))) {
                Button command = button(screen, name);
                assertTrue(command.isFocusTraversable());
                command.fire();
            }
            Path path = Path.of("Examples", "Purchases", "June", "Invoice 14.xml").toAbsolutePath();
            recent.remember(path);
            recent.remember(path.resolveSibling("Invoice 15.pdf"));
            screen.applyCss();
            Button file = button(screen, Messages.text("open.format", "Invoice 14.xml"));
            assertEquals(path.toString(), file.getTooltip().getText());
            file.fire();
            assertEquals(List.of("open", "test", "lookup", "codes", "palette", path), ran);
            button(screen, Messages.text("remove.format", "Invoice 14.xml")).fire();
            assertEquals(1, recent.paths().size());
            button(screen, Messages.text("clear.recent.files")).fire();
            assertTrue(recent.paths().isEmpty());
            return null;
        });
    }

    @Test
    void themesReflowAndScrollWithAndWithoutHistory() throws Exception {
        onFx(() -> {
            RecentInvoices recent = new RecentInvoices(prefs);
            try {
                for (boolean populated : List.of(false, true)) {
                    if (populated) {
                        for (String file : List.of("March statement.xml", "INV-2026-0418.pdf", "Services.xml",
                                "Credit note 017.xml", "November invoice.pdf", "Freight 2026-11.xml",
                                "PO-3107.xml", "INV-2026-1204.pdf")) {
                            recent.remember(Path.of("Documents", "Invoices", "Purchases", file));
                        }
                    }
                    for (DesktopTheme theme : DesktopTheme.values()) {
                        for (int width : List.of(640, 1280)) {
                            StartScreen screen = screen(recent);
                            Scene scene = layout(screen, theme, width, width == 640 ? 340 : 680, 1, false);
                            assertLayout(screen, width > 640);
                            // At minimum width the history is below the commands. Show both
                            // ends of the scroll surface across the empty and populated fixtures.
                            if (width == 640 && populated) {
                                ScrollPane scroll = (ScrollPane) screen.lookup(".start-scroll");
                                Region history = (Region) screen.lookup(".start-history");
                                double top = history.localToScene(history.getLayoutBounds()).getMinY();
                                double travel = scroll.getContent().getLayoutBounds().getHeight()
                                    - scroll.getViewportBounds().getHeight();
                                scroll.setVvalue(Math.clamp((top - 12) / travel, 0, 1));
                                screen.layout();
                                var shown = history.localToScene(history.getLayoutBounds());
                                assertTrue(shown.getMinY() >= 0 && shown.getMaxY() <= scene.getHeight(),
                                    "Recent files must scroll into view");
                            }
                            snapshot(scene, theme.label + "-" + width + (populated ? "-recent" : "-empty"));
                        }
                    }
                }
                for (double zoom : List.of(0.8, 1.6)) {
                    for (DesktopTheme theme : DesktopTheme.values()) {
                        StartScreen screen = screen(recent);
                        layout(screen, theme, 640, 340, zoom, false);
                        assertLayout(screen, false);
                        var scroll = (ScrollPane) screen.lookup(".start-scroll");
                        assertTrue(scroll.getContent().getLayoutBounds().getHeight() > scroll.getViewportBounds().getHeight());
                        assertTrue(scroll.getContent().getLayoutBounds().getWidth() <= scroll.getViewportBounds().getWidth() + 1);
                    }
                }
                StartScreen highContrast = screen(recent);
                layout(highContrast, DesktopTheme.LIGHT, 640, 340, 1.6, true);
                assertLayout(highContrast, false);
            } finally {
                DesktopUi.setInterfaceZoom(1);
                ChristmasDecor.setActive(false);
            }
            return null;
        });
    }

    @Test
    void aLongFolderNeverShortensTheFileName() throws Exception {
        onFx(() -> {
            RecentInvoices recent = new RecentInvoices(prefs);
            Path folder = Path.of("Documents", "Invoices of the northern purchasing department", "Anonymized copies for the support team");
            recent.remember(folder.resolve("x".repeat(120) + ".xml"));
            recent.remember(folder.resolve("credit-note-2026-anonymized.pdf"));
            StartScreen screen = screen(recent);
            Scene scene = layout(screen, DesktopTheme.LIGHT, 1280, 680, 1, false);
            List<Label> names = screen.lookupAll(".start-history .start-row-title").stream().map(Label.class::cast).toList();
            assertEquals(2, names.size());
            for (Label name : names) {
                assertEquals(name.getText().startsWith("x"), name.isTextTruncated(), name.getText());
                assertTrue(name.getWidth() <= ((Region) name.getParent()).getWidth() + 1);
            }
            snapshot(scene, "Light-1280-long");
            return null;
        });
    }

    @Test
    void followsTheWidthAfterAGarbageCollection() throws Exception {
        onFx(() -> {
            StartScreen screen = screen(new RecentInvoices(prefs));
            layout(screen, DesktopTheme.LIGHT, 1280, 800, 1, false);
            assertLayout(screen, true);
            TestInvoicePageTest.collectGarbage();
            screen.resize(700, 900);
            screen.layout();
            assertEquals(0, GridPane.getColumnIndex(screen.lookup(".start-history")));
            return null;
        });
    }

    private static StartScreen screen(RecentInvoices recent) {
        Runnable noop = () -> { };
        return new StartScreen(new Image(StartScreenTest.class.getResource("peppol-utils-logo-128.png").toExternalForm()),
            recent, path -> { }, noop, noop, noop, noop, noop);
    }

    private static Scene layout(StartScreen screen, DesktopTheme theme, int width, int height, double zoom, boolean hc) {
        DesktopUi.setInterfaceZoom(zoom);
        ChristmasDecor.setActive(theme == DesktopTheme.CHRISTMAS && !hc);
        Scene scene = new Scene(screen, width, height);
        scene.getStylesheets().add(StartScreenTest.class.getResource("peppol-utils.css").toExternalForm());
        HighContrastMode.apply(scene.getStylesheets(), hc ? Color.BLACK : HighContrastMode.MODENA_DEFAULT_BASE, theme);
        screen.setStyle("-fx-font-size: " + (12 * zoom) + "px;");
        screen.applyCss();
        screen.resize(width, height);
        screen.layout();
        return scene;
    }

    private static void assertLayout(StartScreen screen, boolean wide) {
        Region history = (Region) screen.lookup(".start-history");
        Region actions = (Region) screen.lookup(".start-actions");
        assertEquals(wide ? 1 : 0, GridPane.getColumnIndex(history));
        double zoom = DesktopUi.interfaceZoom().get();
        assertTrue(screen.openButton().getHeight() <= 100 * zoom, "Primary row exceeds its content");
        for (var node : screen.lookupAll(".start-actions .start-row")) {
            Button button = (Button) node;
            assertTrue(button.getHeight() >= 30 * zoom, button.getAccessibleText());
        }
        assertTrue(wide ? history.getLayoutX() >= actions.getWidth() : history.getLayoutY() >= actions.getHeight());
        for (var node : screen.lookupAll(".start-actions .label, .start-features .label")) {
            Label label = (Label) node;
            assertFalse(label.isTextTruncated(), label.getText() + " at zoom " + zoom);
        }
        assertTrue(screen.lookupAll(".label").stream()
            .anyMatch(n -> n instanceof Label l && Messages.text("with.an.invoice.open").equals(l.getText())));
    }

    private static Button button(StartScreen screen, String name) {
        return screen.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(button -> name.equals(button.getAccessibleText())).findFirst().orElseThrow();
    }

    /** Supply -Dstart.shots=<directory> to keep the off-screen scenes used for review. */
    private static void snapshot(Scene scene, String name) throws Exception {
        String dir = System.getProperty("start.shots");
        if (dir == null) {
            return;
        }
        var image = scene.snapshot(null);
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        BufferedImage png = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        png.setRGB(0, 0, width, height, pixels, 0, width);
        Path output = Files.createDirectories(Path.of(dir)).resolve(name + ".png");
        ImageIO.write(png, "png", output.toFile());
    }

    private static void onFx(java.util.concurrent.Callable<Void> work) throws Exception {
        FutureTask<Void> task = new FutureTask<>(work);
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
