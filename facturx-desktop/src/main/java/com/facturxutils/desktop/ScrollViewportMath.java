package com.facturxutils.desktop;

/**
 * Normalized-to-pixel conversion used when a scrollable JavaFX content tree
 * changes height (for example, when a document details pane is expanded).
 */
final class ScrollViewportMath {
    private static final double OVERFLOW_EPSILON = 0.5;

    private ScrollViewportMath() {
    }

    /**
     * Returns whether a scrollable content extent exceeds its viewport by more
     * than the small layout-rounding tolerance used by JavaFX.
     */
    static boolean isOverflowing(double viewportExtent, double contentExtent) {
        return Double.isFinite(viewportExtent)
            && Double.isFinite(contentExtent)
            && viewportExtent > 0
            && contentExtent > viewportExtent + OVERFLOW_EPSILON;
    }

    static double pixelOffset(double contentExtent, double viewportExtent, double vvalue) {
        double maximum = maximumOffset(contentExtent, viewportExtent);
        if (maximum <= 0) {
            return 0;
        }
        return clamp(vvalue, 0, 1) * maximum;
    }

    static double vvalueForPixelOffset(double contentExtent, double viewportExtent, double pixelOffset) {
        double maximum = maximumOffset(contentExtent, viewportExtent);
        if (maximum <= 0) {
            return 0;
        }
        return clamp(pixelOffset, 0, maximum) / maximum;
    }

    static double adjustPixelOffsetForViewportShift(double currentOffset,
        double beforeViewportY, double afterViewportY) {
        if (!Double.isFinite(currentOffset)
            || !Double.isFinite(beforeViewportY)
            || !Double.isFinite(afterViewportY)) {
            return finiteOrZero(currentOffset);
        }
        return currentOffset + afterViewportY - beforeViewportY;
    }

    private static double maximumOffset(double contentExtent, double viewportExtent) {
        return Math.max(0, finiteOrZero(contentExtent) - finiteOrZero(viewportExtent));
    }

    private static double finiteOrZero(double value) {
        return Double.isFinite(value) ? Math.max(0, value) : 0;
    }

    private static double clamp(double value, double minimum, double maximum) {
        if (!Double.isFinite(value)) {
            return minimum;
        }
        return Math.max(minimum, Math.min(maximum, value));
    }
}
