package com.facturxutils.desktop;

import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

/**
 * A toolbar row with two ends: a fixed group at the left (the Document card's view
 * modes) and a wrapping group at the right (paging, zoom and Save PDF as). When
 * both fit, they share one row, the right group flush with the right edge. When
 * they do not, which happens in a narrow window or at a large interface zoom, the
 * right group drops to a second row, still right-aligned, and wraps there instead
 * of being clipped.
 *
 * <p>All methods run on the JavaFX application thread.
 */
final class TwoEndsToolbar extends Pane {
    private static final double GAP = 12;
    private static final double ROW_GAP = 4;

    private final Region left;
    private final FlowPane right;

    TwoEndsToolbar(Region left, FlowPane right) {
        this.left = left;
        this.right = right;
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setRowValignment(VPos.CENTER);
        right.setMinWidth(0);
        getChildren().setAll(left, right);
    }

    /** The width the right group needs to lay all its managed children on one row. */
    private double rightNaturalWidth() {
        double width = 0;
        int count = 0;
        for (Node child : right.getChildren()) {
            if (child.isManaged()) {
                width += snapSizeX(child.prefWidth(-1));
                count++;
            }
        }
        if (count > 1) {
            width += snapSizeX(right.getHgap()) * (count - 1);
        }
        // One spare pixel: a flow pane sized to the exact sum wraps its last child after snapping.
        return snapSizeX(width + right.getInsets().getLeft() + right.getInsets().getRight()) + 2;
    }

    private boolean fitsOnOneRow(double width) {
        return left.prefWidth(-1) + GAP + rightNaturalWidth() <= width;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefWidth(double height) {
        return snappedLeftInset() + left.prefWidth(-1) + GAP + rightNaturalWidth() + snappedRightInset();
    }

    @Override
    protected double computeMinWidth(double height) {
        return snappedLeftInset() + left.minWidth(-1) + snappedRightInset();
    }

    /**
     * The toolbar never shrinks below its rows: a Pane's default minimum is its
     * padding alone, so a tall document below it would squeeze the controls away.
     */
    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        double inner = width < 0 ? -1 : width - snappedLeftInset() - snappedRightInset();
        double top = snappedTopInset();
        double bottom = snappedBottomInset();
        if (inner < 0 || fitsOnOneRow(inner)) {
            return top + Math.max(left.prefHeight(-1), right.prefHeight(rightNaturalWidth())) + bottom;
        }
        double rightWidth = Math.min(rightNaturalWidth(), inner);
        return top + left.prefHeight(-1) + ROW_GAP + right.prefHeight(rightWidth) + bottom;
    }

    @Override
    protected void layoutChildren() {
        double x = snappedLeftInset();
        double y = snappedTopInset();
        double inner = getWidth() - x - snappedRightInset();
        double leftWidth = Math.min(left.prefWidth(-1), inner);
        double leftHeight = left.prefHeight(leftWidth);
        if (fitsOnOneRow(inner)) {
            double rightWidth = rightNaturalWidth();
            double rightHeight = right.prefHeight(rightWidth);
            double rowHeight = Math.max(leftHeight, rightHeight);
            left.resizeRelocate(x, y + (rowHeight - leftHeight) / 2, leftWidth, leftHeight);
            right.resizeRelocate(x + inner - rightWidth, y + (rowHeight - rightHeight) / 2,
                rightWidth, rightHeight);
            return;
        }
        double rightWidth = Math.min(rightNaturalWidth(), inner);
        left.resizeRelocate(x, y, leftWidth, leftHeight);
        right.resizeRelocate(x + inner - rightWidth, y + leftHeight + ROW_GAP,
            rightWidth, right.prefHeight(rightWidth));
    }
}
