package com.facturxutils.desktop;

import java.util.function.LongSupplier;
import javafx.animation.Interpolator;
import javafx.animation.KeyFrame;
import javafx.animation.KeyValue;
import javafx.animation.Timeline;
import javafx.scene.Parent;
import javafx.util.Duration;

/**
 * When the progress scrim can be seen. It covers its part of the window from the first moment, so a click cannot
 * reach what is under it, but it stays transparent for {@link #DELAY}: work that ends sooner never flashes it.
 * While it is transparent its Cancel button takes no clicks either; Esc cancels from the start. Work started through
 * {@link #continuing}, such as the rendering after an invoice was opened, goes on with the same scrim.
 */
final class BusyScrim {
    static final Duration DELAY = Duration.millis(150);
    static final Duration FADE = Duration.millis(100);

    private final Parent overlay;
    private final LongSupplier nanoTime;
    private Timeline reveal;
    private long startedAt;
    private boolean continuing;

    BusyScrim(Parent overlay) {
        this(overlay, System::nanoTime);
    }

    BusyScrim(Parent overlay, LongSupplier nanoTime) {
        this.overlay = overlay;
        this.nanoTime = nanoTime;
        overlay.setVisible(false);
        overlay.setManaged(false);
    }

    /**
     * Runs {@code start}, which may begin work that belongs to the work that has just ended. Called in the same turn
     * of the JavaFX thread as {@link #hide()}, so that no frame is drawn between the two.
     */
    void continuing(Runnable start) {
        continuing = true;
        try {
            start.run();
        } finally {
            continuing = false;
        }
    }

    void show() {
        if (overlay.isVisible()) {
            return;
        }
        long now = nanoTime.getAsLong();
        if (!continuing) {
            startedAt = now;
            overlay.setOpacity(0);
        }
        overlay.setManaged(true);
        overlay.setVisible(true);
        acceptClicks(overlay.getOpacity() > 0);
        Duration wait = remainingDelay(now - startedAt);
        Duration fade = Motion.reduced() ? Duration.ONE : FADE;
        reveal = new Timeline(
            new KeyFrame(wait, event -> acceptClicks(true),
                new KeyValue(overlay.opacityProperty(), overlay.getOpacity())),
            new KeyFrame(wait.add(fade), new KeyValue(overlay.opacityProperty(), 1, Interpolator.EASE_OUT)));
        reveal.play();
    }

    void hide() {
        if (!overlay.isVisible()) {
            return;
        }
        if (reveal != null) {
            reveal.stop();
            reveal = null;
        }
        overlay.setVisible(false);
        overlay.setManaged(false);
    }

    /** The overlay itself always takes the clicks; this is about the panel on it. */
    private void acceptClicks(boolean accept) {
        overlay.getChildrenUnmodifiable().forEach(child -> child.setMouseTransparent(!accept));
    }

    /** How long a scrim whose work began {@code elapsedNanos} ago stays transparent. */
    static Duration remainingDelay(long elapsedNanos) {
        return Duration.millis(Math.max(0, DELAY.toMillis() - elapsedNanos / 1e6));
    }
}
