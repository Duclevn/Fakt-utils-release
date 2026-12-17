package com.facturxutils.desktop;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import javafx.animation.AnimationTimer;
import javafx.beans.binding.BooleanBinding;
import javafx.scene.Group;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.paint.Color;
import javafx.scene.paint.CycleMethod;
import javafx.scene.paint.LinearGradient;
import javafx.scene.paint.Paint;
import javafx.scene.paint.RadialGradient;
import javafx.scene.paint.Stop;
import javafx.scene.shape.FillRule;
import javafx.scene.shape.SVGPath;
import javafx.scene.shape.StrokeLineCap;
import javafx.scene.shape.StrokeLineJoin;
import javafx.scene.transform.Scale;

/**
 * The Christmas start screen's street: a little market square on Christmas Eve, with coloured shops, a decorated
 * tree, lamps, strings of lights, a family hurrying home with a present, a car with a tree on its roof and Santa's
 * sleigh over the roofs, and gold snowflakes at both sides of the sky. Flat vector shapes read from
 * {@code christmas-street.txt}; the street spans the width at the bottom of the screen, scaled with the width, and
 * one bulb in three twinkles while snow falls.
 */
final class ChristmasStreet {
    static final double WIDTH = 1440;
    static final double HEIGHT = 420;
    /**
     * Where the gables and strings of lights under the start screen's last line begin, from the top of the art;
     * the text stays above it.
     */
    static final double CLEAR_TOP = 166;
    private static final double DUST_WIDTH = 260;
    private static final double DUST_HEIGHT = 380;
    private static final double TWINKLE_SECONDS = 3.6;
    private static final double DIM = 0.48;

    private record Piece(String layer, String path, Paint fill, Paint stroke, double strokeWidth, List<Double> dashes,
                         StrokeLineCap cap, StrokeLineJoin join, double opacity, FillRule rule, double twinkle) {
    }

    private record Twinkle(SVGPath shape, double opacity, double delay) {
    }

    private static List<Piece> pieces;

    private ChristmasStreet() {
    }

    /** The empty height the start screen keeps under its content, at this width, so the street stays clear. */
    static double clearance(double width) {
        return (HEIGHT - CLEAR_TOP) * width / WIDTH;
    }

    static Region scene() {
        List<Twinkle> twinkles = new ArrayList<>();
        Group street = group("S", twinkles);
        Group west = group("W", twinkles);
        Group east = group("W", twinkles);
        Pane pane = new Pane(west, east, street) {
            private final BooleanBinding running = ChristmasDecor.animate(this);
            private long lastFrame;
            private final AnimationTimer timer = new AnimationTimer() {
                @Override
                public void handle(long now) {
                    // Twenty frames a second are plenty for a slow glow.
                    if (now - lastFrame < 50_000_000L) {
                        return;
                    }
                    lastFrame = now;
                    double time = now / 1e9;
                    for (Twinkle twinkle : twinkles) {
                        twinkle.shape().setOpacity(twinkle.opacity() * glint(time + twinkle.delay()));
                    }
                }
            };

            {
                running.addListener((obs, was, on) -> toggle(on));
                toggle(running.get());
            }

            private void toggle(boolean on) {
                if (on) {
                    timer.start();
                } else {
                    timer.stop();
                    twinkles.forEach(twinkle -> twinkle.shape().setOpacity(twinkle.opacity()));
                }
            }

            @Override
            protected void layoutChildren() {
                double width = getWidth();
                double height = getHeight();
                double scale = width / WIDTH;
                street.getTransforms().setAll(new Scale(scale, scale));
                street.setLayoutX(0);
                street.setLayoutY(height - HEIGHT * scale);
                // The snowflakes stand in the upper sky at both sides, a little smaller in a narrower window and
                // gone when the commands need the room.
                double share = width >= 1120 ? 0.19 : width >= 940 ? 0.12 : 0;
                west.setVisible(share > 0);
                east.setVisible(share > 0);
                if (share > 0) {
                    double boxWidth = width * share;
                    double boxHeight = height * 0.45;
                    double dust = Math.min(boxWidth / DUST_WIDTH, boxHeight / DUST_HEIGHT);
                    double inset = (boxWidth - DUST_WIDTH * dust) / 2;
                    double drop = (boxHeight - DUST_HEIGHT * dust) / 2;
                    west.getTransforms().setAll(new Scale(dust, dust));
                    west.setLayoutX(inset);
                    west.setLayoutY(height * 0.04 + drop);
                    east.getTransforms().setAll(new Scale(-dust, dust));
                    east.setLayoutX(width - inset);
                    east.setLayoutY(height * 0.09 + drop);
                }
            }
        };
        pane.setMouseTransparent(true);
        pane.setFocusTraversable(false);
        pane.setMinSize(0, 0);
        return pane;
    }

