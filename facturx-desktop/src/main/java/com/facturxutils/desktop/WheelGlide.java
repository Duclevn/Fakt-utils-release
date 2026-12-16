package com.facturxutils.desktop;

import javafx.animation.AnimationTimer;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.collections.ListChangeListener;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.stage.PopupWindow;
import javafx.stage.Window;
import org.fxmisc.richtext.CodeArea;

/**
 * The mouse wheel on Windows, for everything in a scene that scrolls: scroll panes, lists, tables and the XML editor,
 * also those added later. JavaFX 25 divides what the wheel sends by the display scale, so a notch that moves 40 pixels
 * at 100% moves 20 at 200%; here it has the same way at every scale.
 *
 * <p>A notch then lets the view glide, as far as in a browser; JavaFX jumps there in one frame. Every frame covers a
 * share of the way that is left, by the time that has passed: turning the wheel on only adds to the way, and where
 * frames are slow (no graphics card) the view arrives as soon. Turning it back, a key, a click or the program
 * scrolling the view ends the glide, and one view glides at a time. The small steps of touchpads and fine wheels are
 * smooth already and are shown at once, as is every step under Windows' reduced motion.
 */
final class WheelGlide {
    /** A notch moves 100 pixels at Windows' default of three lines, where JavaFX moves 40. */
    static final double TRAVEL = 2.5;
    private static final boolean WINDOWS = System.getProperty("os.name", "").startsWith("Windows");
    /** After this time 63% of the way is done, after three times as long 95%. */
    private static final double TIME_CONSTANT = 0.040;
    private static final String FILTERED = "peppol-utils.wheel-filter";

    /** What the wheel scrolls; kept in the properties of its node. */
    private interface View {
        /** Whether there is room that way (down when positive); if not, the wheel goes to what is around the view. */
        boolean canScroll(double pixels);

        void scroll(double pixels);

        /** The wheel turned over the view, before it scrolls. */
        default void wheelTurned() {
        }

        /** A glide begins, or has moved the view: what {@link #disturbed} compares with. */
        void remember();

        /** Whether something else has scrolled or changed the view since. */
        boolean disturbed();

        /** The smallest step it can make on a display of this scale: text between two pixels would shimmer. */
        default double grid(double scale) {
            return 1 / scale;
        }
    }

    private final Scene scene;
    private final AnimationTimer frames = new AnimationTimer() {
        @Override
        public void handle(long now) {
            double seconds = lastFrame == 0 ? 1 / 60.0 : (now - lastFrame) / 1e9;
            lastFrame = now;
            advance(seconds);
        }
    };
    /** The view the event now on its way to its target is for. */
    private View chosen;
    /** The view that glides, null without one. */
    private View gliding;
    private long lastFrame;
    /** The way still to go, and the part of a step of it that the frames so far have left out. */
    private double left;
    private double part;
    /** The view the last fine step was for, and the part of a pixel it left out. */
    private View stepped;
    private double stepPart;

    private WheelGlide(Scene scene) {
        this.scene = scene;
    }

