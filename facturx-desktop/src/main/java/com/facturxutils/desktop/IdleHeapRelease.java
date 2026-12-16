package com.facturxutils.desktop;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.function.BooleanSupplier;
import java.util.function.LongSupplier;

import javafx.animation.PauseTransition;
import javafx.util.Duration;

/**
 * Native desktop only: one full garbage collection after heavy work, at a moment nobody notices.
 *
 * <p>Opening an invoice, a worker job or a PDF page render leaves tens of megabytes of
 * garbage behind. The native image's serial collector promotes much of it to the old
 * generation, which it collects only when the old generation fills up, so an idle window
 * keeps that garbage, and the memory under it, indefinitely. A full collection frees it, and
 * the collector then returns the empty heap chunks to Windows.
 *
 * <p>The collection stops every thread, the window's too: 80 to 110 ms on a fast desktop. So it
 * waits until the window is in the background, or until the user has not touched the mouse or the
 * keyboard for {@link #FOREGROUND_QUIET}. Each {@link #workFinished()} restarts the wait, so a burst
 * of work ends in a single collection, and nothing runs while the window is busy. The JVM build (the
 * universal JAR) never collects explicitly: its collector sizes the heap itself.
 */
class IdleHeapRelease {
    /** Quiet time after the last heavy operation while another window has the user's attention. */
    static final Duration BACKGROUND_QUIET = Duration.seconds(2);
    /** Time without any input, or work, before a window in the foreground is collected. */
    static final Duration FOREGROUND_QUIET = Duration.seconds(30);

    private final boolean enabled;
    private final BooleanSupplier busy;
    private final BooleanSupplier inForeground;
    private final LongSupplier nanoTime;
    private final Executor executor;
    private PauseTransition pause;
    private boolean pending;
    private long lastActivity;

    IdleHeapRelease(boolean enabled, BooleanSupplier busy, BooleanSupplier inForeground, Executor executor) {
        this(enabled, busy, inForeground, System::nanoTime, executor);
    }

    IdleHeapRelease(boolean enabled, BooleanSupplier busy, BooleanSupplier inForeground, LongSupplier nanoTime,
        Executor executor) {
        this.enabled = enabled;
        this.busy = busy;
        this.inForeground = inForeground;
        this.nanoTime = nanoTime;
        this.executor = executor;
    }

    /** True in the native image (the Windows desktop), false on a JVM. */
    static boolean inNativeImage() {
        return "runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode"));
    }

    boolean enabled() {
        return enabled;
    }

    /** Called on the JavaFX thread when an operation that allocated heavily has ended. */
    void workFinished() {
        if (!enabled) {
            return;
        }
        pending = true;
        lastActivity = nanoTime.getAsLong();
        waitFor(quietLeft());
    }

    /** Called for every mouse, scroll and key event, so it does no more than note the time. */
    void userActive() {
        lastActivity = nanoTime.getAsLong();
    }

    /** The window came to the foreground or left it. */
    void windowChanged() {
        if (pending) {
            lastActivity = nanoTime.getAsLong();
            waitFor(quietLeft());
        }
    }

    /** Runs when a wait ends: collects unless the window is busy or was used meanwhile. */
    void collectIfIdle() {
        if (!pending || busy.getAsBoolean()) {
            // The operation that keeps the window busy calls workFinished() when it ends.
            return;
        }
        Duration left = quietLeft();
        if (left.greaterThan(Duration.ZERO)) {
            waitFor(left);
            return;
        }
        pending = false;
        try {
            executor.execute(System::gc);
        } catch (RejectedExecutionException ignored) {
            // The window is closing.
        }
    }

    private Duration quietLeft() {
        Duration quiet = inForeground.getAsBoolean() ? FOREGROUND_QUIET : BACKGROUND_QUIET;
        double left = quiet.toMillis() - (nanoTime.getAsLong() - lastActivity) / 1e6;
        return left <= 0 ? Duration.ZERO : Duration.millis(Math.ceil(left));
    }

    /** Calls {@link #collectIfIdle()} after {@code time}; a new wait replaces a running one. */
    void waitFor(Duration time) {
        if (pause == null) {
            pause = new PauseTransition();
            pause.setOnFinished(event -> collectIfIdle());
        }
        pause.stop();
        pause.setDuration(time);
        pause.playFromStart();
    }
}
