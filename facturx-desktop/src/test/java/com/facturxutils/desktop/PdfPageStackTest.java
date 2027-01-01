package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.facturxutils.desktop.PdfPagePreview.PdfRenderTarget;
import com.facturxutils.desktop.PdfPagePreview.RenderedPdfPage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PdfPageStackTest {
    private static final double A4_WIDTH = 595;
    private static final double A4_HEIGHT = 842;
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    /** A document of {@code pages} A4 pages whose renderer records which pages it was asked for. */
    private static PdfPageStack.Source source(int pages, List<Integer> asked, int failingPage) {
        double[] widths = new double[pages];
        double[] heights = new double[pages];
        Arrays.fill(widths, A4_WIDTH);
        Arrays.fill(heights, A4_HEIGHT);
        return new PdfPageStack.Source(widths, heights, (index, zoom, target, cancelled) -> {
            asked.add(index);
            if (index == failingPage) {
                throw new IllegalStateException("page " + index + " is damaged");
            }
            return new RenderedPdfPage(new int[] {0xFFFFFFFF}, 1, 1, index, pages, zoom);
        });
    }

    private static PdfPageStack stackIn(double width, double height) {
        return stackIn(width, height, Runnable::run);
    }

    private static PdfPageStack stackIn(double width, double height, java.util.concurrent.Executor executor) {
        PdfPageStack stack = new PdfPageStack(executor, () -> new PdfRenderTarget(width - 48, 1.0));
        StackPane root = new StackPane(stack.scrollPane());
        Scene scene = new Scene(root, width, height);
        WheelGlide.install(scene);
        scene.getStylesheets().add(FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
        layout(root);
        return stack;
    }

    private static void layout(StackPane root) {
        for (int pass = 0; pass < 3; pass++) {
            root.applyCss();
            root.layout();
        }
    }

    private static void layoutOf(PdfPageStack stack) {
        layout((StackPane) stack.scrollPane().getParent());
    }

    private static PdfPageStack shown(int pages, int startPage, int failingPage,
        List<Integer> asked, java.util.function.Consumer<PdfPageStack> before) throws Exception {
        return onFxThread(() -> {
            PdfPageStack created = stackIn(700, 600);
            before.accept(created);
            created.show(source(pages, asked, failingPage), 1.0, startPage, null);
            layoutOf(created);
            return created;
        });
    }

    @Test
    void everyPageHasAPlaceholderButOnlyThePagesInViewAreRendered() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(40, 0, -1, asked, created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));

        List<Integer> rendered = onFxThread(stack::renderedPages);
        assertEquals(40, (int) onFxThread(stack::pageCount));
        assertTrue(rendered.contains(0), rendered.toString());
        // A page is about 920 px tall here: the view shows one or two, and one neighbour each side is kept.
        assertTrue(rendered.size() <= 4, rendered.toString());
        assertFalse(rendered.contains(10), rendered.toString());
        assertFalse(asked.contains(39), asked.toString());
    }

    @Test
    void theCurrentPageFollowsTheScrollAndThePagesBehindItAreGivenBack() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> changes = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(40, 0, -1, new ArrayList<>(), created -> created.setOnPageChanged(changes::add));
        waitUntil(() -> stack.renderedPages().contains(0));

        onFxThread(() -> {
            stack.scrollPane().setVvalue(0.5);
            return null;
        });
        waitUntil(() -> stack.renderedPages().contains(stack.currentPage()));

        int page = onFxThread(stack::currentPage);
        // Halfway down 40 pages is about page 20.
        assertTrue(page >= 18 && page <= 22, "page " + page);
        List<Integer> rendered = onFxThread(stack::renderedPages);
        assertFalse(rendered.contains(0), rendered.toString());
        assertTrue(rendered.size() <= 4, rendered.toString());
        assertTrue(changes.contains(page), changes.toString());
    }

    @Test
    void aPageStaysCentredInTheCardWhetherOrNotTheScrollBarTakesALane() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        for (int pages : new int[] {40, 1}) {
            PdfPageStack stack = shown(pages, 0, -1, new ArrayList<>(), created -> { });
            double[] gaps = onFxThread(() -> {
                layoutOf(stack);
                javafx.scene.Node slot = stack.scrollPane().lookup(".pdf-page-slot");
                var pane = stack.scrollPane().localToScene(stack.scrollPane().getBoundsInLocal());
                var sheet = slot.localToScene(slot.getLayoutBounds());
                return new double[] {sheet.getMinX() - pane.getMinX(), pane.getMaxX() - sheet.getMaxX()};
            });
            assertEquals(gaps[0], gaps[1], 1.0, pages + " page(s): left " + gaps[0] + ", right " + gaps[1]);
        }
    }

    @Test
    void aRenderWaitingInTheQueueIsCancelledWhenItsPageLeavesTheWindow() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        java.util.Queue<Runnable> queue = new java.util.concurrent.ConcurrentLinkedQueue<>();
        PdfPageStack stack = onFxThread(() -> {
            PdfPageStack created = stackIn(700, 600, queue::add);
            created.show(source(40, asked, -1), 1.0, 0, null);
            layoutOf(created);
            return created;
        });
        // The executor is busy: the renders for the first pages wait in its queue.
        waitUntil(() -> !queue.isEmpty());
        int queuedForTheTop = queue.size();

        onFxThread(() -> {
            stack.jumpToPage(30);
            return null;
        });
        // The executor gets to its queue only now.
        onFxThread(() -> {
            Runnable task;
            while ((task = queue.poll()) != null) {
                task.run();
            }
            return null;
        });
        waitUntil(() -> stack.renderedPages().contains(30));

        assertTrue(queuedForTheTop >= 1);
        assertTrue(asked.stream().allMatch(page -> page >= 27), "rendered pages that were no longer wanted: " + asked);
    }

    @Test
    void jumpingToAPageScrollsToItsTopAndRendersIt() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(40, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));

        onFxThread(() -> {
            stack.jumpToPage(10);
            return null;
        });
        waitUntil(() -> stack.renderedPages().contains(10));

        assertEquals(10, (int) onFxThread(stack::currentPage));
        assertFalse(onFxThread(stack::renderedPages).contains(0));
        onFxThread(() -> {
            stack.jumpToPage(10_000);
            return null;
        });
        assertEquals(39, (int) onFxThread(stack::currentPage));
    }

    @Test
    void zoomingKeepsTheSamePageInView() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(40, 12, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(12));
        assertEquals(12, (int) onFxThread(stack::currentPage));

        onFxThread(() -> {
            stack.setZoom(1.6);
            layoutOf(stack);
            return null;
        });
        waitUntil(() -> stack.renderedPages().contains(12));

        assertEquals(12, (int) onFxThread(stack::currentPage));
        assertEquals(1.6, onFxThread(stack::zoom), 1e-9);
    }

    @Test
    void aZoomedPageKeepsItsOldImageUntilTheNewOneIsThere() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        java.util.Queue<Runnable> queue = new java.util.concurrent.ConcurrentLinkedQueue<>();
        PdfPageStack stack = onFxThread(() -> {
            PdfPageStack created = stackIn(2000, 600, queue::add);
            created.show(source(40, new ArrayList<>(), -1), 1.0, 5, null);
            layoutOf(created);
            return created;
        });
        waitUntil(() -> {
            runAll(queue);
            return stack.renderedPages().contains(5);
        });
        javafx.scene.image.ImageView view = onFxThread(() -> (javafx.scene.image.ImageView)
            ((javafx.scene.layout.Pane) ((javafx.scene.layout.Pane) stack.scrollPane().getContent())
                .getChildren().get(5)).getChildren().get(0));
        var old = onFxThread(view::getImage);

        onFxThread(() -> {
            stack.setZoom(1.2);
            layoutOf(stack);
            return null;
        });
        waitUntil(() -> !queue.isEmpty());
        assertTrue(onFxThread(view::isVisible));
        assertEquals(old, onFxThread(view::getImage), "the page must not turn white");
        waitUntil(() -> {
            runAll(queue);
            return stack.renderedPages().contains(5);
        });
        assertFalse(old == onFxThread(view::getImage), "rendered at the new zoom");

        // Scrolled away, a scaled image is given back like any other.
        onFxThread(() -> {
            stack.setZoom(1.4);
            layoutOf(stack);
            return null;
        });
        waitUntil(() -> !queue.isEmpty());
        onFxThread(() -> {
            stack.jumpToPage(30);
            return null;
        });
        assertEquals(null, onFxThread(view::getImage));
    }

    /** A move to a display of another scale renders the page in view again for it; the same scale does not. */
    @Test
    void anotherDisplayScaleRendersThePageInViewAgain() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        double[] scale = {1.0};
        PdfPageStack stack = onFxThread(() -> {
            PdfPageStack created = new PdfPageStack(Runnable::run, () -> new PdfRenderTarget(400, scale[0]));
            StackPane root = new StackPane(created.scrollPane());
            new Scene(root, 700, 600);
            layout(root);
            created.show(source(3, asked, -1), 1.0, 0, null);
            layout(root);
            return created;
        });
        waitUntil(() -> stack.renderedPages().contains(0));
        int before = asked.size();

        onFxThread(() -> {
            stack.renderTargetChanged();
            return null;
        });
        assertEquals(before, asked.size(), "the same scale renders nothing again: " + asked);

        onFxThread(() -> {
            scale[0] = 2.0;
            stack.renderTargetChanged();
            return null;
        });
        waitUntil(() -> asked.size() > before && stack.renderedPages().contains(0));
        assertTrue(asked.subList(before, asked.size()).contains(0), asked.toString());
    }

    @Test
    void aPageAsWideAsTheViewGetsSharperWhenZoomed() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(1, 0, -1, asked, created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        onFxThread(() -> {
            stack.setZoom(1.5);
            layoutOf(stack);
            return null;
        });
        waitUntil(() -> asked.size() == 2 && stack.renderedPages().contains(0));
        assertEquals(List.of(0, 0), asked);
    }

    @Test
    void aSinglePixelOfRoundingDoesNotResizeTheSheetButSmallStepsAccumulate() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(1, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        onFxThread(() -> {
            StackPane root = (StackPane) stack.scrollPane().getParent();
            var column = (javafx.scene.layout.Pane) stack.scrollPane().getContent();
            var page = (javafx.scene.layout.Region) column.getChildren().getFirst();
            double initial = page.getPrefWidth();
            for (int width : new int[] {701, 700, 701}) {
                root.resize(width, 600);
                layout(root);
                assertEquals(initial, page.getPrefWidth(), 0.01);
            }
            root.resize(702, 600);
            layout(root);
            assertEquals(initial + 2, page.getPrefWidth(), 0.01);
            return null;
        });
    }

    @Test
    void aPageThatJustFitsTheViewDoesNotJumpBetweenTwoSizes() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(1, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        var hidden = javafx.css.PseudoClass.getPseudoClass("no-overflow");
        List<Boolean> idle = onFxThread(() -> {
            StackPane root = (StackPane) stack.scrollPane().getParent();
            var column = (javafx.scene.layout.Pane) stack.scrollPane().getContent();
            var page = (javafx.scene.layout.Region) column.getChildren().getFirst();
            List<Boolean> states = new ArrayList<>();
            // From a page shorter than the view to one that is taller.
            for (int width = 400; width <= 560; width += 2) {
                root.resize(width, 600);
                layout(root);
                double settled = page.getPrefWidth();
                for (int frame = 0; frame < 4; frame++) {
                    root.applyCss();
                    root.layout();
                    assertEquals(settled, page.getPrefWidth(), 0.01, "at width " + width);
                }
                boolean fits = column.getHeight() <= stack.scrollPane().getViewportBounds().getHeight() + 0.5;
                assertEquals(fits, stack.scrollPane().getPseudoClassStates().contains(hidden), "at width " + width);
                states.add(fits);
            }
            return states;
        });
        assertTrue(idle.contains(true) && idle.contains(false), idle.toString());
    }

    @Test
    void growingTheViewRefreshesAnUndersizedRasterButShrinkingReusesIt() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(1, 0, -1, asked, created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        onFxThread(() -> {
            var root = (StackPane) stack.scrollPane().getParent();
            for (double width : new double[] {720, 750, 1000}) {
                root.resize(width, 600);
                layout(root);
            }
            assertEquals(List.of(0), asked);
            return null;
        });
        waitUntil(() -> asked.size() == 2 && stack.renderedPages().contains(0));
        onFxThread(() -> {
            var root = (StackPane) stack.scrollPane().getParent();
            root.resize(600, 600);
            layout(root);
            return null;
        });
        Thread.sleep(300);
        assertEquals(List.of(0, 0), asked);
    }

    @Test
    void firstShowsTheRequestedPageThenPrefetchesInTravelOrder() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(40, 12, -1, asked, created -> { });
        waitUntil(() -> stack.renderedPages().size() == 3);
        assertEquals(List.of(12, 13, 11), asked);
        onFxThread(() -> {
            stack.jumpToPage(6);
            return null;
        });
        waitUntil(() -> stack.renderedPages().size() == 3);
        assertEquals(List.of(12, 13, 11, 6, 5, 7), asked);
    }

    private static void runAll(java.util.Queue<Runnable> queue) {
        for (Runnable task = queue.poll(); task != null; task = queue.poll()) {
            task.run();
        }
    }

    @Test
    void aDocumentShownAgainComesBackToTheSamePlace() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(10, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        for (double place : new double[] {0, 0.37, 0.8, 1}) {
            onFxThread(() -> {
                stack.scrollPane().setVvalue(place);
                stack.scrollPane().setHvalue(place);
                PdfPageStack.Position left = stack.position();
                int page = stack.currentPage();
                stack.release();
                stack.scrollPane().setHvalue(0.5);
                assertEquals(null, stack.position());
                stack.show(source(10, new ArrayList<>(), -1), 1.0, page, null);
                stack.restore(left);
                layoutOf(stack);
                return null;
            });
            waitUntil(() -> !stack.renderedPages().isEmpty());
            assertEquals(place, onFxThread(() -> stack.scrollPane().getVvalue()), 0.0005);
            assertEquals(place, onFxThread(() -> stack.scrollPane().getHvalue()), 0.0005);
        }
    }

    @Test
    void aWheelNotchGlidesAndAFineStepShowsAtOnce() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(10, 2, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(2));
        assumeTrue(!onFxThread(Motion::reduced), "Windows shows no animations");
        assumeTrue(System.getProperty("os.name").startsWith("Windows"), "only on Windows");
        var pane = stack.scrollPane();
        List<Double> way = Collections.synchronizedList(new ArrayList<>());
        double range = onFxThread(() -> pane.getContent().getLayoutBounds().getHeight()
            - pane.getViewportBounds().getHeight());
        double start = onFxThread(() -> {
            pane.vvalueProperty().addListener((obs, was, now) -> way.add(now.doubleValue()));
            double before = pane.getVvalue();
            wheel(pane, -40);
            wheel(pane, -40);
            assertEquals(before, pane.getVvalue(), "nothing jumps");
            return before;
        });
        waitUntil(() -> Math.abs((pane.getVvalue() - start) * range - 200) < 0.01);
        assertTrue(way.size() >= 2, way.toString());
        assertEquals(way.stream().sorted().toList(), List.copyOf(way), "always forwards");

        onFxThread(() -> {
            double before = pane.getVvalue();
            wheel(pane, -10);
            assertEquals(25, (pane.getVvalue() - before) * range, 0.01, "a touchpad is smooth already");
            return null;
        });

        // Turned back, it does not first go on to the old end.
        onFxThread(() -> {
            double before = pane.getVvalue();
            wheel(pane, -400);
            wheel(pane, 40);
            way.clear();
            way.add(before);
            return null;
        });
        waitUntil(() -> Math.abs((way.get(0) - pane.getVvalue()) * range - 100) < 0.01);

        // Whatever else scrolls the pane wins.
        onFxThread(() -> {
            wheel(pane, -400);
            stack.jumpToPage(7);
            return null;
        });
        double jumped = onFxThread(pane::getVvalue);
        Thread.sleep(200);
        assertEquals(jumped, onFxThread(pane::getVvalue));
    }

    private static void wheel(javafx.scene.Node node, double deltaY) {
        javafx.event.Event.fireEvent(node, wheelEvent(deltaY));
    }

    private static javafx.scene.input.ScrollEvent wheelEvent(double deltaY) {
        return new javafx.scene.input.ScrollEvent(javafx.scene.input.ScrollEvent.SCROLL,
            10, 10, 10, 10, false, false, false, false, false, false, 0, deltaY, 0, deltaY, 40, 40,
            javafx.scene.input.ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
            javafx.scene.input.ScrollEvent.VerticalTextScrollUnits.LINES, deltaY * 3 / 40, 0, null);
    }

    @Test
    void aNotchIsANotchAtEveryDisplayScale() {
        // What JavaFX 25 sends for one notch at 200%, measured: 20 pixels, 1.5 lines, multiplier 40.
        var scaled = WheelGlide.scaled(wheelEvent(-20), 2, 2);
        assertEquals(-40, scaled.getDeltaY());
        assertEquals(-3, scaled.getTextDeltaY());
        assertTrue(WheelGlide.wholeNotches(scaled.getDeltaY(), scaled.getMultiplierY()));
        assertTrue(WheelGlide.wholeNotches(40 / 1.5 * 1.5, 40));
        assertTrue(WheelGlide.wholeNotches(-26, 13), "two notches of one line each");
        assertFalse(WheelGlide.wholeNotches(20, 40));
        assertFalse(WheelGlide.wholeNotches(40 * 119 / 120.0, 40));
        assertFalse(WheelGlide.wholeNotches(0, 0));
    }

    @Test
    void zoomingInEnlargesAPageAlreadyAsWideAsTheColumn() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(3, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));
        // An A4 page is wider than the test column, so at 100% it fits the column's width.
        double[] widths = onFxThread(() -> {
            javafx.scene.layout.Region page = (javafx.scene.layout.Region)
                ((javafx.scene.layout.Pane) stack.scrollPane().getContent()).getChildren().get(0);
            double fitted = page.getPrefWidth();
            double viewport = stack.scrollPane().getViewportBounds().getWidth();
            stack.setZoom(1.5);
            layoutOf(stack);
            return new double[] {fitted, page.getPrefWidth(), viewport};
        });

        assertTrue(widths[0] <= widths[2], "fits at 100%: " + Arrays.toString(widths));
        assertEquals(widths[0] * 1.5, widths[1], 0.5);
        assertTrue(widths[1] > widths[2], "wider than the view at 150%: " + Arrays.toString(widths));
    }

    @Test
    void aPageThatCannotBeRenderedIsReportedAndTheOthersStillShow() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Throwable> failures = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(5, 0, 1, new ArrayList<>(), created -> created.setOnFailure(failures::add));
        waitUntil(() -> !failures.isEmpty() && stack.renderedPages().contains(0));

        assertTrue(failures.get(0).getMessage().contains("page 1"), failures.toString());
        assertFalse(onFxThread(stack::renderedPages).contains(1));
    }

    @Test
    void aQuickXmlVisitOnlyRetainsTheCurrentPageAndReusesItOnReturn() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Integer> asked = Collections.synchronizedList(new ArrayList<>());
        PdfPageStack stack = shown(30, 7, -1, asked, created -> { });
        waitUntil(() -> stack.renderedPages().size() == 3);
        onFxThread(() -> {
            var position = stack.position();
            stack.suspend();
            assertEquals(List.of(7), stack.renderedPages());
            assertEquals(position, stack.position());
            stack.resume();
            assertEquals(position, stack.position());
            return null;
        });
        waitUntil(() -> stack.renderedPages().size() == 3);
        assertEquals(1, Collections.frequency(asked, 7));
    }

    @Test
    void aStaleSeedIsSharpenedOnceTheViewportIsKnown() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        var asked = Collections.synchronizedList(new ArrayList<Integer>());
        PdfPageStack stack = onFxThread(() -> {
            PdfPageStack created = stackIn(900, 600);
            created.show(source(1, asked, -1), 1, 0,
                new RenderedPdfPage(new int[] {0xFFFFFFFF}, 1, 1, 0, 1, 1));
            layoutOf(created);
            assertEquals(List.of(0), created.renderedPages());
            return created;
        });
        waitUntil(() -> !asked.isEmpty() && stack.renderedPages().contains(0));
        assertEquals(List.of(0), asked);
    }

    @Test
    void releasingDropsTheDocumentAndEveryImage() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        PdfPageStack stack = shown(5, 0, -1, new ArrayList<>(), created -> { });
        waitUntil(() -> stack.renderedPages().contains(0));

        onFxThread(() -> {
            stack.release();
            return null;
        });

        assertFalse(onFxThread(stack::hasPages));
        assertTrue(onFxThread(stack::renderedPages).isEmpty());
        assertEquals(0, (int) onFxThread(stack::pageCount));
    }

    @Test
    void theLabelNamesThePageAndTheZoom() {
        assertEquals(Messages.text("page") + "3 / 12   100%", PdfPagePreview.pageLabelText(2, 12, 1.0));
        assertEquals(Messages.text("page") + "1 / 1   150%", PdfPagePreview.pageLabelText(0, 1, 1.5));
    }

    private static void waitUntil(BooleanSupplier condition) throws Exception {
        for (int attempt = 0; attempt < 250; attempt++) {
            if (onFxThread(condition::getAsBoolean)) {
                return;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("the condition was not reached in time");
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