    /** The glow of a twinkling bulb: from dim to full and back in 3.6 seconds, easing at both ends. */
    static double glint(double seconds) {
        double phase = (seconds % TWINKLE_SECONDS + TWINKLE_SECONDS) % TWINKLE_SECONDS / TWINKLE_SECONDS;
        double rise = phase < 0.5 ? phase * 2 : (1 - phase) * 2;
        double eased = rise * rise * (3 - 2 * rise);
        return DIM + (1 - DIM) * eased;
    }

    private static Group group(String layer, List<Twinkle> twinkles) {
        Group group = new Group();
        for (Piece piece : pieces()) {
            if (!piece.layer().equals(layer)) {
                continue;
            }
            SVGPath shape = new SVGPath();
            shape.setContent(piece.path());
            shape.setFill(piece.fill());
            shape.setStroke(piece.stroke());
            if (piece.stroke() != null) {
                shape.setStrokeWidth(piece.strokeWidth());
                shape.setStrokeLineCap(piece.cap());
                shape.setStrokeLineJoin(piece.join());
                shape.setStrokeMiterLimit(4);
                shape.getStrokeDashArray().setAll(piece.dashes());
            }
            shape.setFillRule(piece.rule());
            shape.setOpacity(piece.opacity());
            if (!Double.isNaN(piece.twinkle())) {
                twinkles.add(new Twinkle(shape, piece.opacity(), piece.twinkle()));
            }
            group.getChildren().add(shape);
        }
        group.setManaged(false);
        return group;
    }

    private static synchronized List<Piece> pieces() {
        if (pieces == null) {
            pieces = read();
        }
        return pieces;
    }

    private static List<Piece> read() {
        List<Piece> read = new ArrayList<>();
        try (InputStream in = ChristmasStreet.class.getResourceAsStream("christmas-street.txt")) {
            if (in == null) {
                throw new IllegalStateException("christmas-street.txt is missing");
            }
            BufferedReader lines = new BufferedReader(new InputStreamReader(in, StandardCharsets.UTF_8));
            for (String line = lines.readLine(); line != null; line = lines.readLine()) {
                if (line.isBlank() || line.startsWith("#")) {
                    continue;
                }
                String[] f = line.split("\t", -1);
                List<Double> dashes = new ArrayList<>();
                if (!f[5].equals("-")) {
                    for (String dash : f[5].split(",")) {
                        dashes.add(Double.parseDouble(dash));
                    }
                }
                read.add(new Piece(f[0], f[1], paint(f[2]), paint(f[3]), Double.parseDouble(f[4]), List.copyOf(dashes),
                    switch (f[6]) {
                        case "round" -> StrokeLineCap.ROUND;
                        case "square" -> StrokeLineCap.SQUARE;
                        default -> StrokeLineCap.BUTT;
                    },
                    switch (f[7]) {
                        case "round" -> StrokeLineJoin.ROUND;
                        case "bevel" -> StrokeLineJoin.BEVEL;
                        default -> StrokeLineJoin.MITER;
                    },
                    Double.parseDouble(f[8]), f[9].equals("evenodd") ? FillRule.EVEN_ODD : FillRule.NON_ZERO,
                    f[10].equals("-") ? Double.NaN : Double.parseDouble(f[10])));
            }
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return List.copyOf(read);
    }

    static Paint paint(String text) {
        if (text.equals("-")) {
            return null;
        }
        if (text.startsWith("#")) {
            return colour(text);
        }
        String[] f = text.split("\\|");
        boolean proportional = f[1].equals("1");
        List<Stop> stops = new ArrayList<>();
        for (String stop : f[f.length - 1].split(",")) {
            int colon = stop.indexOf(':');
            stops.add(new Stop(Double.parseDouble(stop.substring(0, colon)), colour(stop.substring(colon + 1))));
        }
        double[] v = new double[f.length - 3];
        for (int i = 0; i < v.length; i++) {
            v[i] = Double.parseDouble(f[i + 2]);
        }
        if (f[0].equals("L")) {
            return new LinearGradient(v[0], v[1], v[2], v[3], proportional, CycleMethod.NO_CYCLE, stops);
        }
        double radius = v[2];
        double dx = v[3] - v[0];
        double dy = v[4] - v[1];
        double focus = radius > 0 ? Math.min(0.99, Math.hypot(dx, dy) / radius) : 0;
        return new RadialGradient(Math.toDegrees(Math.atan2(dy, dx)), focus, v[0], v[1], radius, proportional,
            CycleMethod.NO_CYCLE, stops);
    }

    private static Color colour(String hex) {
        int r = Integer.parseInt(hex.substring(1, 3), 16);
        int g = Integer.parseInt(hex.substring(3, 5), 16);
        int b = Integer.parseInt(hex.substring(5, 7), 16);
        double a = hex.length() >= 9 ? Integer.parseInt(hex.substring(7, 9), 16) / 255.0 : 1;
        return Color.rgb(r, g, b, a);
    }
}
