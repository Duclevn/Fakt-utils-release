package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.function.Supplier;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.binding.BooleanExpression;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Bounds;
import javafx.scene.Group;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.canvas.Canvas;
import javafx.scene.canvas.GraphicsContext;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.Paint;
import javafx.scene.shape.Circle;
import javafx.scene.shape.Ellipse;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.QuadCurveTo;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.transform.Scale;
import javafx.stage.Stage;

/**
 * The Christmas appearance's decorations: the snow lying on the top bar, the frosted pines
 * beside the search field, the falling snow (in the top bar, and on the start screen while no invoice is
 * open), the street of the start screen, the string of lights on the status bar and the holly by the
 * Overview title. All of it is drawn here from original vector shapes; none of it takes the mouse, holds
 * focus or covers a control, and none of it shows outside the Christmas appearance.
 *
 * <p>The snow and the twinkling lights run only while {@link #snowRunning()} holds: the Christmas
 * appearance is on, the user keeps "Falling snow" checked and Windows does not ask for reduced motion.
 * Each layer also pauses while its window is minimized or not focused. A frame draws at most a few dozen
 * circles, capped at 30 frames a second.</p>
 */
final class ChristmasDecor {
    /** The Christmas sheet is in force: chosen, not Dark, not Windows High Contrast. */
    private static final ReadOnlyBooleanWrapper ACTIVE = new ReadOnlyBooleanWrapper(false);
    /** The user's "Falling snow" choice. */
    static final BooleanProperty SNOW_WANTED = new SimpleBooleanProperty(true);

    static final Color PINE_MID = Color.web("#2c8558");
    static final Color PINE_LIGHT = Color.web("#3fa06c");
    static final Color GOLD = Color.web("#f2c14e");
    /** The Christmas sheet's -bar-surface. */
    static final Color CRANBERRY = Color.web("#a8162d");
    static final Color CRANBERRY_DEEP = Color.web("#9b1328");
    static final Color BERRY = Color.web("#ff4f5e");
    static final Color SNOW_EDGE = Color.web("#c9d3df");

    private static final String FROST_PINES = "M26 38v-5h-9l5-6h-3l5-6h-3l6-9 6 9h-3l5 6h-3l5 6h-9v5Z"
        + "M46 39v-5H35l7-8h-4l6-8h-3l6-10 7 10h-4l7 8h-4l7 8H49v5Z";
    private static final String FROST_GLINTS = "M47 0l1 4 4 1-4 1-1 4-1-4-4-1 4-1ZM14 5l1 3 3 1-3 1-1 3-1-3-3-1 3-1Z";
    private static final String LEAF_LEFT = "M17 4.6 C13 1 8.6 2.4 6 1.4 C7.6 3.4 6.4 5.6 8.6 7 C11 8.4 14 6.8 17 6Z";
    private static final String LEAF_RIGHT = "M17 4.6 C21 1 25.4 2.4 28 1.4 C26.4 3.4 27.6 5.6 25.4 7 C23 8.4 20 6.8 17 6Z";

    private ChristmasDecor() {
    }

    static ReadOnlyBooleanProperty active() {
        return ACTIVE.getReadOnlyProperty();
    }

    static void setActive(boolean active) {
        ACTIVE.set(active);
    }

    /** Snow shows: Christmas with "Falling snow" checked. */
    static BooleanBinding snowShown() {
        return ACTIVE.getReadOnlyProperty().and(SNOW_WANTED);
    }

    /**
     * Snow falls and lights twinkle: the snow shows and Windows does not ask for reduced motion
     * (Settings > Accessibility > Visual effects > Animation effects). With reduced motion the flakes stay
     * where they are and the lights stay lit.
     */
    static BooleanBinding snowRunning() {
        ReadOnlyBooleanProperty reduced = reducedMotion();
        return snowShown().and(reduced.not());
    }

    // A hidden Start screen stays attached when an invoice opens. Stop its clocks too.
    static ObservableValue<Boolean> visibleInTree(Node node) {
        return node.visibleProperty().and(BooleanExpression.booleanExpression(
            node.parentProperty().flatMap(ChristmasDecor::visibleInTree).orElse(true)));
    }

    static BooleanBinding animate(Node node) {
        ObservableValue<Boolean> live = node.sceneProperty().flatMap(Scene::windowProperty)
            .flatMap(window -> {
                BooleanBinding active = window.showingProperty().and(window.focusedProperty());
                return window instanceof Stage stage ? active.and(stage.iconifiedProperty().not()) : active;
            });
        return snowRunning().and(BooleanExpression.booleanExpression(live.orElse(false)))
            .and(BooleanExpression.booleanExpression(visibleInTree(node)));
    }

