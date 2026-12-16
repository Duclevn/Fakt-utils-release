package com.facturxutils.desktop;

import javafx.collections.ListChangeListener;
import javafx.scene.control.Tooltip;
import javafx.stage.Window;

/**
 * Keeps a tooltip inside the window that owns it. A JavaFX tooltip is a window of its own, placed
 * beside the pointer, so one opened near the right edge (the Peppol lookup button, the toolbar)
 * sticks out of the application onto the desktop. This slides it left until it fits, and keeps it
 * from crossing the left edge of the window.
 */
final class TooltipPlacement {
    /** Space kept between a tooltip and the window edge, in pixels. */
    static final double MARGIN = 8.0;
    /** The widest a tooltip grows before its text wraps onto another line, in pixels. */
    static final double MAX_WIDTH = 360.0;

    private TooltipPlacement() {
    }

    /** Fits every tooltip the application shows from now on. */
    static void install() {
        Window.getWindows().addListener((ListChangeListener<Window>) change -> {
            while (change.next()) {
                for (Window window : change.getAddedSubList()) {
                    if (window instanceof Tooltip tooltip) {
                        tooltip.setWrapText(true);
                        tooltip.setMaxWidth(MAX_WIDTH);
                        keepInside(tooltip);
                    }
                }
            }
        });
    }

    private static void keepInside(Tooltip tooltip) {
        Runnable fit = () -> {
            Window owner = tooltip.getOwnerWindow();
            if (owner == null || !tooltip.isShowing() || tooltip.getWidth() <= 0) {
                return;
            }
            double limit = maxWidthIn(owner.getWidth());
            if (tooltip.getMaxWidth() != limit) {
                tooltip.setMaxWidth(limit);
            }
            double x = fittedX(tooltip.getX(), tooltip.getWidth(), owner.getX(), owner.getWidth());
            if (x != tooltip.getX()) {
                tooltip.setX(x);
            }
        };
        tooltip.showingProperty().addListener((observable, was, now) -> fit.run());
        tooltip.widthProperty().addListener((observable, was, now) -> fit.run());
        tooltip.xProperty().addListener((observable, was, now) -> fit.run());
    }

    /**
     * The widest a tooltip may be inside a window {@code ownerWidth} wide: {@link #MAX_WIDTH}, or less in a
     * window too narrow for that, so the text wraps in a box that fits.
     */
    static double maxWidthIn(double ownerWidth) {
        return Math.max(120.0, Math.min(MAX_WIDTH, ownerWidth - 2 * MARGIN));
    }

    /**
     * The x a tooltip {@code width} wide should take inside a window spanning
     * {@code ownerX} to {@code ownerX + ownerWidth}: the requested x when it fits, else the
     * nearest x that does. A tooltip wider than the window starts at the left margin.
     */
    static double fittedX(double x, double width, double ownerX, double ownerWidth) {
        double left = ownerX + MARGIN;
        double right = ownerX + ownerWidth - MARGIN - width;
        if (right < left) {
            return left;
        }
        return Math.max(left, Math.min(x, right));
    }
}
