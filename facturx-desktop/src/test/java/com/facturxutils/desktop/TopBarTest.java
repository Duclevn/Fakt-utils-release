package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.geometry.Bounds;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;

/** The title bar on Windows and on a Mac. The Mac's own menu bar and window buttons can only be checked on a Mac. */
class TopBarTest {
    /** JavaFX 27 colours the window buttons by a colour scheme: dark buttons on Light and Christmas, light ones on Dark and Dimmed. */
    @Test
    void theWindowButtonsContrastWithTheBar() {
        assertEquals(javafx.application.ColorScheme.LIGHT, TopBar.captionScheme(javafx.scene.paint.Color.web("#f6f8fb")));
        assertEquals(javafx.application.ColorScheme.LIGHT, TopBar.captionScheme(javafx.scene.paint.Color.WHITE));
        assertEquals(javafx.application.ColorScheme.DARK, TopBar.captionScheme(javafx.scene.paint.Color.web("#1e1e1e")));
        assertEquals(javafx.application.ColorScheme.DARK, TopBar.captionScheme(javafx.scene.paint.Color.web("#2b3340")));
    }

    @Test
    void aMacHasTheMenusInItsMenuBarAndABarItsWindowButtonsFit() throws Exception {
        onFxThread(() -> {
            assumeTrue(Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW));
            TopBar bar = bar(true);
            HeaderBar header = bar.windowHeader(new Stage());
            layOut(header, 1200);
            MenuBar menus = menus(bar);
            assertTrue(menus.isUseSystemMenuBar());
            assertFalse(menus.isManaged());
            assertEquals(List.of(Messages.text("open.action"), Messages.text("new.test.invoice.beta"), Messages.text("save.changes"), Messages.text("save.as"), Messages.text("close.invoice")), fileItems(menus));
            assertEquals(38, header.getHeight());
            assertSearchInTheMiddle(bar, 1200);
        });
    }

    @Test
    void windowsKeepsTheMenusInTheBar() throws Exception {
        onFxThread(() -> {
            assumeTrue(Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW));
            TopBar bar = bar(false);
            HeaderBar header = bar.windowHeader(new Stage());
            layOut(header, 1200);
            MenuBar menus = menus(bar);
            assertFalse(menus.isUseSystemMenuBar());
            assertTrue(menus.isManaged() && menus.getWidth() > 0);
            assertEquals(Messages.text("exit"), fileItems(menus).getLast());
            assertEquals(36, header.getHeight());
            assertSearchInTheMiddle(bar, 1200);
        });
    }

    @Test
    void languageMenuFitsAfterAboutAt1100() throws Exception {
        onFxThread(() -> {
            TopBar bar = bar(false);
            var requested = new java.util.ArrayList<String>();
            bar.installLanguageMenu(requested::add);
            var root = new StackPane(bar.node());
            var scene = new Scene(root, 1100, 80);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            root.applyCss();
            root.layout();
            var menus = menus(bar);
            assertEquals(4, menus.getMenus().size());
            var menu = menus.getMenus().getLast();
            assertEquals(Messages.LANGUAGE.toUpperCase(java.util.Locale.ROOT), menu.getText());
            assertEquals(5, menu.getItems().size());
            assertTrue(menus.getWidth() >= menus.minWidth(-1));
            var item = (javafx.scene.control.RadioMenuItem) menu.getItems().get(1);
            item.setSelected(true);
            item.fire();
            assertEquals(List.of("fr"), requested);
            assertEquals(Messages.LANGUAGE.equals("fr"), item.isSelected());
        });
    }

    @Test
    void documentActionsFitAt1100() throws Exception {
        onFxThread(() -> {
            var row = new FacturxDesktopApp().documentRow();
            var scene = new Scene(row, 1100, 60);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            row.applyCss();
            row.layout();
            for (String selector : List.of(".validate-split", ".convert-menu")) {
                var button = (javafx.scene.control.MenuButton) row.lookup(selector);
                assertTrue(button.getWidth() >= Math.floor(button.prefWidth(-1)), button.getText());
                assertTrue(button.localToScene(button.getLayoutBounds()).getMaxX() <= 1100);
            }
        });
    }

    @Test
    void translatedDocumentAt1400() throws Exception {
        onFxThread(() -> {
            var row = new FacturxDesktopApp().documentRow();
            var scene = new Scene(row, 1400, 80);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            row.applyCss();
            row.layout();
            assertEquals(row.lookup(".convert-menu").getLayoutY(), row.lookup(".validate-split").getLayoutY(), 1);

            var overview = new InvoiceOverview(endpoint -> {});
            overview.setCardWidth(290);
            overview.update(null, "UBL XML", List.of(), List.of());
            var root = new StackPane(overview.node());
            new Scene(root, 290, 880).getStylesheets().addAll(scene.getStylesheets());
            root.applyCss();
            root.layout();
            int measured = 0;
            for (var node : root.lookupAll(".overview-label")) {
                if (node instanceof javafx.scene.control.Label label) {
                    for (String word : label.getText().split(" |(?<=-)")) {
                        var text = new javafx.scene.text.Text(word);
                        text.setFont(label.getFont());
                        assertTrue(label.getWidth() >= text.getLayoutBounds().getWidth(), word);
                    }
                    measured++;
                }
            }
            assertTrue(measured > 5);
        });
    }

    private static TopBar bar(boolean mac) {
        Runnable none = () -> { };
        return new TopBar(mac, new SimpleObjectProperty<>(DesktopTheme.LIGHT), new SimpleBooleanProperty(false),
            none, none, none, none, none, none, none, none, none, none, none, none, text -> { });
    }

    private static void layOut(HeaderBar header, double width) {
        StackPane root = new StackPane(header);
        Scene scene = new Scene(root, width, 400);
        scene.getStylesheets().add(TopBarTest.class.getResource("peppol-utils.css").toExternalForm());
        for (int pass = 0; pass < 2; pass++) {
            root.applyCss();
            root.layout();
        }
    }

    private static MenuBar menus(TopBar bar) {
        return (MenuBar) bar.node().lookup(".top-bar-menu-bar");
    }

    private static List<String> fileItems(MenuBar menus) {
        return menus.getMenus().getFirst().getItems().stream().map(MenuItem::getText).filter(text -> text != null).toList();
    }

    private static void assertSearchInTheMiddle(TopBar bar, double width) {
        Node search = bar.lookupField();
        assertEquals(Messages.text("search.peppol"), search.getAccessibleText());
        Bounds place = search.localToScene(search.getLayoutBounds());
        assertTrue(place.getWidth() > 200);
        assertEquals(width / 2, place.getCenterX(), 1);
    }

    private static void onFxThread(Runnable work) throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(work, null);
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }
}
