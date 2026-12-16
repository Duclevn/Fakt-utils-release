package com.facturxutils.desktop;

import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.beans.property.ReadOnlyBooleanProperty;
import javafx.scene.Node;
import javafx.util.Duration;

/**
 * The window's short entrances: a panel or page that opens fades in while it slides the last few pixels to its
 * place. It is laid out once, at its final size, and only its opacity and translation change, so no frame repeats
 * the layout, and the frames move one picture of it instead of drawing its text and shadow again. It takes focus and clicks from the start, and closing is immediate. Windows' reduced-motion setting
 * (Settings &gt; Accessibility &gt; Visual effects &gt; Animation effects) turns the entrances off.
 */
final class Motion {
    static final Duration ENTER = Duration.millis(140);
    private static final String RUNNING = "peppol-utils.motion";

    private Motion() {
    }

    /** Lets {@code node}, already in its place, come in from {@code dx}, {@code dy} pixels away. */
    static void enter(Node node, double dx, double dy) {
        finish(node);
        if (reduced()) {
            return;
        }
        node.setCache(true);
        node.setOpacity(0);
        node.setTranslateX(dx);
        node.setTranslateY(dy);
        Timeline entrance = new Timeline(new KeyFrame(ENTER,
            new KeyValue(node.opacityProperty(), 1, Interpolator.EASE_OUT),
            new KeyValue(node.translateXProperty(), 0, Interpolator.EASE_OUT),
            new KeyValue(node.translateYProperty(), 0, Interpolator.EASE_OUT)));
        entrance.setOnFinished(event -> {
            node.getProperties().remove(RUNNING);
            node.setCache(false);
        });
        node.getProperties().put(RUNNING, entrance);
        entrance.play();
    }

    /** Puts {@code node} in its place at once, when it is still coming in. */
    static void finish(Node node) {
        if (node.getProperties().remove(RUNNING) instanceof Timeline running) {
            running.stop();
            node.setCache(false);
            node.setOpacity(1);
            node.setTranslateX(0);
            node.setTranslateY(0);
        }
    }

    static boolean reduced() {
        ReadOnlyBooleanProperty reduced = ChristmasDecor.reducedMotion();
        return reduced.get();
    }
}
