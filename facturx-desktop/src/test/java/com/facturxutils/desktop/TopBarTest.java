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
            assertEquals(List.of("Open", "New test invoice (beta)", "Save changes", "Save as", "Close invoice"), fileItems(menus));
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
            assertEquals("Exit", fileItems(menus).getLast());
            assertEquals(36, header.getHeight());
            assertSearchInTheMiddle(bar, 1200);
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
        assertEquals("Search Peppol", search.getAccessibleText());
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
