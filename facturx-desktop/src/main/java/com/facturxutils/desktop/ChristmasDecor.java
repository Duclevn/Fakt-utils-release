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
import javafx.scene.shape.LineTo;
import javafx.scene.shape.MoveTo;
import javafx.scene.shape.Path;
import javafx.scene.shape.Polygon;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.QuadCurveTo;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Rotate;
import javafx.scene.transform.Scale;
import javafx.scene.transform.Translate;
import javafx.stage.Stage;
import javafx.stage.Window;

/**
 * The Christmas appearance's decorations: the snow lying on the top bar, the frosted pines and gold bells
 * beside the search field, the falling snow (in the top bar, and on the start screen while no invoice is
 * open), the winter scene of the start screen, the string of lights on the status bar and the holly by the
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

    /** The Christmas sheet's -app-accent. */
    static final Color PINE = Color.web("#1f6b4a");
    static final Color PINE_MID = Color.web("#2c8558");
    static final Color PINE_LIGHT = Color.web("#3fa06c");
    static final Color BARK = Color.web("#6b4a2b");
    static final Color GOLD = Color.web("#f2c14e");
    static final Color GOLD_DEEP = Color.web("#a8740f");
    /** The Christmas sheet's -bar-surface. */
    static final Color CRANBERRY = Color.web("#a8162d");
    static final Color CRANBERRY_DEEP = Color.web("#9b1328");
    static final Color BERRY = Color.web("#ff4f5e");
    static final Color INK = Color.web("#2b3340");
    static final Color CARROT = Color.web("#e8772e");
    static final Color SNOW_EDGE = Color.web("#c9d3df");

    private static final String[][] PINE_TIERS = {
        {"M20 20 C24 28 30 36 37 46 Q28 49 20 47 Q12 49 3 46 C10 36 16 28 20 20Z",
            "M4.6 44.6 Q12 47.2 20 45.6 Q28 47.2 35.4 44.6 L37 46 Q28 49 20 47 Q12 49 3 46Z"},
        {"M20 10 C23 16 27 23 32 30 Q26 33 20 31.5 Q14 33 8 30 C13 23 17 16 20 10Z",
            "M9.4 28.8 Q14.5 31.3 20 30 Q25.5 31.3 30.6 28.8 L32 30 Q26 33 20 31.5 Q14 33 8 30Z"},
        {"M20 1 C22 6 24 11 27 16 Q23.5 18 20 17.2 Q16.5 18 13 16 C16 11 18 6 20 1Z",
            "M14 15 Q17 16.6 20 16 Q23 16.6 26 15 L27 16 Q23.5 18 20 17.2 Q16.5 18 13 16Z"},
    };
    private static final String STAR = "M0 -7 L2 -2.2 L7 -2.2 L3 1 L4.6 6 L0 3 L-4.6 6 L-3 1 L-7 -2.2 L-2 -2.2Z";
    private static final String BELL = "M0 0 C-5.6 0 -6.4 5 -6.6 9 C-6.8 12 -8.4 13.4 -9 14.6 L9 14.6 C8.4 13.4 6.8 12 6.6 9"
        + " C6.4 5 5.6 0 0 0Z";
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

    private static Group pine(double x, double y, double scale, Paint dark, Paint mid, Paint snow, boolean trunk,
        boolean star) {
        Group tree = new Group();
        if (trunk) {
            Rectangle stem = new Rectangle(17.5, 46, 5, 8);
            stem.setArcWidth(2);
            stem.setArcHeight(2);
            stem.setFill(BARK);
            tree.getChildren().add(stem);
        }
        // Flat tiers, like the rest of the theme: no shading across a tier.
        for (int tier = 0; tier < PINE_TIERS.length; tier++) {
            tree.getChildren().addAll(
                path(PINE_TIERS[tier][0], tier == 1 ? mid : dark),
                path(PINE_TIERS[tier][1], snow));
        }
        if (star) {
            SVGPath topStar = path(STAR, GOLD);
            topStar.setStroke(GOLD_DEEP);
            topStar.setStrokeWidth(0.8);
            topStar.setScaleX(0.62);
            topStar.setScaleY(0.62);
            topStar.setLayoutX(20);
            topStar.setLayoutY(0.5);
            tree.getChildren().add(topStar);
        }
        // Like an SVG "translate(x, y) scale(s)": scaled about the drawing's origin, not its centre.
        tree.getTransforms().addAll(new javafx.scene.transform.Translate(x, y),
            new javafx.scene.transform.Scale(scale, scale, 0, 0));
        return tree;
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

    /** Two snow-white pines (the taller with a gold star), left of the top bar's search field. */
    static Node barTrees() {
        Color frost = Color.rgb(255, 255, 255, 0.92);
        Color frostMid = Color.rgb(255, 255, 255, 0.80);
        Group art = new Group(
            new Rectangle(0, 0, 44, 30) {{ setFill(Color.TRANSPARENT); }},
            pine(0, 8, 0.44, frost, frostMid, Color.WHITE, false, false),
            pine(16, 5.2, 0.52, frost, frostMid, Color.WHITE, false, true));
        return onlyWhenActive(zoomed(art));
    }

    /** Two gold bells tied with a holly sprig, right of the top bar's search field. */
    static Node barBells() {
        // One flat gold, outlined in the deeper gold.
        Paint gold = GOLD;
        Group art = new Group(new Rectangle(0, 0, 44, 30) {{ setFill(Color.TRANSPARENT); }});
        for (double[] bell : new double[][] {{16, 14}, {28, -14}}) {
            SVGPath body = path(BELL, gold);
            body.setStroke(GOLD_DEEP);
            body.setStrokeWidth(0.7);
            Rectangle rim = new Rectangle(-9.4, 14.2, 18.8, 2.2);
            rim.setArcWidth(2.2);
            rim.setArcHeight(2.2);
            rim.setFill(Color.web("#d9a531"));
            rim.setStroke(GOLD_DEEP);
            rim.setStrokeWidth(0.6);
            Circle clapper = new Circle(0, 17.8, 2, GOLD_DEEP);
            Group one = new Group(body, rim, clapper);
            one.getTransforms().addAll(new javafx.scene.transform.Translate(bell[0], 9),
                new javafx.scene.transform.Rotate(bell[1], 0, 0));
            art.getChildren().add(one);
        }
        Group holly = holly();
        holly.setTranslateX(5);
        holly.setTranslateY(1);
        art.getChildren().add(holly);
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

    // ----- Santa's sleigh -----

    /**
     * Santa in his sleigh behind two leaping reindeer, in white, with a trail of gold sparkles: a small
     * silhouette flying up through the right part of the top bar. Drawn facing right in a 128 by 34 box.
     */
    static Node sleigh() {
        Color white = Color.rgb(255, 255, 255, 0.95);
        Group art = new Group(new Rectangle(0, 0, 128, 34) {{ setFill(Color.TRANSPARENT); }});
        // The trail of sparkles: gold dots that fade towards the left.
        double[][] trail = {{2, 27, 0.7}, {7, 25.6, 0.9}, {12.5, 24.4, 0.8}, {18, 23.4, 1.1}, {23, 22.2, 0.9}};
        for (int i = 0; i < trail.length; i++) {
            Circle spark = new Circle(trail[i][0], trail[i][1], trail[i][2], GOLD);
            spark.setOpacity(0.35 + 0.13 * i);
            art.getChildren().add(spark);
        }
        SVGPath twinkle = path("M0 -2.6 L0.6 -0.6 L2.6 0 L0.6 0.6 L0 2.6 L-0.6 0.6 L-2.6 0 L-0.6 -0.6Z", GOLD);
        twinkle.setLayoutX(10);
        twinkle.setLayoutY(21);
        art.getChildren().add(twinkle);

        Group sled = new Group(
            // The sack of presents behind Santa.
            path("M3 15 C1.5 9 4 5.4 8 5.6 C11.6 5.8 13 9.4 12 15Z", white),
            path("M7.2 5.8 L8.6 3.6 L10 5.9Z", white),
            // Santa: body, head, hat with its bobble, the arm with the reins.
            path("M12.5 15 C12 9.5 14 6.6 17.6 6.6 C21.2 6.6 22.6 9.6 22.4 15Z", white),
            new Circle(18.2, 4.4, 2.6, white),
            path("M15.4 3.2 C15.8 0.4 18.4 -0.6 20.8 1.2 L21.1 3 Z", white),
            path("M15.6 1.6 C14.4 0.6 13 1.2 12.4 2.4 L13.6 3 C14.2 2.3 14.9 2.1 15.6 2.6Z", white),
            new Circle(12.4, 2.8, 1.1, white),
            path("M9 13.4 L29 13.4 C31.6 13.4 32.6 11.6 33 9.4 L35 9.4 C34.8 14.4 32.6 18 28 18 L11.4 18 C9.6 18 9 16 9 13.4Z",
                white));
        Path runner = new Path(new MoveTo(8, 22), new LineTo(31, 22), new QuadCurveTo(36.5, 22, 36.5, 17.6),
            new MoveTo(13, 18), new LineTo(13, 22), new MoveTo(27, 18), new LineTo(27, 22));
        runner.setStroke(white);
        runner.setStrokeWidth(1.3);
        runner.setStrokeLineCap(StrokeLineCap.ROUND);
        runner.setFill(null);
        Path arm = new Path(new MoveTo(20.6, 9.4), new LineTo(25, 10.4));
        arm.setStroke(white);
        arm.setStrokeWidth(1.6);
        arm.setStrokeLineCap(StrokeLineCap.ROUND);
        sled.getChildren().addAll(runner, arm);
        sled.getTransforms().add(new javafx.scene.transform.Translate(18, 6));

        Group near = reindeer(white);
        near.getTransforms().add(new javafx.scene.transform.Translate(56, 8));
        Group far = reindeer(white);
        far.getTransforms().add(new javafx.scene.transform.Translate(88, 2));
        // The reins from Santa's hands to both harnesses.
        Path reins = new Path(new MoveTo(43, 16.4), new QuadCurveTo(62, 19, 81, 15.6), new MoveTo(81, 15.6),
            new QuadCurveTo(98, 13.6, 113, 9.6));
        reins.setStroke(Color.rgb(255, 255, 255, 0.75));
        reins.setStrokeWidth(0.7);
        reins.setFill(null);
        art.getChildren().addAll(reins, sled, near, far);
        // Flying slightly upwards.
        art.getTransforms().addAll(new javafx.scene.transform.Scale(0.82, 0.82, 0, 0),
            new javafx.scene.transform.Rotate(-3, 64, 17));
        Group outer = zoomed(art);
        return outer;
    }

    /** A leaping reindeer facing right, in a 34 by 24 box (antlers above it). */
    private static Group reindeer(Color colour) {
        Group deer = new Group();
        Ellipse body = new Ellipse(15, 12, 8.6, 4);
        body.setRotate(-8);
        body.setFill(colour);
        Path legs = new Path(
            // Front legs reaching forward, hind legs stretched back.
            new MoveTo(21, 13.6), new LineTo(25.4, 16.6), new LineTo(28.6, 15.8),
            new MoveTo(20, 14.8), new LineTo(23.6, 18.8), new LineTo(26.6, 19.2),
            new MoveTo(9, 13.6), new LineTo(4.4, 16.8), new LineTo(1, 16.2),
            new MoveTo(10, 14.6), new LineTo(6.2, 19), new LineTo(3, 19.6),
            // The tail.
            new MoveTo(6.8, 10.4), new LineTo(5, 9.4),
            // Antlers.
            new MoveTo(27.6, 2.6), new LineTo(26.4, -2.6), new MoveTo(26.9, -0.4), new LineTo(28.8, -2.2),
            new MoveTo(26.4, -2.6), new LineTo(24.6, -4),
            new MoveTo(29, 2.6), new LineTo(30.4, -2.2), new MoveTo(30, -0.6), new LineTo(32.2, -1.8));
        legs.setStroke(colour);
        legs.setStrokeWidth(1.25);
        legs.setStrokeLineCap(StrokeLineCap.ROUND);
        legs.setStrokeLineJoin(javafx.scene.shape.StrokeLineJoin.ROUND);
        legs.setFill(null);
        SVGPath neck = path("M20.5 9.4 L25.4 3.4 L28.2 4.6 L24.6 11.6Z", colour);
        Ellipse head = new Ellipse(29.2, 4.6, 3.3, 1.9);
        head.setRotate(22);
        head.setFill(colour);
        SVGPath ear = path("M26.2 3 L24.6 1.6 L26.8 2Z", colour);
        deer.getChildren().addAll(legs, body, neck, head, ear);
        return deer;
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

    // ----- the start screen's winter scene -----

    private static final Color PEAK = Color.web("#e0e8f1");
    private static final Color PEAK_SHADE = Color.web("#d6e0eb");
    private static final Color FAR_HILL = Color.web("#d3dde9");
    private static final Color FAR_PINE = Color.web("#b5c5d6");
    private static final Color MID_HILL = Color.web("#eaf0f6");
    private static final Color MID_PINE = Color.web("#4f8a6c");
    private static final Color MID_PINE_LIGHT = Color.web("#68a083");
    private static final Color SNOW_LINE = Color.web("#d3dde8");
    private static final Color SNOW_SHADE = Color.web("#e5ecf4");
    private static final Color CRYSTAL = Color.web("#c3d2e2");
    private static final Color LAMP_LIGHT = Color.web("#ffd46e");
    private static final Color IRON = Color.web("#3c4855");

    /**
     * A snowy village along the bottom of the start screen: snow-capped mountains far away, a blue-grey forest,
     * a hill with coloured houses, a chapel and street lamps, all with lit windows, and the white snow in front
     * with a decorated tree over its presents at the left and a snowman at the right. Over it a string of lights
     * hangs in swags under the top bar, and a few large snow crystals stand at the sides. Flat shapes in layers,
     * built again only when the size or the zoom changes.
     */
    static Region startScene() {
        // Other themes don't need the hundreds of shapes in the village.
        var layer = onlyWhenActive(new javafx.scene.layout.StackPane());
        layer.setMouseTransparent(true);
        layer.visibleProperty().subscribe(shown -> {
            if (shown && layer.getChildren().isEmpty()) {
                layer.getChildren().add(village());
            }
        });
        return layer;
    }

    private static Region village() {
        Pane scene = new Pane() {
            private final Group land = new Group();
            private final Group crystals = new Group();
            private final Group grove = zoomed(grove());
            private final Group snowman = zoomed(snowmanScene());
            private final Region garland = garland();
            private double builtWidth = -1;
            private double builtHeight = -1;
            private double builtZoom = -1;

            {
                getChildren().addAll(crystals, land, grove, snowman, garland);
            }

            @Override
            protected void layoutChildren() {
                double width = getWidth();
                double height = getHeight();
                double zoom = DesktopUi.interfaceZoom().get();
                double top = height - 300 * zoom;
                if (width != builtWidth || height != builtHeight || zoom != builtZoom) {
                    builtWidth = width;
                    builtHeight = height;
                    builtZoom = zoom;
                    land.getChildren().setAll(land(width, zoom));
                    crystals.getChildren().setAll(crystals(width, Math.max(0, top + 60 * zoom), zoom));
                }
                land.setLayoutY(top);
                grove.setLayoutX(0);
                grove.setLayoutY(top);
                snowman.setLayoutX(width - 300 * zoom);
                snowman.setLayoutY(top);
                garland.resizeRelocate(0, 0, width, garland.prefHeight(width));
            }
        };
        scene.setMouseTransparent(true);
        scene.setFocusTraversable(false);
        scene.setMinSize(0, 0);
        return scene;
    }

    /** The far ridge's height above the band's top edge, at {@code x} pixels. */
    private static double farRidge(double x, double zoom) {
        return zoom * (140 + 10 * Math.sin(x / (210 * zoom)) + 5 * Math.sin(x / (77 * zoom) + 1.3));
    }

    private static double midRidge(double x, double zoom) {
        return zoom * (196 + 7 * Math.sin(x / (300 * zoom) + 2) + 3 * Math.sin(x / (120 * zoom)));
    }

    private static double frontRidge(double x, double zoom) {
        return zoom * (240 + 5 * Math.sin(x / (300 * zoom) + 0.6) + 3 * Math.sin(x / (110 * zoom)));
    }

    /** The mountains, hills, forest and village, in pixels, for a band 300 (zoomed) tall. */
    private static List<Node> land(double width, double zoom) {
        List<Node> nodes = new ArrayList<>();
        double bottom = 300 * zoom;
        Random random = new Random(7);
        for (double x = -60 * zoom; x < width + 120 * zoom; x += (170 + random.nextDouble() * 130) * zoom) {
            double h = (58 + random.nextDouble() * 46) * zoom;
            nodes.add(mountain(x, farRidge(x, zoom) + 14 * zoom, h, h * (1.55 + random.nextDouble() * 0.45)));
        }
        nodes.add(hill(width, bottom, zoom, x -> farRidge(x, zoom), FAR_HILL, null));
        // A far forest along the ridge, in loose clumps.
        for (double x = 6 * zoom; x < width; x += (10 + random.nextDouble() * 15) * zoom) {
            if (random.nextDouble() < 0.2) {
                x += 34 * zoom;
                continue;
            }
            double h = (15 + random.nextDouble() * 18) * zoom;
            nodes.add(silhouette(x, farRidge(x, zoom) + 4 * zoom, h, FAR_PINE));
        }
        nodes.add(hill(width, bottom, zoom, x -> midRidge(x, zoom), MID_HILL, null));
        // The village, centred under the start card: pines behind, then houses, then the lamps.
        double centre = width * 0.5;
        double[][] pines = {{-404, 0.7}, {-376, 0.54}, {-232, 0.64}, {-106, 0.74}, {-38, 0.6}, {58, 0.62},
            {196, 0.84}, {222, 0.6}, {282, 0.72}, {316, 0.54}, {408, 0.66}};
        for (double[] tree : pines) {
            double x = centre + tree[0] * zoom;
            double scale = tree[1] * 1.15 * zoom;
            nodes.add(pine(x - 20 * scale, midRidge(x, zoom) + 4 * zoom - 54 * scale, scale, MID_PINE,
                MID_PINE_LIGHT, Color.WHITE, true, false));
        }
        Color[][] walls = {
            {Color.web("#6d8db3"), Color.web("#3f5c80")},
            {Color.web("#c0434f"), Color.web("#7d2230")},
            {Color.web("#e0b25a"), Color.web("#8c5f22")},
            {Color.web("#3f7f62"), Color.web("#255640")},
            {Color.web("#a26a45"), Color.web("#5e3a24")}};
        nodes.add(placed(house(40, 25, walls[0][0], walls[0][1], false, false), centre - 330 * zoom, zoom));
        nodes.add(placed(house(50, 30, walls[1][0], walls[1][1], true, true), centre - 270 * zoom, zoom));
        nodes.add(placed(chapel(), centre - 160 * zoom, zoom));
        nodes.add(placed(house(44, 27, walls[2][0], walls[2][1], true, false), centre - 70 * zoom, zoom));
        nodes.add(placed(house(54, 32, walls[3][0], walls[3][1], true, true), centre + 2 * zoom, zoom));
        nodes.add(placed(house(42, 25, walls[4][0], walls[4][1], false, false), centre + 98 * zoom, zoom));
        nodes.add(placed(house(36, 23, walls[1][0], walls[1][1], true, false), centre + 148 * zoom, zoom));
        for (double lamp : new double[] {-206, 48, 250}) {
            nodes.add(placed(lamp(), centre + lamp * zoom, zoom));
        }
        nodes.add(hill(width, bottom, zoom, x -> frontRidge(x, zoom), Color.WHITE, SNOW_LINE));
        return nodes;
    }

    /** Puts art drawn about its own foot, at 110 %, on the village hill at {@code x} pixels. */
    private static Node placed(Group art, double x, double zoom) {
        art.getTransforms().addAll(new Translate(x, midRidge(x, zoom) + 3 * zoom), new Scale(zoom * 1.1, zoom * 1.1));
        return art;
    }

    private static Node mountain(double x, double base, double height, double half) {
        Polygon body = new Polygon(x - half, base, x, base - height, x + half, base);
        body.setFill(PEAK);
        Polygon shade = new Polygon(x, base - height, x + half, base, x + half * 0.18, base);
        shade.setFill(PEAK_SHADE);
        double c = 0.3;
        double capY = base - height + height * c;
        Polygon cap = new Polygon(x, base - height,
            x + half * c, capY,
            x + half * c * 0.5, capY - height * 0.06,
            x + half * c * 0.12, capY + height * 0.05,
            x - half * c * 0.36, capY - height * 0.05,
            x - half * c * 0.7, capY + height * 0.02,
            x - half * c, capY);
        cap.setFill(Color.WHITE);
        return new Group(body, shade, cap);
    }

    private static Node hill(double width, double bottom, double zoom,
        java.util.function.DoubleUnaryOperator ridge, Color fill, Color edge) {
        Polygon shape = new Polygon();
        Polyline line = new Polyline();
        shape.getPoints().addAll(0.0, bottom);
        double step = 8 * zoom;
        for (double x = 0; ; x += step) {
            double at = Math.min(x, width);
            double y = ridge.applyAsDouble(at);
            shape.getPoints().addAll(at, y);
            line.getPoints().addAll(at, y);
            if (at >= width) {
                break;
            }
        }
        shape.getPoints().addAll(width, bottom);
        shape.setFill(fill);
        if (edge == null) {
            return shape;
        }
        line.setStroke(edge);
        line.setStrokeWidth(1.2 * zoom);
        line.setFill(null);
        return new Group(shape, line);
    }

    /** A distant pine: two stacked flat triangles standing on (x, base). */
    private static Node silhouette(double x, double base, double height, Color fill) {
        double w = height * 0.62;
        Polygon tree = new Polygon(
            x, base - height,
            x + w * 0.34, base - height * 0.5,
            x + w * 0.2, base - height * 0.5,
            x + w * 0.5, base,
            x - w * 0.5, base,
            x - w * 0.2, base - height * 0.5,
            x - w * 0.34, base - height * 0.5);
        tree.setFill(fill);
        return tree;
    }

    /**
     * A house with a snowy roof, drawn about the middle of its foot: {@code w} wide, its walls {@code h} tall,
     * its gable facing us with a round attic window, lit windows, a door and, if asked, a chimney and a wreath.
     */
    private static Group house(double w, double h, Color wall, Color trim, boolean chimney, boolean wreath) {
        double l = -w / 2;
        double r = w / 2;
        double roof = w * 0.4;
        double slope = roof / r;
        Group house = new Group();
        if (chimney) {
            double cx = r * 0.5;
            double slopeY = -h - roof * (1 - cx / r);
            Rectangle stack = new Rectangle(cx - 3, slopeY - 9, 6, 12);
            stack.setFill(trim);
            Rectangle cap = new Rectangle(cx - 4.4, slopeY - 11, 8.8, 3.2);
            cap.setArcWidth(3);
            cap.setArcHeight(3);
            cap.setFill(Color.WHITE);
            Path smoke = new Path(new MoveTo(cx, slopeY - 12), new QuadCurveTo(cx - 5, slopeY - 18, cx + 1, slopeY - 23),
                new QuadCurveTo(cx + 6, slopeY - 28, cx + 1, slopeY - 33));
            smoke.setStroke(Color.web("#d5dde7"));
            smoke.setStrokeWidth(2.2);
            smoke.setStrokeLineCap(StrokeLineCap.ROUND);
            smoke.setFill(null);
            house.getChildren().addAll(smoke, stack, cap);
        }
        Polygon body = new Polygon(l, 0, l, -h, 0, -h - roof, r, -h, r, 0);
        body.setFill(wall);
        house.getChildren().add(body);
        Circle attic = new Circle(0, -h - roof * 0.36, roof * 0.17, LAMP_LIGHT);
        attic.setStroke(trim);
        attic.setStrokeWidth(1.1);
        house.getChildren().add(attic);
        boolean two = w >= 46;
        double doorX = two ? 0 : -w * 0.2;
        Rectangle door = new Rectangle(doorX - 4.2, -13.5, 8.4, 13.5);
        door.setArcWidth(3);
        door.setArcHeight(3);
        door.setFill(trim);
        house.getChildren().add(door);
        if (wreath) {
            Circle ring = new Circle(doorX, -9.5, 2.5, Color.TRANSPARENT);
            ring.setStroke(PINE_LIGHT);
            ring.setStrokeWidth(1.5);
            house.getChildren().addAll(ring, new Circle(doorX, -7.2, 1, BERRY));
        }
        for (double wx : two ? new double[] {-w * 0.3, w * 0.3} : new double[] {w * 0.2}) {
            house.getChildren().add(window(wx, -h + 6.5, trim));
        }
        Polyline eaves = new Polyline(l - 4, -h + 4 * slope, 0, -h - roof, r + 4, -h + 4 * slope);
        eaves.setStroke(trim);
        eaves.setStrokeWidth(6);
        eaves.setStrokeLineJoin(StrokeLineJoin.MITER);
        eaves.setFill(null);
        Polyline snow = new Polyline(l - 5, -h + 5 * slope - 2.6, 0, -h - roof - 2.8, r + 5, -h + 5 * slope - 2.6);
        snow.setStroke(Color.WHITE);
        snow.setStrokeWidth(5);
        snow.setStrokeLineJoin(StrokeLineJoin.ROUND);
        snow.setStrokeLineCap(StrokeLineCap.ROUND);
        snow.setFill(null);
        Ellipse drift = new Ellipse(0, 0.5, w * 0.64, 3.2);
        drift.setFill(Color.WHITE);
        house.getChildren().addAll(eaves, snow, drift);
        return house;
    }

    private static Group window(double x, double y, Color frame) {
        Rectangle pane = new Rectangle(x - 4.5, y, 9, 9);
        pane.setFill(LAMP_LIGHT);
        pane.setStroke(frame);
        pane.setStrokeWidth(1.1);
        Path bars = new Path(new MoveTo(x, y), new LineTo(x, y + 9), new MoveTo(x - 4.5, y + 4.5),
            new LineTo(x + 4.5, y + 4.5));
        bars.setStroke(frame);
        bars.setStrokeWidth(0.8);
        Rectangle sill = new Rectangle(x - 5.8, y + 8.6, 11.6, 2);
        sill.setArcWidth(2);
        sill.setArcHeight(2);
        sill.setFill(Color.WHITE);
        return new Group(pane, bars, sill);
    }

    /** A small chapel with a spire and a gold star, drawn about its foot. */
    private static Group chapel() {
        Color wall = Color.web("#efe6d6");
        Color trim = Color.web("#8d2a37");
        Group chapel = new Group();
        Polygon spire = new Polygon(-26, -46, -15, -76, -4, -46);
        spire.setFill(trim);
        Polyline spireSnow = new Polyline(-27, -45.5, -15, -77.5, -3, -45.5);
        spireSnow.setStroke(Color.WHITE);
        spireSnow.setStrokeWidth(2.6);
        spireSnow.setStrokeLineJoin(StrokeLineJoin.ROUND);
        spireSnow.setStrokeLineCap(StrokeLineCap.ROUND);
        spireSnow.setFill(null);
        SVGPath star = path(STAR, GOLD);
        star.setStroke(GOLD_DEEP);
        star.setStrokeWidth(0.8);
        star.setScaleX(0.42);
        star.setScaleY(0.42);
        star.setLayoutX(-15);
        star.setLayoutY(-80);
        Rectangle tower = new Rectangle(-24, -46, 18, 46);
        tower.setFill(wall);
        Rectangle belfry = new Rectangle(-18.5, -40, 7, 10);
        belfry.setArcWidth(7);
        belfry.setArcHeight(7);
        belfry.setFill(LAMP_LIGHT);
        belfry.setStroke(trim);
        belfry.setStrokeWidth(1);
        Rectangle ledge = new Rectangle(-26, -47.5, 22, 3);
        ledge.setArcWidth(3);
        ledge.setArcHeight(3);
        ledge.setFill(Color.WHITE);
        Rectangle door = new Rectangle(-19, -14, 8, 14);
        door.setArcWidth(8);
        door.setArcHeight(8);
        door.setFill(trim);
        Polygon nave = new Polygon(-6, 0, -6, -28, 15, -45, 36, -28, 36, 0);
        nave.setFill(wall);
        Circle rose = new Circle(15, -33, 3.6, LAMP_LIGHT);
        rose.setStroke(trim);
        rose.setStrokeWidth(1);
        chapel.getChildren().addAll(spire, spireSnow, star, nave, rose);
        for (double x : new double[] {5, 25}) {
            Rectangle tall = new Rectangle(x - 3, -21, 6, 12);
            tall.setArcWidth(6);
            tall.setArcHeight(6);
            tall.setFill(LAMP_LIGHT);
            tall.setStroke(trim);
            tall.setStrokeWidth(1);
            chapel.getChildren().add(tall);
        }
        double slope = 17.0 / 21;
        Polyline eaves = new Polyline(-9, -28 + 3 * slope, 15, -45, 39, -28 + 3 * slope);
        eaves.setStroke(trim);
        eaves.setStrokeWidth(5.5);
        eaves.setFill(null);
        Polyline snow = new Polyline(-10, -28 + 4 * slope - 2.4, 15, -47.6, 40, -28 + 4 * slope - 2.4);
        snow.setStroke(Color.WHITE);
        snow.setStrokeWidth(4.6);
        snow.setStrokeLineJoin(StrokeLineJoin.ROUND);
        snow.setStrokeLineCap(StrokeLineCap.ROUND);
        snow.setFill(null);
        Ellipse drift = new Ellipse(4, 0.5, 38, 3.4);
        drift.setFill(Color.WHITE);
        chapel.getChildren().addAll(eaves, snow, tower, belfry, ledge, door, drift);
        return chapel;
    }

    /** A street lamp with a warm light, drawn about its foot. */
    private static Group lamp() {
        Circle glow = new Circle(0, -37.5, 10, Color.rgb(255, 212, 110, 0.3));
        Rectangle post = new Rectangle(-1.1, -34, 2.2, 34);
        post.setFill(IRON);
        Rectangle foot = new Rectangle(-2.6, -3, 5.2, 3);
        foot.setFill(IRON);
        Polygon light = new Polygon(-3.6, -34, 3.6, -34, 2.8, -41, -2.8, -41);
        light.setFill(LAMP_LIGHT);
        light.setStroke(IRON);
        light.setStrokeWidth(1);
        Polygon hood = new Polygon(-4.8, -41, 4.8, -41, 0, -45.5);
        hood.setFill(IRON);
        Ellipse snow = new Ellipse(0, -44.6, 4.2, 1.6);
        snow.setFill(Color.WHITE);
        return new Group(glow, post, foot, light, hood, snow);
    }

    /** Large six-armed snow crystals at the left and right of the start screen, above the hills. */
    private static List<Node> crystals(double width, double room, double zoom) {
        double[][] spots = {{0.055, 0.16, 15, 8}, {0.135, 0.38, 9, 22}, {0.04, 0.6, 11, 40}, {0.16, 0.74, 7, 12},
            {0.94, 0.2, 13, 30}, {0.87, 0.44, 8, 5}, {0.955, 0.66, 10, 18}, {0.845, 0.8, 6, 34}};
        List<Node> nodes = new ArrayList<>();
        for (double[] spot : spots) {
            double cy = room * spot[1];
            if (cy < 40 * zoom) {
                continue;
            }
            nodes.add(crystal(width * spot[0], cy, spot[2] * zoom, spot[3], zoom));
        }
        return nodes;
    }

    private static Node crystal(double cx, double cy, double radius, double turn, double zoom) {
        Path arms = new Path();
        for (int arm = 0; arm < 6; arm++) {
            double angle = Math.toRadians(arm * 60 + turn);
            double dx = Math.cos(angle);
            double dy = Math.sin(angle);
            arms.getElements().addAll(new MoveTo(cx, cy), new LineTo(cx + dx * radius, cy + dy * radius));
            for (double along : new double[] {0.55, 0.8}) {
                double bx = cx + dx * radius * along;
                double by = cy + dy * radius * along;
                double branch = radius * (along == 0.55 ? 0.3 : 0.2);
                for (int side : new int[] {-1, 1}) {
                    double a = angle + side * Math.toRadians(42);
                    arms.getElements().addAll(new MoveTo(bx, by),
                        new LineTo(bx + Math.cos(a) * branch, by + Math.sin(a) * branch));
                }
            }
        }
        arms.setStroke(CRYSTAL);
        arms.setStrokeWidth(Math.max(1, 1.5 * zoom));
        arms.setStrokeLineCap(StrokeLineCap.ROUND);
        return arms;
    }

    /**
     * Four pines in the front snow at the left, the tallest with a gold star, baubles and presents under it;
     * drawn at 100 %.
     */
    private static Group grove() {
        double ground = 240;
        double[][] trees = {{196, 1.0}, {150, 1.3}, {16, 1.6}, {64, 2.3}};
        Group art = new Group(new Rectangle(0, 0, 300, 300) {{ setFill(Color.TRANSPARENT); }});
        for (double[] tree : trees) {
            boolean tallest = tree[1] > 2;
            art.getChildren().add(pine(tree[0], ground - 54 * tree[1], tree[1], PINE, PINE_MID, Color.WHITE, true,
                tallest));
            Ellipse mound = new Ellipse(tree[0] + 20 * tree[1], ground, 15 * tree[1], 3.6 * tree[1] / 1.6);
            mound.setFill(Color.WHITE);
            art.getChildren().add(mound);
        }
        // Baubles on the tallest tree, in tree units (40 wide, 54 tall).
        double x0 = 64;
        double y0 = ground - 54 * 2.3;
        Color blue = Color.web("#4a90d9");
        Color[] colours = {GOLD, BERRY, blue, GOLD, BERRY, GOLD, blue, BERRY, GOLD};
        double[][] at = {{9, 43}, {20, 44.5}, {31, 43}, {14, 34.5}, {26, 35}, {20, 27}, {16, 20.5}, {24.5, 21},
            {20, 12.5}};
        for (int i = 0; i < at.length; i++) {
            Circle bauble = new Circle(x0 + at[i][0] * 2.3, y0 + at[i][1] * 2.3, 2.8, colours[i]);
            bauble.setStroke(colours[i].darker());
            bauble.setStrokeWidth(0.6);
            art.getChildren().addAll(bauble,
                new Circle(bauble.getCenterX() - 0.9, bauble.getCenterY() - 0.9, 0.8, Color.rgb(255, 255, 255, 0.85)));
        }
        art.getChildren().addAll(
            present(88, ground + 3, 20, 15, CRANBERRY, GOLD),
            present(110, ground + 3, 15, 21, PINE_MID, Color.WHITE),
            present(127, ground + 3, 22, 12, GOLD, CRANBERRY));
        return art;
    }

    /** A present standing on {@code base}: a box with a lid, a ribbon and a bow. */
    private static Group present(double x, double base, double w, double h, Color box, Color ribbon) {
        Rectangle body = new Rectangle(x, base - h, w, h);
        body.setFill(box);
        Rectangle lid = new Rectangle(x - 1.5, base - h - 3.6, w + 3, 4.2);
        lid.setArcWidth(1.6);
        lid.setArcHeight(1.6);
        lid.setFill(box.deriveColor(0, 1, 0.86, 1));
        Rectangle band = new Rectangle(x + w / 2 - 2, base - h - 3.6, 4, h + 3.6);
        band.setFill(ribbon);
        Group gift = new Group(body, lid, band);
        for (int side : new int[] {-1, 1}) {
            Ellipse loop = new Ellipse(x + w / 2 + side * 3.6, base - h - 6, 4, 2.6);
            loop.setRotate(-side * 24);
            loop.setFill(ribbon);
            loop.setStroke(ribbon.deriveColor(0, 1, 0.78, 1));
            loop.setStrokeWidth(0.6);
            gift.getChildren().add(loop);
        }
        gift.getChildren().add(new Circle(x + w / 2, base - h - 5.4, 1.7, ribbon.deriveColor(0, 1, 0.78, 1)));
        return gift;
    }

    /** The snowman at the right, in the front snow; drawn at 100 % in a 300 by 300 box. */
    private static Group snowmanScene() {
        Group man = snowman();
        man.getTransforms().add(new Translate(150, 90));
        return new Group(new Rectangle(0, 0, 300, 300) {{ setFill(Color.TRANSPARENT); }}, man);
    }

    /**
     * A round snowman in a Santa hat like the logo's, with rosy cheeks, a carrot nose, a striped cranberry scarf
     * and twig arms, lit from the upper left; drawn standing on y = 150 about x = 60.
     */
    private static Group snowman() {
        Ellipse shadow = new Ellipse(62, 150, 44, 5);
        shadow.setFill(SNOW_SHADE);
        Path arms = new Path(new MoveTo(31, 100), new LineTo(7, 82), new MoveTo(15, 88), new LineTo(9, 77),
            new MoveTo(89, 100), new LineTo(114, 86), new MoveTo(105, 91), new LineTo(115, 96));
        arms.setStroke(BARK);
        arms.setStrokeWidth(2.8);
        arms.setStrokeLineCap(StrokeLineCap.ROUND);
        Circle body = new Circle(60, 114, 34, SNOW_SHADE);
        body.setStroke(SNOW_LINE);
        body.setStrokeWidth(1.2);
        Circle bodyLight = new Circle(56.5, 110.5, 30, Color.WHITE);
        Circle head = new Circle(60, 64, 22, SNOW_SHADE);
        head.setStroke(SNOW_LINE);
        head.setStrokeWidth(1.2);
        Circle headLight = new Circle(57.8, 61.8, 19.4, Color.WHITE);
        Group man = new Group(shadow, arms, body, bodyLight, head, headLight);
        Color cheek = Color.web("#f7bcc8");
        man.getChildren().addAll(new Circle(47.5, 69, 3.6, cheek), new Circle(72.5, 69, 3.6, cheek));
        for (double x : new double[] {53, 67}) {
            man.getChildren().addAll(new Circle(x, 61, 2.4, INK), new Circle(x - 0.8, 60.2, 0.7, Color.WHITE));
        }
        Polygon nose = new Polygon(60, 64.5, 76, 68, 60, 70.5);
        nose.setFill(CARROT);
        man.getChildren().add(nose);
        for (double[] dot : new double[][] {{52.5, 74.5}, {56.2, 76.6}, {60.2, 77.3}, {64.2, 76.6}, {67.9, 74.5}}) {
            man.getChildren().add(new Circle(dot[0], dot[1], 1.15, INK));
        }
        for (double y : new double[] {103, 115, 127}) {
            man.getChildren().add(new Circle(60, y, 2.7, INK));
        }
        // The scarf: a band round the neck and a tail hanging over the chest, in cranberry with white stripes.
        Polygon tail = new Polygon(63, 86, 72, 85, 78, 111, 68, 113);
        tail.setFill(CRANBERRY);
        Rectangle band = new Rectangle(37, 81, 46, 9.5);
        band.setArcWidth(9);
        band.setArcHeight(9);
        band.setFill(CRANBERRY);
        band.setRotate(-3);
        Path stripes = new Path(new MoveTo(65.5, 95), new LineTo(74.2, 93.6), new MoveTo(66.8, 101.5),
            new LineTo(75.8, 100), new MoveTo(45, 81.8), new LineTo(45.6, 90.8), new MoveTo(52, 81.4),
            new LineTo(52.6, 90.4));
        stripes.setStroke(Color.WHITE);
        stripes.setStrokeWidth(1.8);
        Path fringe = new Path(new MoveTo(69.5, 113), new LineTo(69.8, 117), new MoveTo(73, 112.4),
            new LineTo(73.4, 116.4), new MoveTo(76.4, 111.8), new LineTo(77, 115.8));
        fringe.setStroke(CRANBERRY);
        fringe.setStrokeWidth(1.6);
        fringe.setStrokeLineCap(StrokeLineCap.ROUND);
        man.getChildren().addAll(tail, fringe, band, stripes);
        // The hat, tipped to the right, its tip hanging down.
        SVGPath cone = path("M40 47 Q43 21 66 18 Q84 16 90 31 Q82 25 75 30 Q78 39 81 47Z", CRANBERRY);
        cone.setStroke(CRANBERRY_DEEP);
        cone.setStrokeWidth(0.7);
        Rectangle brim = new Rectangle(36, 42.5, 49, 9.5);
        brim.setArcWidth(9.5);
        brim.setArcHeight(9.5);
        brim.setFill(Color.WHITE);
        brim.setStroke(SNOW_LINE);
        brim.setStrokeWidth(0.9);
        Circle pompom = new Circle(90, 32, 5.6, Color.WHITE);
        pompom.setStroke(SNOW_LINE);
        pompom.setStrokeWidth(0.9);
        man.getChildren().addAll(cone, brim, pompom);
        return man;
    }

    /**
     * A string of lights hung in swags under the top bar, with a gold bow where two swags meet; the bulbs
     * twinkle while snow falls.
     */
    private static Region garland() {
        Color[] colours = {Color.web("#e2343f"), GOLD, Color.web("#2fa36b"), Color.web("#4a90d9")};
        Pane lights = new Pane() {
            private double built = -1;
            private final List<Circle> glows = new ArrayList<>();
            private final Random random = new Random(9);
            private long lastTwinkle;
            private final BooleanBinding running = animate(this);
            private final AnimationTimer twinkle = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    if (now - lastTwinkle < 800_000_000L) {
                        return;
                    }
                    lastTwinkle = now;
                    for (Circle glow : glows) {
                        glow.setOpacity(random.nextDouble() < 0.35 ? 0.15 : 1);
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
                    glows.forEach(glow -> glow.setOpacity(1));
                }
            }

            @Override
            protected double computePrefHeight(double width) {
                return 44 * DesktopUi.interfaceZoom().get();
            }

            @Override
            protected void layoutChildren() {
                double width = getWidth();
                if (width == built) {
                    return;
                }
                built = width;
                double zoom = DesktopUi.interfaceZoom().get();
                int swags = Math.max(3, (int) Math.round(width / (180 * zoom)));
                double span = width / swags;
                double top = 1.5 * zoom;
                double sag = 18 * zoom;
                Path wire = new Path(new MoveTo(0, top));
                List<Node> bulbs = new ArrayList<>();
                List<Node> bows = new ArrayList<>();
                glows.clear();
                int index = 0;
                for (int swag = 0; swag < swags; swag++) {
                    double x0 = swag * span;
                    double cx = x0 + span / 2;
                    double cy = top + 2 * sag;
                    wire.getElements().add(new QuadCurveTo(cx, cy, x0 + span, top));
                    for (int b = 1; b <= 5; b++, index++) {
                        double t = b / 6.0;
                        double u = 1 - t;
                        double x = u * u * x0 + 2 * u * t * cx + t * t * (x0 + span);
                        double y = u * u * top + 2 * u * t * cy + t * t * top;
                        Color colour = colours[index % colours.length];
                        Circle glow = new Circle(x, y + 5.2 * zoom, 5.6 * zoom, colour.deriveColor(0, 1, 1, 0.22));
                        Rectangle cap = new Rectangle(x - 1.4 * zoom, y - 0.4 * zoom, 2.8 * zoom, 2.4 * zoom);
                        cap.setFill(Color.web("#0f3a28"));
                        Ellipse glass = new Ellipse(x, y + 5.2 * zoom, 2.5 * zoom, 3.5 * zoom);
                        glass.setFill(colour);
                        glows.add(glow);
                        bulbs.addAll(List.of(glow, glass, cap));
                    }
                    if (swag > 0) {
                        bows.add(bow(x0, top + 1.5 * zoom, zoom));
                    }
                }
                wire.setStroke(Color.web("#0f3a28"));
                wire.setStrokeWidth(1.1 * zoom);
                wire.setFill(null);
                List<Node> nodes = new ArrayList<>();
                nodes.add(wire);
                nodes.addAll(bulbs);
                nodes.addAll(bows);
                getChildren().setAll(nodes);
            }
        };
        lights.setMouseTransparent(true);
        lights.setFocusTraversable(false);
        return lights;
    }

    private static Node bow(double x, double y, double zoom) {
        Group bow = new Group();
        for (int side : new int[] {-1, 1}) {
            Ellipse loop = new Ellipse(x + side * 3.4 * zoom, y, 3.6 * zoom, 2.3 * zoom);
            loop.setRotate(side * 22);
            loop.setFill(GOLD);
            loop.setStroke(GOLD_DEEP);
            loop.setStrokeWidth(0.7 * zoom);
            Path tail = new Path(new MoveTo(x, y), new LineTo(x + side * 2.6 * zoom, y + 6.5 * zoom));
            tail.setStroke(GOLD_DEEP);
            tail.setStrokeWidth(1.3 * zoom);
            tail.setStrokeLineCap(StrokeLineCap.ROUND);
            bow.getChildren().addAll(tail, loop);
        }
        bow.getChildren().add(new Circle(x, y, 1.7 * zoom, GOLD_DEEP));
        return bow;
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

    /**
     * A pine bough along the top right corner of the start screen's card, with a cranberry and a gold bauble
     * hanging from it; shown only in the Christmas appearance.
     */
    static Node cornerBough() {
        Group art = new Group(new Rectangle(0, 0, 76, 62) {{ setFill(Color.TRANSPARENT); }});
        // The baubles hang behind the bough, each on its own thread.
        double[][] baubles = {{46, 30, 9.5}, {25, 24, 6.5}};
        Color[][] colours = {{CRANBERRY, CRANBERRY_DEEP}, {GOLD, GOLD_DEEP}};
        for (int i = 0; i < baubles.length; i++) {
            double x = baubles[i][0];
            double r = baubles[i][1] == 30 ? 9.5 : 6.5;
            double cy = baubles[i][1] + r;
            Path thread = new Path(new MoveTo(x, 9), new LineTo(x, cy - r - 2.5));
            thread.setStroke(GOLD_DEEP);
            thread.setStrokeWidth(0.9);
            Rectangle cap = new Rectangle(x - 2.6, cy - r - 3.4, 5.2, 4);
            cap.setArcWidth(1.6);
            cap.setArcHeight(1.6);
            cap.setFill(Color.web("#c9cfd6"));
            cap.setStroke(Color.web("#8f99a4"));
            cap.setStrokeWidth(0.5);
            Circle ball = new Circle(x, cy, r, colours[i][0]);
            ball.setStroke(colours[i][1]);
            ball.setStrokeWidth(0.8);
            Path band = new Path(new MoveTo(x - r * 0.92, cy + r * 0.12), new QuadCurveTo(x, cy + r * 0.5, x + r * 0.92,
                cy + r * 0.12));
            band.setStroke(i == 0 ? GOLD : Color.WHITE);
            band.setStrokeWidth(i == 0 ? 1.6 : 1.2);
            band.setFill(null);
            Circle shine = new Circle(x - r * 0.38, cy - r * 0.38, r * 0.2, Color.rgb(255, 255, 255, 0.75));
            art.getChildren().addAll(thread, cap, ball, band, shine);
        }
        // The bough: a twig with flat needles fanning toward its tip, a little snow on top.
        Path twig = new Path(new MoveTo(2, 11), new QuadCurveTo(36, 5, 72, 9), new MoveTo(34, 8),
            new QuadCurveTo(46, 2, 56, 1));
        twig.setStroke(BARK);
        twig.setStrokeWidth(1.6);
        twig.setStrokeLineCap(StrokeLineCap.ROUND);
        twig.setFill(null);
        Path needlesDark = new Path();
        Path needlesLight = new Path();
        for (double x = 4; x <= 68; x += 3.2) {
            double t = (x - 2) / 70;
            double y = (1 - t) * (1 - t) * 11 + 2 * (1 - t) * t * 6.6 + t * t * 9;
            double length = 8.5 - t * 3.5;
            for (int side : new int[] {-1, 1}) {
                double a = Math.toRadians(side * 38 - 4);
                Path target = side < 0 ? needlesLight : needlesDark;
                target.getElements().addAll(new MoveTo(x, y),
                    new LineTo(x + Math.cos(a) * length, y + Math.sin(a) * length));
            }
        }
        for (double x = 36; x <= 54; x += 3.2) {
            double t = (x - 34) / 22;
            double y = (1 - t) * (1 - t) * 8 + 2 * (1 - t) * t * 2 + t * t * 1;
            for (int side : new int[] {-1, 1}) {
                double a = Math.toRadians(side * 40 - 22);
                Path target = side < 0 ? needlesLight : needlesDark;
                target.getElements().addAll(new MoveTo(x, y),
                    new LineTo(x + Math.cos(a) * 6, y + Math.sin(a) * 6));
            }
        }
        needlesDark.setStroke(PINE);
        needlesLight.setStroke(PINE_MID);
        for (Path needles : List.of(needlesDark, needlesLight)) {
            needles.setStrokeWidth(2.1);
            needles.setStrokeLineCap(StrokeLineCap.ROUND);
        }
        Path snow = new Path(new MoveTo(10, 6.6), new QuadCurveTo(22, 3.6, 32, 4.8), new MoveTo(44, 1.6),
            new QuadCurveTo(50, -0.6, 55, -0.4));
        snow.setStroke(Color.WHITE);
        snow.setStrokeWidth(2.4);
        snow.setStrokeLineCap(StrokeLineCap.ROUND);
        snow.setFill(null);
        Group bough = new Group(twig, needlesLight, needlesDark, snow);
        bough.setTranslateY(2);
        art.getChildren().add(bough);
        Node node = zoomed(art);
        node.visibleProperty().bind(ACTIVE.getReadOnlyProperty());
        return node;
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