    static ReadOnlyBooleanProperty reducedMotion() {
        try {
            return Platform.getPreferences().reducedMotionProperty();
        } catch (RuntimeException | Error unavailable) {
            // No platform preferences (a headless test): motion is allowed.
            return new SimpleBooleanProperty(false);
        }
    }

    /** Shows {@code node} (and lays it out) only while the Christmas appearance is in force. */
    static <N extends Node> N onlyWhenActive(N node) {
        node.visibleProperty().bind(ACTIVE.getReadOnlyProperty());
        node.managedProperty().bind(ACTIVE.getReadOnlyProperty());
        return node;
    }

    // ----- art -----

    private static SVGPath path(String content, Paint fill) {
        SVGPath path = new SVGPath();
        path.setContent(content);
        path.setFill(fill);
        return path;
    }

    /** Wraps art drawn at 100 % so it grows with the interface zoom and lays out at its scaled size. */
    private static Group zoomed(Group art) {
        javafx.scene.transform.Scale zoom = new javafx.scene.transform.Scale(1, 1, 0, 0);
        zoom.xProperty().bind(DesktopUi.interfaceZoom());
        zoom.yProperty().bind(DesktopUi.interfaceZoom());
        art.getTransforms().add(zoom);
        Group outer = new Group(art);
        outer.setMouseTransparent(true);
        outer.setFocusTraversable(false);
        return outer;
    }

    /**
     * The frost beside the top bar's search field: two snow-white pines, two flakes and two gold glints, drawn
     * 68 by 40 and shown at three quarters. The right one is the left one mirrored.
     */
    static Node barFrost(boolean right) {
        Color frost = Color.web("#fffbec");
        Group drawing = new Group(
            new Rectangle(0, 0, 68, 40) {{ setFill(Color.TRANSPARENT); }},
            path(FROST_PINES, frost),
            new Circle(9, 21, 1.4, frost),
            new Circle(62, 13, 1.3, frost),
            path(FROST_GLINTS, Color.web("#fcdf8a")));
        if (right) {
            drawing.getTransforms().add(new javafx.scene.transform.Scale(-1, 1, 34, 0));
        }
        Group art = new Group(drawing);
        art.getTransforms().add(new javafx.scene.transform.Scale(0.75, 0.75, 0, 0));
        return onlyWhenActive(zoomed(art));
    }

    private static Group holly() {
        SVGPath left = path(LEAF_LEFT, PINE_LIGHT);
        SVGPath right = path(LEAF_RIGHT, PINE_MID);
        for (SVGPath leaf : List.of(left, right)) {
            leaf.setStroke(Color.web("#1d5c3d"));
            leaf.setStrokeWidth(0.6);
        }
        Group sprig = new Group(left, right);
        for (double[] berry : new double[][] {{15.4, 6.6}, {18.8, 6.8}, {17.1, 4.3}}) {
            Circle c = new Circle(berry[0], berry[1], 2, BERRY);
            c.setStroke(Color.web("#7a0c1d"));
            c.setStrokeWidth(0.6);
            sprig.getChildren().addAll(c, new Circle(berry[0] - 0.6, berry[1] - 0.6, 0.6, Color.WHITE));
        }
        return sprig;
    }

    /** A holly sprig for the Overview title (its graphic, at the right of the word). */
    static Node titleHolly() {
        Group art = new Group(new Rectangle(4, 0, 26, 10) {{ setFill(Color.TRANSPARENT); }}, holly());
        Group outer = zoomed(art);
        outer.setTranslateY(-1);
        return outer;
    }

    // ----- falling snow -----

    /**
     * A layer of falling snow over its parent's area. Flakes that would cross one of the {@code avoid}
     * nodes (menus, the search field, the buttons, the start screen's text) are not drawn there.
     */
    static Region snow(int count, Color colour, double maxRadius, double speed, Supplier<List<Node>> avoid) {
        return new SnowLayer(count, colour, maxRadius, speed, avoid);
    }

    private static final class SnowLayer extends Pane {
        private final Canvas canvas = new Canvas();
        private final double[] x;
        private final double[] y;
        private final double[] radius;
        private final double[] velocity;
        private final double[] phase;
        private final double[] alpha;
        private final Color colour;
        private final Supplier<List<Node>> avoid;
        private final double maxRadius;
        private final Random random = new Random(11);
        private final BooleanBinding shown = snowShown();
        private final BooleanBinding running = animate(this);
        private long last;
        private long lastDraw;
        private boolean seeded;
        private boolean animating;
        private double lastTime;
        private List<Bounds> lastBlocked = List.of();
        /** Still snow is drawn again when the controls it stays clear of have moved (a layout pass). */
        private final Runnable redrawIfMoved = () -> {
            if (!animating && seeded && shownNow() && !blocked().equals(lastBlocked)) {
                step(0, lastTime);
            }
        };
        private final AnimationTimer timer = new AnimationTimer() {
            @Override
            public void handle(long now) {
                if (now - lastDraw < 33_000_000L) {
                    return;
                }
                double dt = last == 0 ? 0 : Math.min(0.1, (now - last) / 1e9);
                last = now;
                lastDraw = now;
                step(dt, now / 1e9);
            }
        };

