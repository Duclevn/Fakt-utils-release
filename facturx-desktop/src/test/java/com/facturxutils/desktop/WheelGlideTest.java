package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.function.DoubleSupplier;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import org.fxmisc.flowless.VirtualizedScrollPane;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class WheelGlideTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    @Test
    void theXmlEditorGlides() throws Exception {
        CodeArea editor = onFx(() -> new CodeArea(IntStream.range(0, 500).mapToObj(i -> "line " + i)
            .collect(Collectors.joining("\n"))));
        Scene scene = onFx(() -> scene(new StackPane(new VirtualizedScrollPane<>(editor)), 500, 400));
        onFx(() -> {
            layout(scene);
            editor.scrollYBy(1000);
            layout(scene);
            return null;
        });
        glides(scene, editor, () -> editor.estimatedScrollYProperty().getValue());
    }

    @Test
    void aListGlides() throws Exception {
        ListView<String> list = onFx(() -> {
            ListView<String> view = new ListView<>();
            IntStream.range(0, 500).forEach(i -> view.getItems().add("row " + i));
            view.setFixedCellSize(28);
            return view;
        });
        Scene scene = onFx(() -> scene(new StackPane(list), 500, 400));
        onFx(() -> {
            layout(scene);
            list.scrollTo(100);
            layout(scene);
            return null;
        });
        VirtualFlow<?> flow = onFx(() -> (VirtualFlow<?>) list.lookup(".virtual-flow"));
        glides(scene, flow, () -> flow.getFirstVisibleCell().getIndex() * 28 - flow.getFirstVisibleCell().getLayoutY());
    }

    @Test
    void aListInAPageGoesFirstAndHandsOverAtItsEnd() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only on Windows");
        ListView<String> list = onFx(() -> {
            ListView<String> view = new ListView<>();
            IntStream.range(0, 20).forEach(i -> view.getItems().add("row " + i));
            view.setFixedCellSize(28);
            view.setMinHeight(200);
            view.setMaxHeight(200);
            return view;
        });
        ListView<String> empty = onFx(ListView::new);
        ScrollPane page = onFx(() -> new ScrollPane(new VBox(list, empty, new Rectangle(100, 2000))));
        Scene scene = onFx(() -> scene(page, 500, 400));
        onFx(() -> {
            layout(scene);
            // Fine steps show at once.
            wheel(list.lookup(".virtual-flow"), -10);
            layout(scene);
            assertEquals(0, page.getVvalue(), "the list has room");
            list.scrollTo(19);
            layout(scene);
            wheel(list.lookup(".virtual-flow"), -10);
            assertTrue(page.getVvalue() > 0, "the list is at its end");
            double before = page.getVvalue();
            wheel(empty.lookup(".virtual-flow"), -10);
            assertTrue(page.getVvalue() > before, "an empty list has nothing to scroll");
            return null;
        });
    }

    @Test
    void whatLiesOnTheEditorScrollsItAndFindEndsTheGlide() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only on Windows");
        assumeTrue(!onFx(Motion::reduced), "Windows shows no animations");
        CodeArea editor = onFx(() -> new CodeArea("line\n".repeat(500)));
        Rectangle card = onFx(() -> new Rectangle(50, 50));
        Scene scene = onFx(() -> scene(new StackPane(new VirtualizedScrollPane<>(editor), card), 500, 400));
        onFx(() -> {
            WheelGlide.scrollUnder(card, editor);
            layout(scene);
            editor.scrollYToPixel(0);
            layout(scene);
            wheel(card, -10);
            layout(scene);
            assertEquals(25, editor.estimatedScrollYProperty().getValue(), 1);
            wheel(card, -400);
            editor.moveTo(3);
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            layout(scene);
            assertEquals(25, editor.estimatedScrollYProperty().getValue(), 1);
            return null;
        });
    }

    @Test
    void fineStepsUpAndDownTheEditorComeBackToTheSamePlace() throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only on Windows");
        CodeArea editor = onFx(() -> new CodeArea("line\n".repeat(500)));
        Scene scene = onFx(() -> scene(new StackPane(new VirtualizedScrollPane<>(editor)), 500, 400));
        onFx(() -> {
            layout(scene);
            editor.scrollYToPixel(1000);
            layout(scene);
            double start = editor.estimatedScrollYProperty().getValue();
            for (double delta : new double[] {-1, 1}) {
                for (int step = 0; step < 20; step++) {
                    wheel(editor, delta);
                    layout(scene);
                }
                assertEquals(delta < 0 ? start + 50 : start, editor.estimatedScrollYProperty().getValue(), 1.01);
            }
            return null;
        });
    }

    private static Scene scene(Parent root, double width, double height) {
        Scene scene = new Scene(root, width, height);
        WheelGlide.install(scene);
        return scene;
    }

    private static void glides(Scene scene, Node view, DoubleSupplier position) throws Exception {
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only on Windows");
        assumeTrue(!onFx(Motion::reduced), "Windows shows no animations");
        // A scene without a window is laid out only when asked; a shown one is laid out on every frame, and
        // Flowless needs that between two steps of the editor.
        AnimationTimer pulse = onFx(() -> {
            AnimationTimer timer = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    layout(scene);
                }
            };
            timer.start();
            return timer;
        });
        try {
            glidesOnFrames(scene, view, position);
        } finally {
            onFx(() -> {
                pulse.stop();
                return null;
            });
        }
    }

    private static void glidesOnFrames(Scene scene, Node view, DoubleSupplier position) throws Exception {
        double start = onFx(position::getAsDouble);
        onFx(() -> {
            wheel(view, -40);
            wheel(view, -40);
            layout(scene);
            assertEquals(start, position.getAsDouble(), 0.01, "nothing jumps");
            return null;
        });
        arrives(scene, position, start + 200);
        onFx(() -> {
            wheel(view, 10);
            layout(scene);
            assertEquals(start + 175, position.getAsDouble(), 1, "a touchpad step shows at once");
            return null;
        });
        // A key ends a glide: what it does must not be scrolled away.
        onFx(() -> {
            wheel(view, -400);
            Event.fireEvent(view, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F8, false, false, false, false));
            return null;
        });
        Thread.sleep(150);
        onFx(() -> {
            layout(scene);
            assertEquals(start + 175, position.getAsDouble(), 1);
            return null;
        });
    }

    private static void arrives(Scene scene, DoubleSupplier position, double end) throws Exception {
        double[] now = new double[1];
        // A busy machine slows the glide's frames, never its end: wait for it by the clock, not by a count.
        long deadline = System.nanoTime() + 5_000_000_000L;
        while (System.nanoTime() < deadline) {
            onFx(() -> {
                layout(scene);
                now[0] = position.getAsDouble();
                return null;
            });
            assertTrue(now[0] <= end + 1, "past the end: " + now[0] + " of " + end);
            if (Math.abs(now[0] - end) < 1) {
                return;
            }
            Thread.sleep(10);
        }
        assertEquals(end, now[0], 1);
    }

    private static void layout(Scene scene) {
        Parent root = scene.getRoot();
        root.applyCss();
        root.layout();
    }

    private static void wheel(Node node, double deltaY) {
        Event.fireEvent(node, new ScrollEvent(ScrollEvent.SCROLL, 10, 10, 10, 10, false, false, false, false, false,
            false, 0, deltaY, 0, deltaY, 40, 40, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
            ScrollEvent.VerticalTextScrollUnits.LINES, deltaY * 3 / 40, 0, null));
    }

    private static <T> T onFx(java.util.concurrent.Callable<T> work) throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        FutureTask<T> task = new FutureTask<>(work);
        Platform.runLater(task);
        return task.get(30, TimeUnit.SECONDS);
    }
}
