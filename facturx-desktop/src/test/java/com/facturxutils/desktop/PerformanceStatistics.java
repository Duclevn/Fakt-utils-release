package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Small deterministic percentile helper shared by performance-contract tests. */
final class PerformanceStatistics {
    private PerformanceStatistics() {
    }

    static double percentile(List<Double> values, double percentile) {
        if (values == null || values.isEmpty() || !Double.isFinite(percentile)
            || percentile < 0 || percentile > 1) {
            throw new IllegalArgumentException("A non-empty percentile input is required.");
        }
        List<Double> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int rank = Math.max(1, (int)Math.ceil(percentile * sorted.size()));
        return sorted.get(rank - 1);
    }

    static double median(List<Double> values) {
        return percentile(values, 0.5);
    }

    static double p95(List<Double> values) {
        return percentile(values, 0.95);
    }

    static double maximum(List<Double> values) {
        return percentile(values, 1.0);
    }
}
