package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FoldingToolbarTest {
    private static boolean toolkit;

    @Test
    void printNeedsTheActivePdf() {
        for (var mode : FacturxDesktopApp.DocumentMode.values()) {
            assertFalse(FacturxDesktopApp.printReason(mode, false, false) == null);
            assertEquals(mode == FacturxDesktopApp.DocumentMode.PDF,
                FacturxDesktopApp.printReason(mode, true, false) == null);
            assertEquals(mode == FacturxDesktopApp.DocumentMode.RENDERED,
                FacturxDesktopApp.printReason(mode, false, true) == null);
        }
    }

    @Test
    void printFoldsWithZoomAndLeadsTheMenu() throws Exception {
        assumeTrue(toolkit);
        onFxThread(() -> {
            Button print = new Button();
            Button zoom = new Button();
            var paging = FacturxDesktopApp.pagingControls(print, new Label(), new Button(), new Button(),
                zoom, new Label(), new Button(), new MenuButton(), List.of());
            for (var stage : paging.stages()) {
                assertEquals(stage.visible().contains(zoom.getParent()), stage.visible().contains(print));
                if (!stage.visible().contains(print)) {
                    assertEquals(Messages.LANGUAGE.equals("en") ? "Print" : Messages.text("print"), stage.menu().getFirst().getText());
                    assertTrue(stage.menu().get(1) instanceof javafx.scene.control.SeparatorMenuItem);
                }
            }
            return null;
        });
    }

    @Test
    void translatedPagingStagesNeverElideThePage() throws Exception {
        assumeTrue(toolkit);
        onFxThread(() -> {
            var print = DesktopUi.quietIconButton(DesktopUi.PLUS_ICON, Messages.text("print"));
            var label = new Label(PdfPagePreview.pageText(0, 1));
            label.getStyleClass().add("toolbar-status");
            var paging = FacturxDesktopApp.pagingControls(print, label, new Button("<"), new Button(">"),
                new Button("-"), new Label("100%"), new Button("+"), new MenuButton("…"), List.of(new MenuItem()));
            var bar = new FoldingToolbar(new Label("XML"));
            bar.setStages(paging.controls(), paging.more(), paging.stages());
            var root = new Pane(bar);
            new Scene(root, 1100, 50).getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            root.applyCss();
            var seen = new java.util.HashSet<Integer>();
            for (int width = 1050; width >= 90; width -= 2) {
                bar.resize(width, 45);
                bar.layout();
                seen.add(bar.stage());
                assertEquals(bar.stage() < 2, print.isVisible());
                for (Node control : paging.controls()) {
                    if (control instanceof Label shown && shown.isVisible()) {
                        assertFalse(shown.isTextTruncated(), shown.getText());
                    }
                }
            }
            assertEquals(5, seen.size());
            return null;
        });
    }

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private record Fixture(FoldingToolbar bar, MenuButton more, Label label, Label compact,
        Button previous, Button next, Button zoomIn, Pane root) {
    }

    private static Fixture fixture(double width) {
        HBox tabs = new HBox(new Button("Original PDF"), new Button("XML"), new Button("Visualize from XML"));
        FoldingToolbar bar = new FoldingToolbar(tabs);
        Label label = new Label("Page 4 / 12   100%");
        Label compact = new Label("4 / 12");
        Button previous = new Button("<");
        Button next = new Button(">");
        Button zoomOut = new Button("-");
        Button zoomIn = new Button("+");
        MenuButton more = new MenuButton("...");
        MenuItem status = new MenuItem("status");
        MenuItem previousItem = new MenuItem("Previous page");
        MenuItem nextItem = new MenuItem("Next page");
        MenuItem zoomOutItem = new MenuItem("Zoom out");
        MenuItem zoomInItem = new MenuItem("Zoom in");
        List<MenuItem> navigation = List.of(previousItem, nextItem, zoomOutItem, zoomInItem);
        List<FoldingToolbar.Stage> stages = List.of(
            new FoldingToolbar.Stage(List.of(label, previous, next, zoomOut, zoomIn), List.of()),
            new FoldingToolbar.Stage(List.of(label, zoomOut, zoomIn, more), List.of(previousItem, nextItem)),
            new FoldingToolbar.Stage(List.of(label, more), navigation),
            new FoldingToolbar.Stage(List.of(compact, more), navigation),
            new FoldingToolbar.Stage(List.of(more), FoldingToolbar.menu(List.of(status), navigation)));
        bar.setStages(List.of(label, compact, previous, next, zoomOut, zoomIn, more), more, stages);
        Pane root = new Pane(bar);
        new Scene(root, width, 60);
        return new Fixture(bar, more, label, compact, previous, next, zoomIn, root);
    }

    private static void resize(Fixture fixture, double width) {
        fixture.bar().resize(width, fixture.bar().prefHeight(width));
        for (int pass = 0; pass < 3; pass++) {
            fixture.root().applyCss();
            fixture.bar().layout();
        }
    }

    @Test
    void aWideBarShowsEveryControlAndNoMenu() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        onFxThread(() -> {
            Fixture fixture = fixture(1200);
            resize(fixture, 1200);
            assertEquals(0, fixture.bar().stage());
            assertTrue(fixture.next().isManaged());
            assertFalse(fixture.more().isManaged());
            assertFalse(fixture.compact().isManaged());
            return null;
        });
    }

    @Test
    void aNarrowerBarFoldsTheArrowsFirstThenTheZoomThenTheLabelThenEverything() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        onFxThread(() -> {
            Fixture fixture = fixture(1200);
            List<Integer> stages = new ArrayList<>();
            double tabs = 0;
            for (double width = 1200; width >= 260; width -= 10) {
                resize(fixture, width);
                stages.add(fixture.bar().stage());
                tabs = width;
            }
            // The stage never goes back to a fuller one as the bar narrows, and every stage is reached.
            for (int index = 1; index < stages.size(); index++) {
                assertTrue(stages.get(index) >= stages.get(index - 1), stages.toString());
            }
            assertEquals(0, stages.get(0));
            assertTrue(stages.contains(1) && stages.contains(2) && stages.contains(3), stages.toString());

            resize(fixture, 1200);
            assertEquals(0, fixture.bar().stage());
            // Stage 1: the arrows are in the menu, the zoom is still on the bar.
            double width = fixture.bar().prefWidth(-1);
            while (fixture.bar().stage() < 1 && width > 100) {
                width -= 2;
                resize(fixture, width);
            }
            assertEquals(1, fixture.bar().stage());
            assertFalse(fixture.next().isManaged());
            assertTrue(fixture.zoomIn().isManaged());
            assertEquals(List.of("Previous page", "Next page"),
                fixture.more().getItems().stream().map(MenuItem::getText).toList());
            return null;
        });
    }

    @Test
    void theBarIsOneRowAtAnyWidth() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        onFxThread(() -> {
            Fixture fixture = fixture(1200);
            resize(fixture, 1200);
            double rowHeight = fixture.bar().prefHeight(1200);
            assertTrue(rowHeight > 0);
            for (double width : new double[] {1200, 800, 500, 400, 330, 260}) {
                resize(fixture, width);
                assertEquals(rowHeight, fixture.bar().prefHeight(width), 0.5, "width " + width);
                for (Node node : fixture.bar().getChildren()) {
                    assertTrue(node.getBoundsInParent().getMaxY() <= rowHeight + 1, "width " + width);
                }
            }
            return null;
        });
    }

    @Test
    void theNarrowestStageLeavesOnlyTheMenuWhichStatesThePage() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        onFxThread(() -> {
            Fixture fixture = fixture(1200);
            resize(fixture, 150);
            assertEquals(4, fixture.bar().stage());
            assertTrue(fixture.more().isManaged());
            assertFalse(fixture.label().isManaged());
            assertFalse(fixture.compact().isManaged());
            assertEquals("status", fixture.more().getItems().get(0).getText());
            return null;
        });
    }

    @Test
    void wrappedControlKeepsItsPreferredWidth() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        onFxThread(() -> {
            Label left = new Label("Summary");
            left.setPrefWidth(140);
            Button picker = new Button("Rule");
            picker.setMinWidth(80);
            picker.setPrefWidth(100);
            var more = new MenuButton("More");
            var bar = new FoldingToolbar(left, picker, 3);
            bar.setStages(List.of(more), more, List.of(new FoldingToolbar.Stage(List.of(more), List.of())));
            new Scene(new Pane(bar));
            bar.applyCss();
            bar.resize(210, bar.prefHeight(210));
            bar.layout();
            assertTrue(picker.getLayoutY() >= left.getBoundsInParent().getMaxY());
            assertEquals(100, picker.getWidth(), 0.01);
            return null;
        });
    }

    @Test
    void compactPageLabelDropsTheWordAndTheZoom() {
        assertEquals("4 / 12", FacturxDesktopApp.compactPageLabel(Messages.text("page") + "4 / 12   100%"));
        assertEquals("No PDF", FacturxDesktopApp.compactPageLabel("No PDF"));
        assertEquals("Opening the PDF…", FacturxDesktopApp.compactPageLabel("Opening the PDF…"));
    }

    private static <T> T onFxThread(Supplier<T> work) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }
}