    static void install(Scene scene) {
        if (!WINDOWS || scene.getProperties().containsKey(WheelGlide.class)) {
            return;
        }
        WheelGlide glide = new WheelGlide(scene);
        scene.getProperties().put(WheelGlide.class, glide);
        undoDisplayScale(scene);
        scene.addEventFilter(ScrollEvent.SCROLL, glide::choose);
        scene.addEventFilter(KeyEvent.KEY_PRESSED, event -> glide.stop());
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> glide.stop());
    }

    /** Also for the windows that controls open by themselves: the list of a combo box. */
    static void installOnPopups() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    if (window instanceof PopupWindow && window.getScene() != null) {
                        install(window.getScene());
                    }
                }
            }
        });
    }

    /** Ends a glide in the scene of {@code node}, before its content is replaced. */
    static void stop(Node node) {
        if (node.getScene() != null && node.getScene().getProperties().get(WheelGlide.class) instanceof WheelGlide glide) {
            glide.stop();
        }
    }

    /** Lets the wheel over {@code node}, which lies on the editor, scroll the editor. */
    static void scrollUnder(Node node, CodeArea editor) {
        node.getProperties().put(View.class, viewOf(editor));
        listen(node);
    }

    /** Gives every wheel event of {@code scene} the way it has at 100% display scale. */
    private static void undoDisplayScale(Scene scene) {
        var dispatcher = scene.getEventDispatcher();
        scene.setEventDispatcher((event, tail) -> {
            Window window = scene.getWindow();
            Event sent = event instanceof ScrollEvent scroll && window != null && fromWheel(scroll)
                ? scaled(scroll, window.getOutputScaleX(), window.getOutputScaleY()) : event;
            return dispatcher.dispatchEvent(sent, tail);
        });
    }

    /** Not a finger on a touch screen, whose way is measured on the screen and right as it is. */
    private static boolean fromWheel(ScrollEvent event) {
        return event.getEventType() == ScrollEvent.SCROLL && !event.isDirect() && !event.isInertia()
            && event.getTouchCount() == 0;
    }

    static ScrollEvent scaled(ScrollEvent event, double scaleX, double scaleY) {
        if (scaleX == 1 && scaleY == 1) {
            return event;
        }
        return new ScrollEvent(event.getEventType(),
            event.getSceneX(), event.getSceneY(), event.getScreenX(), event.getScreenY(),
            event.isShiftDown(), event.isControlDown(), event.isAltDown(), event.isMetaDown(),
            event.isDirect(), event.isInertia(),
            event.getDeltaX() * scaleX, event.getDeltaY() * scaleY,
            event.getTotalDeltaX() * scaleX, event.getTotalDeltaY() * scaleY,
            event.getMultiplierX(), event.getMultiplierY(),
            event.getTextDeltaXUnits(), event.getTextDeltaX() * scaleX,
            event.getTextDeltaYUnits(), event.getTextDeltaY() * scaleY,
            event.getTouchCount(), event.getPickResult()).copyFor(event.getSource(), event.getTarget());
    }

    /** Whether the wheel turned by whole notches; a touchpad or a fine wheel sends parts of one. */
    static boolean wholeNotches(double deltaY, double multiplierY) {
        double notches = multiplierY == 0 ? 0 : Math.abs(deltaY / multiplierY);
        return notches > 0.5 && Math.abs(notches - Math.rint(notches)) < 0.001;
    }

    /** Finds the innermost view under the pointer that can go that way. It gets the event in its own turn. */
    private void choose(ScrollEvent event) {
        chosen = null;
        double way = -event.getDeltaY() * TRAVEL;
        if (fromWheel(event) && event.getDeltaX() == 0 && way != 0
            && !event.isControlDown() && !event.isShiftDown() && !event.isAltDown() && !event.isMetaDown()) {
            for (Node node = event.getTarget() instanceof Node target ? target : null; node != null; node = node.getParent()) {
                View view = viewOf(node);
                if (view != null && view.canScroll(way)) {
                    chosen = view;
                    // In time for this event: what scrolls has handlers of its own, so it is on the event's way already.
                    listen(node);
                    return;
                }
            }
        }
        stop();
    }

    private static void listen(Node node) {
        if (node.getProperties().putIfAbsent(FILTERED, true) == null) {
            node.addEventFilter(ScrollEvent.SCROLL, WheelGlide::arrived);
        }
    }

    private static void arrived(ScrollEvent event) {
        if (event.getSource() instanceof Node node && node.getScene() != null
            && node.getScene().getProperties().get(WheelGlide.class) instanceof WheelGlide glide
            && glide.chosen != null && glide.chosen == node.getProperties().get(View.class)) {
            glide.chosen = null;
            glide.scroll(viewOf(node), event);
        }
    }

    private void scroll(View view, ScrollEvent event) {
        double way = -event.getDeltaY() * TRAVEL;
        event.consume();
        view.wheelTurned();
        boolean glide = !Motion.reduced() && wholeNotches(event.getDeltaY(), event.getMultiplierY());
        if (!glide || gliding != view || way > 0 != left > 0 || view.disturbed()) {
            stop();
        }
        if (!glide) {
            if (stepped != view) {
                stepped = view;
                stepPart = 0;
            }
            double due = stepPart + way;
            double whole = onGrid(view, due);
            stepPart = due - whole;
            if (whole != 0) {
                view.scroll(whole);
            }
            return;
        }
        left += way;
        if (gliding == null) {
            gliding = view;
            view.remember();
            lastFrame = 0;
            frames.start();
        }
    }

    private void advance(double seconds) {
        if (gliding.disturbed() || !gliding.canScroll(left)) {
            stop();
            return;
        }
        double step = Math.abs(left) < 0.5 ? left : left * (1 - Math.exp(-seconds / TIME_CONSTANT));
        left -= step;
        double due = part + step;
        double whole = onGrid(gliding, due);
        part = due - whole;
        if (whole != 0) {
            gliding.scroll(whole);
            gliding.remember();
        }
        if (left == 0) {
            stop();
        }
    }

    private double onGrid(View view, double pixels) {
        Window window = scene.getWindow();
        double grid = view.grid(window == null ? 1 : window.getOutputScaleY());
        return Math.rint(pixels / grid) * grid;
    }

    private void stop() {
        frames.stop();
        gliding = null;
        left = 0;
        part = 0;
    }

    private static View viewOf(Node node) {
        if (node.hasProperties() && node.getProperties().get(View.class) instanceof View known) {
            return known;
        }
        View view = switch (node) {
            case ScrollPane pane -> new PaneView(pane);
            case VirtualFlow<?> flow when flow.isVertical() -> new FlowView(flow);
            case CodeArea editor -> new EditorView(editor);
            default -> null;
        };
        if (view != null) {
            node.getProperties().put(View.class, view);
        }
        return view;
    }

    private static final class PaneView implements View {
        private final ScrollPane pane;
        private double shown;
        private double range;

        PaneView(ScrollPane pane) {
            this.pane = pane;
        }

        private double currentRange() {
            return pane.getContent() == null ? 0
                : pane.getContent().getLayoutBounds().getHeight() - pane.getViewportBounds().getHeight();
        }

        @Override
        public boolean canScroll(double pixels) {
            return currentRange() >= 1 && (pixels > 0 ? pane.getVvalue() < 1 : pane.getVvalue() > 0);
        }

        @Override
        public void scroll(double pixels) {
            pane.setVvalue(Math.max(0, Math.min(1, pane.getVvalue() + pixels / currentRange())));
        }

        @Override
        public void remember() {
            shown = pane.getVvalue();
            range = currentRange();
        }

        @Override
        public boolean disturbed() {
            return pane.getScene() == null || pane.getVvalue() != shown || currentRange() != range;
        }
    }

    /** The rows of a list or a table. */
    private static final class FlowView implements View {
        private final VirtualFlow<?> flow;
        private int count;

        FlowView(VirtualFlow<?> flow) {
            this.flow = flow;
        }

        @Override
        public boolean canScroll(double pixels) {
            IndexedCell<?> first = flow.getFirstVisibleCell();
            IndexedCell<?> last = flow.getLastVisibleCell();
            if (first == null || last == null) {
                return false;
            }
            return pixels > 0
                ? last.getIndex() < flow.getCellCount() - 1 || last.getLayoutY() + last.getHeight() > flow.getViewportLength() + 0.5
                : first.getIndex() > 0 || first.getLayoutY() < -0.5;
        }

        /**
         * With a touch screen JavaFX hides the scroll bar after a second and does not scroll without it. Its own
         * wheel handler shows the bar again; the event it gets here has no way to go.
         */
        @Override
        public void wheelTurned() {
            if (Platform.isSupported(ConditionalFeature.INPUT_TOUCH) && flow.getOnScroll() != null) {
                flow.getOnScroll().handle(new ScrollEvent(ScrollEvent.SCROLL, 0, 0, 0, 0, false, false, false, false,
                    false, false, 0, 0, 0, 0, 0, 0, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            }
        }

        @Override
        public void scroll(double pixels) {
            flow.scrollPixels(pixels);
        }

        @Override
        public void remember() {
            count = flow.getCellCount();
        }

        @Override
        public boolean disturbed() {
            return flow.getScene() == null || flow.getCellCount() != count;
        }
    }

    private static final class EditorView implements View {
        private final CodeArea editor;
        private int caret;
        private int length;

        EditorView(CodeArea editor) {
            this.editor = editor;
        }

        @Override
        public boolean canScroll(double pixels) {
            return true;
        }

        @Override
        public void scroll(double pixels) {
            editor.scrollYBy(pixels);
        }

        @Override
        public void remember() {
            caret = editor.getCaretPosition();
            length = editor.getLength();
        }

        /** Find and the findings put the caret on what they show. */
        @Override
        public boolean disturbed() {
            return editor.getScene() == null || editor.getCaretPosition() != caret || editor.getLength() != length;
        }

        /** Flowless rounds every step to whole pixels, half ones always down the page. */
        @Override
        public double grid(double scale) {
            return 1;
        }
    }
}