        SnowLayer(int count, Color colour, double maxRadius, double speed, Supplier<List<Node>> avoid) {
            this.colour = colour;
            this.avoid = avoid;
            this.maxRadius = maxRadius;
            x = new double[count];
            y = new double[count];
            radius = new double[count];
            velocity = new double[count];
            phase = new double[count];
            alpha = new double[count];
            for (int i = 0; i < count; i++) {
                radius[i] = 0.8 + random.nextDouble() * (maxRadius - 0.8);
                velocity[i] = (6 + random.nextDouble() * 10) * speed;
                phase[i] = random.nextDouble() * Math.PI * 2;
                alpha[i] = 0.55 + random.nextDouble() * 0.4;
            }
            canvas.widthProperty().bind(widthProperty());
            canvas.heightProperty().bind(heightProperty());
            canvas.widthProperty().addListener(obs -> {
                seeded = false;
                update();
            });
            canvas.heightProperty().addListener(obs -> update());
            getChildren().add(canvas);
            setMouseTransparent(true);
            setFocusTraversable(false);
            setMinSize(0, 0);
            setPrefSize(0, 0);
            ChangeListener<Object> refresh = (obs, was, now) -> update();
            shown.addListener(refresh);
            running.addListener(refresh);
            visibleProperty().addListener(refresh);
            sceneProperty().addListener((obs, was, scene) -> {
                if (was != null) {
                    was.removePostLayoutPulseListener(redrawIfMoved);
                }
                if (scene != null) {
                    scene.addPostLayoutPulseListener(redrawIfMoved);
                }
                update();
            });
            onlyWhenActive(this);
        }

        private void update() {
            if (!shownNow()) {
                animating = false;
                timer.stop();
                last = 0;
                canvas.getGraphicsContext2D().clearRect(0, 0, canvas.getWidth(), canvas.getHeight());
                return;
            }
            if (running.get()) {
                animating = true;
                timer.start();
            } else {
                // Reduced motion, or paused (minimized, another window has focus): the flakes hold still.
                animating = false;
                timer.stop();
                last = 0;
                step(0, 0);
            }
        }

        private boolean shownNow() {
            return shown.get() && isVisible();
        }

        private List<Bounds> blocked() {
            List<Bounds> blocked = new ArrayList<>();
            for (Node node : avoid.get()) {
                if (node != null && node.isVisible() && node.getScene() != null) {
                    Bounds bounds = sceneToLocal(node.localToScene(node.getBoundsInLocal()));
                    if (bounds != null) {
                        blocked.add(bounds);
                    }
                }
            }
            return blocked;
        }

        private void step(double dt, double time) {
            double width = canvas.getWidth();
            double height = canvas.getHeight();
            if (width <= 0 || height <= 0) {
                return;
            }
            if (!seeded) {
                for (int i = 0; i < x.length; i++) {
                    x[i] = random.nextDouble() * width;
                    y[i] = random.nextDouble() * height;
                }
                seeded = true;
            }
            double zoom = DesktopUi.interfaceZoom().get();
            lastTime = time;
            List<Bounds> blocked = blocked();
            lastBlocked = blocked;
            GraphicsContext g = canvas.getGraphicsContext2D();
            g.clearRect(0, 0, width, height);
            g.setFill(colour);
            for (int i = 0; i < x.length; i++) {
                y[i] += velocity[i] * zoom * dt;
                if (y[i] > height + 4) {
                    y[i] = -4;
                    x[i] = random.nextDouble() * width;
                }
                double fx = x[i] + Math.sin(phase[i] + time * 0.6) * 6 * zoom;
                boolean hidden = false;
                // A flake stays clear of a control by its own size and a pixel more: one under a field's
                // translucent background would show through it.
                double margin = (maxRadius + 1.5) * zoom;
                for (Bounds b : blocked) {
                    if (fx > b.getMinX() - margin && fx < b.getMaxX() + margin
                        && y[i] > b.getMinY() - margin && y[i] < b.getMaxY() + margin) {
                        hidden = true;
                        break;
                    }
                }
                if (hidden) {
                    continue;
                }
                double r = radius[i] * zoom;
                g.setGlobalAlpha(alpha[i]);
                g.fillOval(fx - r, y[i] - r, r * 2, r * 2);
            }
            g.setGlobalAlpha(1);
        }
    }

    // ----- the start screen's street -----

