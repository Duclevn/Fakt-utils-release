package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.event.EventType;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

class CodeListsPageTest {
    @Test
    void theSearchKeepsItsPlaceAndTwoThirdsOfThePageInEveryList() throws Exception {
        onFxThread(() -> {
            CodeListsPage page = new CodeListsPage(link -> { }, () -> { });
            Scene scene = new Scene(new StackPane(page.node()), 1380, 800);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            TabPane tabs = (TabPane) page.node().lookup(".code-lists-tabs");
            for (double width : new double[] {1380, 900}) {
                ((StackPane) scene.getRoot()).resize(width, 800);
                Bounds first = null;
                for (Tab tab : tabs.getTabs()) {
                    tabs.getSelectionModel().select(tab);
                    scene.getRoot().applyCss();
                    scene.getRoot().layout();
                    Region content = (Region) tab.getContent();
                    Node search = content.lookup(".code-lists-search");
                    Bounds bounds = search.localToScene(search.getLayoutBounds());
                    assertEquals(content.getWidth() * 2 / 3, bounds.getWidth(), 8, tab.getText() + " at " + width);
                    if (first == null) {
                        first = bounds;
                    }
                    assertEquals(first, bounds, tab.getText() + " at " + width);
                }
            }
        });
    }

    @Test
    void narrowFiltersKeepTheirNamesAndTheSameChoices() throws Exception {
        onFxThread(() -> {
            try {
                DesktopUi.setInterfaceZoom(1.6);
                CodeListsPage page = new CodeListsPage(link -> { }, () -> { });
                var root = new StackPane(page.node());
                root.setStyle("-fx-font-size: 19.2px;");
                Scene scene = new Scene(root, 654, 500);
                scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
                layOut(scene, 654);
                var filters = root.lookupAll(".code-lists-filter");
                assertEquals(3, filters.size());
                for (int width : new int[] {654, 998, 1380}) {
                    layOut(scene, width);
                    for (Node node : filters) {
                        var box = (javafx.scene.control.ComboBox<?>) node;
                        assertEquals(box.getAccessibleText(), box.getButtonCell().getText());
                        assertFalse(box.getButtonCell().isTextTruncated(), box.getAccessibleText() + " at " + width);
                        assertEquals(0, box.getSelectionModel().getSelectedIndex());
                    }
                }
            } finally {
                DesktopUi.setInterfaceZoom(1);
            }
        });
    }

    @Test
    void theTableEndsWhereTheSearchEndsUntilTheGapIsDragged() throws Exception {
        onFxThread(() -> {
            CodeListsPage page = new CodeListsPage(link -> { }, () -> { });
            Scene scene = new Scene(new StackPane(page.node()), 1380, 800);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            TabPane tabs = (TabPane) page.node().lookup(".code-lists-tabs");
            for (double width : new double[] {1380, 900, 1913, 1001}) {
                for (Tab tab : tabs.getTabs()) {
                    tabs.getSelectionModel().select(tab);
                    layOut(scene, width);
                    assertEquals(right(tab, ".code-lists-search"), right(tab, ".code-lists-table-card"), 0.5,
                        tab.getText() + " at " + width);
                }
            }

            Tab tab = tabs.getSelectionModel().getSelectedItem();
            double before = right(tab, ".code-lists-table-card");
            Node gap = tab.getContent().lookup(".code-lists-gap");
            Bounds place = gap.localToScene(gap.getLayoutBounds());
            assertEquals(before, place.getMinX(), 0.5, "the gap starts where the table ends");
            assertEquals(DesktopUi.ZONE_GAP, place.getWidth(), 0.5);
            mouse(gap, MouseEvent.MOUSE_PRESSED, 3);
            layOut(scene, 1001);
            assertEquals(before, right(tab, ".code-lists-table-card"), 0.5, "a press alone moves nothing");
            mouse(gap, MouseEvent.MOUSE_DRAGGED, 3 - 120);
            layOut(scene, 1001);
            assertEquals(before - 120, right(tab, ".code-lists-table-card"), 1);
        });
    }

    private static void mouse(Node node, EventType<MouseEvent> type, double x) {
        Point2D scene = node.localToScene(x, 5);
        Event.fireEvent(node, new MouseEvent(type, scene.getX(), scene.getY(), scene.getX(), scene.getY(),
            MouseButton.PRIMARY, 1, false, false, false, false, true, false, false, true, false, true, null));
    }

    private static void layOut(Scene scene, double width) {
        ((StackPane) scene.getRoot()).resize(width, 800);
        scene.getRoot().applyCss();
        scene.getRoot().layout();
    }

    private static double right(Tab tab, String selector) {
        Node node = tab.getContent().lookup(selector);
        return node.localToScene(node.getLayoutBounds()).getMaxX();
    }

    @Test
    void aListIsBuiltWhenItIsFirstShownAndKept() throws Exception {
        onFxThread(() -> {
            CodeListsPage page = new CodeListsPage(link -> { }, () -> { });
            TabPane tabs = (TabPane) page.node().lookup(".code-lists-tabs");
            assumeTrue(tabs.getTabs().size() > 1, "the bundled catalog has several lists");
            assertEquals(1, tabs.getTabs().stream().filter(tab -> tab.getContent() != null).count());
            page.selectAdjacentList(1);
            Node second = tabs.getTabs().get(1).getContent();
            assertEquals(2, tabs.getTabs().stream().filter(tab -> tab.getContent() != null).count());
            page.selectAdjacentList(-1);
            page.selectAdjacentList(1);
            assertSame(second, tabs.getTabs().get(1).getContent());
        });
    }

    @Test
    void ctrlTabMovesBetweenTheListsAndWrapsAround() throws Exception {
        onFxThread(() -> {
            CodeListsPage page = new CodeListsPage(link -> { }, () -> { });
            TabPane tabs = (TabPane) page.node().lookup(".code-lists-tabs");
            int count = tabs.getTabs().size();
            assumeTrue(count > 1, "the bundled catalog has several lists");

            page.selectAdjacentList(1);
            assertEquals(1, tabs.getSelectionModel().getSelectedIndex());
            page.selectAdjacentList(-1);
            page.selectAdjacentList(-1);
            assertEquals(count - 1, tabs.getSelectionModel().getSelectedIndex());
            page.selectAdjacentList(1);
            assertEquals(0, tabs.getSelectionModel().getSelectedIndex());
        });
    }

    @Test
    void changingTheListPutsTheCursorInItsSearch() throws Exception {
        CodeListsPage[] page = new CodeListsPage[1];
        Scene[] scene = new Scene[1];
        onFxThread(() -> {
            page[0] = new CodeListsPage(link -> { }, () -> { });
            scene[0] = new Scene(new VBox(new TextField("another field of the window"), page[0].node()), 1380, 800);
            scene[0].getRoot().applyCss();
            scene[0].getRoot().layout();
            page[0].focusSearch();
        });
        for (int step = 0; step < 3; step++) {
            onFxThread(() -> page[0].selectAdjacentList(1));
            onFxThread(() -> {
                TabPane tabs = (TabPane) page[0].node().lookup(".code-lists-tabs");
                Node content = tabs.getSelectionModel().getSelectedItem().getContent();
                assertSame(content.lookup(".code-lists-search"), scene[0].getFocusOwner());
            });
        }
    }

    private static void onFxThread(Runnable work) throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(work, null);
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }
}
