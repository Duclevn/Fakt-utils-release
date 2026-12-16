package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.stage.Stage;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/** A finding card can be read to its end wherever its line is. */
class FindingCardRoomTest {
    private static final int LINES = 100;
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
        if (toolkit) {
            // Closing this test's window must not stop JavaFX for the tests after it.
            Platform.setImplicitExit(false);
        }
    }

    @Test
    void aCardNearTheEndComesIntoViewAndTakesItsRoomAway() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        try (Editor editor = new Editor()) {
            fx(() -> {
                editor.area.showParagraphAtBottom(LINES - 1);
                return null;
            });
            settle();
            double text = fx(() -> editor.area.getTotalHeightEstimate());
            for (int line : new int[] {LINES - 1, LINES - 5, LINES - 12}) {
                editor.show(line, 150);
                editor.assertCardInView("line " + (line + 1));
            }
            editor.show(LINES - 1, 150);
            fx(() -> {
                editor.overlay.hide();
                return null;
            });
            settle();
            assertEquals(text, fx(() -> editor.area.getTotalHeightEstimate()), 5, "no room is left under the text");
        }
    }

    @Test
    void aCardTallerThanTheEditorScrollsToItsEnd() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        try (Editor editor = new Editor()) {
            for (int line : new int[] {LINES - 1, 50}) {
                Region card = editor.show(line, 420);
                boolean endSeen = false;
                for (int step = 0; step < 60 && !endSeen; step++) {
                    fx(() -> {
                        editor.area.scrollYBy(15);
                        return null;
                    });
                    settle();
                    endSeen = fx(() -> card.isVisible()
                        && card.getLayoutY() + card.getHeight() <= editor.area.getHeight() + 1);
                }
                assertTrue(endSeen, "the end of the card under line " + (line + 1) + " can be reached");
            }
        }
    }

    @Test
    void theRoomStaysAsTallAsTheCardNeedsWhileTheEditorScrollsAndShrinks() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        try (Editor editor = new Editor()) {
            double text = fx(() -> editor.area.getLayoutBounds().getHeight());
            editor.show(LINES - 4, 260);
            fx(() -> {
                editor.stage.setHeight(editor.stage.getHeight() - text / 2);
                return null;
            });
            settle();
            for (int step = 0; step < 24; step++) {
                int by = step < 12 ? 40 : -40;
                fx(() -> {
                    editor.area.scrollYBy(by);
                    return null;
                });
                settle();
                double room = fx(() -> editor.area.lookupAll(".paragraph-box").stream()
                    .mapToDouble(box -> ((Region) box).getHeight()).max().orElse(0));
                assertTrue(room <= 300, "step " + step + ": the last line is " + room + "px tall");
            }
        }
    }

    /** An editor 300px tall in a window of its own: positions on the screen need one. */
    private static final class Editor implements AutoCloseable {
        private final CodeArea area;
        private final FindingCardOverlay overlay;
        private final Stage stage;

        private Editor() throws Exception {
            area = fx(() -> new CodeArea(IntStream.rangeClosed(1, LINES).mapToObj(line -> "<line>" + line + "</line>")
                .collect(Collectors.joining("\n"))));
            overlay = fx(() -> {
                area.setParagraphGraphicFactory(XmlFolding.of(area).gutter());
                return new FindingCardOverlay(area);
            });
            stage = fx(() -> {
                Stage window = new Stage();
                window.setOpacity(0);
                window.setScene(new Scene(new StackPane(new VirtualizedScrollPane<>(area), overlay), 600, 300));
                window.show();
                return window;
            });
            settle();
        }

        private Region show(int paragraph, double height) throws Exception {
            Region card = fx(() -> {
                Region content = new Region();
                content.setMinHeight(height);
                content.setPrefHeight(height);
                area.showParagraphAtTop(Math.max(0, paragraph - 4));
                overlay.show(content, paragraph, paragraph, false);
                return content;
            });
            settle();
            settle();
            return card;
        }

        private void assertCardInView(String where) throws Exception {
            String state = fx(() -> {
                Region card = (Region) overlay.getChildren().getLast();
                boolean whole = card.isVisible() && card.getLayoutY() >= 0
                    && card.getLayoutY() + card.getHeight() <= area.getHeight() + 1;
                return whole ? "" : card.isVisible() + " " + card.getLayoutY() + " to "
                    + (card.getLayoutY() + card.getHeight()) + " in " + area.getHeight();
            });
            assertEquals("", state, where);
        }

        @Override
        public void close() throws Exception {
            fx(() -> {
                stage.close();
                return null;
            });
        }
    }

    private static <T> T fx(Callable<T> work) throws Exception {
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    /** Several pulses: the card brings itself into view in rounds. */
    private static void settle() throws Exception {
        for (int round = 0; round < 8; round++) {
            Thread.sleep(20);
            fx(() -> null);
        }
    }
}