    /**
     * The street along the bottom of the start screen ({@link ChristmasStreet}), built when the Christmas
     * appearance first shows it.
     */
    static Region startScene() {
        // Other themes don't need the street's shapes.
        var layer = onlyWhenActive(new javafx.scene.layout.StackPane());
        layer.setMouseTransparent(true);
        layer.visibleProperty().subscribe(shown -> {
            if (shown && layer.getChildren().isEmpty()) {
                layer.getChildren().add(ChristmasStreet.scene());
            }
        });
        return layer;
    }

    /** A Santa hat for the start screen's logo; shown only in the Christmas appearance. */
    static Node logoHat() {
        Group art = new Group(new Rectangle(0, 0, 34, 26) {{ setFill(Color.TRANSPARENT); }});
        SVGPath cone = path("M5 19 Q8 6 21 4 Q31 3 31 13 Q27 9 22 11 Q17 13 15 20Z", CRANBERRY);
        cone.setStroke(CRANBERRY_DEEP);
        cone.setStrokeWidth(0.6);
        Rectangle band = new Rectangle(2, 17, 16, 5.6);
        band.setArcWidth(5.6);
        band.setArcHeight(5.6);
        band.setFill(Color.WHITE);
        band.setStroke(SNOW_EDGE);
        band.setStrokeWidth(0.7);
        band.setRotate(-14);
        Circle pompom = new Circle(31, 14.5, 3.3, Color.WHITE);
        pompom.setStroke(SNOW_EDGE);
        pompom.setStrokeWidth(0.7);
        art.getChildren().addAll(cone, band, pompom);
        Node hat = zoomed(art);
        hat.visibleProperty().bind(ACTIVE.getReadOnlyProperty());
        return hat;
    }

    /** A wire with small bulbs along the top of the status bar; the bulbs twinkle while snow falls. */
    static Region statusLights() {
        Color[] colours = {Color.web("#ff5a5f"), GOLD, Color.WHITE, Color.web("#7fe0a8")};
        Pane lights = new Pane() {
            private double built = -1;
            private final List<Circle> bulbs = new ArrayList<>();
            private final Random random = new Random(5);
            private long lastTwinkle;
            private final BooleanBinding running = animate(this);
            private final AnimationTimer twinkle = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    if (now - lastTwinkle < 700_000_000L) {
                        return;
                    }
                    lastTwinkle = now;
                    for (Circle bulb : bulbs) {
                        bulb.setOpacity(random.nextDouble() < 0.3 ? 0.45 : 1);
                    }
                }
            };

            {
                running.addListener((obs, was, on) -> toggle(on));
                toggle(running.get());
            }

            private void toggle(boolean on) {
                if (on) {
                    twinkle.start();
                } else {
                    twinkle.stop();
                    bulbs.forEach(bulb -> bulb.setOpacity(1));
                }
            }

            @Override
            protected void layoutChildren() {
                double width = getWidth();
                if (width == built) {
                    return;
                }
                built = width;
                double zoom = DesktopUi.interfaceZoom().get();
                double gap = 34 * zoom;
                Path wire = new Path(new MoveTo(0, 1.5 * zoom));
                bulbs.clear();
                List<Node> nodes = new ArrayList<>();
                int index = 0;
                for (double x = gap / 2; x < width; x += gap, index++) {
                    double sag = 4.2 * zoom;
                    wire.getElements().add(new QuadCurveTo(x - gap / 2 + gap / 4, sag, x, 3.2 * zoom));
                    wire.getElements().add(new QuadCurveTo(x + gap / 4, sag, x + gap / 2, 1.5 * zoom));
                    Rectangle cap = new Rectangle(x - 1.3 * zoom, 2.6 * zoom, 2.6 * zoom, 2 * zoom);
                    cap.setFill(Color.web("#0f3a28"));
                    Ellipse glass = new Ellipse(x, 6.6 * zoom, 2.1 * zoom, 2.9 * zoom);
                    Color colour = colours[index % colours.length];
                    glass.setFill(colour);
                    Circle glow = new Circle(x, 6.6 * zoom, 3.4 * zoom, colour.deriveColor(0, 1, 1, 0.25));
                    bulbs.add(glow);
                    nodes.add(glow);
                    nodes.add(glass);
                    nodes.add(cap);
                }
                wire.setStroke(Color.web("#0f3a28"));
                wire.setStrokeWidth(1 * zoom);
                wire.setFill(null);
                nodes.addFirst(wire);
                getChildren().setAll(nodes);
            }
        };
        lights.setMouseTransparent(true);
        lights.setFocusTraversable(false);
        lights.setMinHeight(0);
        lights.prefHeightProperty().bind(DesktopUi.interfaceZoom().multiply(10));
        lights.maxHeightProperty().bind(lights.prefHeightProperty());
        return onlyWhenActive(lights);
    }

}
