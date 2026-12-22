package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;

/**
 * A toolbar with staged overflow. A fixed group sits at the left (the Document card's tabs);
 * the group at the right comes in stages, from every control down to a single "⋯" button, and
 * the toolbar shows the first stage that fits beside the left group. What a stage leaves out is
 * in the "⋯" menu, and an optional persistent control wraps after the last fold.
 *
 * <p>The stage is chosen from the controls' preferred widths, not from what a layout pass
 * happened to give them, so at a fractional interface scale, where each child snaps to the pixel
 * grid, the choice does not flip back and forth.
 *
 * <p>All methods run on the JavaFX application thread.
 */
final class FoldingToolbar extends Pane {
    private static final double GAP = 12;

    /** One stage of the right group: the nodes shown, and the items the "⋯" menu then holds. */
    record Stage(List<Node> visible, List<MenuItem> menu) {
        Stage {
            visible = List.copyOf(visible);
            menu = List.copyOf(menu);
        }
    }

    private final Region left;
    private final Region persistent;
    private final double gap;
    private final HBox right = new HBox(4);
    private List<Node> controls = List.of();
    private MenuButton more;
    private List<Stage> stages = List.of();
    private int applied = -1;

    FoldingToolbar(Region left) {
        this(left, null, GAP);
    }

    FoldingToolbar(Region left, Region persistent, double gap) {
        this.left = left;
        this.persistent = persistent;
        this.gap = gap;
        right.setAlignment(Pos.CENTER_RIGHT);
        right.setMinWidth(0);
        getChildren().setAll(left, right);
        if (persistent != null) {
            getChildren().add(persistent);
        }
    }

    /**
     * The right group: {@code controls} in display order (every node any stage shows), the
     * "⋯" button among them, and the stages from most to least. An empty list clears the group.
     */
    void setStages(List<Node> controls, MenuButton more, List<Stage> stages) {
        this.controls = List.copyOf(controls);
        this.more = more;
        this.stages = List.copyOf(stages);
        applied = -1;
        right.getChildren().setAll(this.controls);
        requestLayout();
    }

    /** The stage in use: 0 shows everything, higher numbers fold more into the menu. */
    int stage() {
        return Math.max(applied, 0);
    }

    private double stageWidth(Stage stage) {
        double width = 0;
        int count = 0;
        for (Node node : controls) {
            if (stage.visible().contains(node)) {
                width += snapSizeX(node.prefWidth(-1));
                count++;
            }
        }
        if (count > 1) {
            width += snapSizeX(right.getSpacing()) * (count - 1);
        }
        // One spare pixel: a row sized to the exact sum can lose its last child after snapping.
        return count == 0 ? 0 : snapSizeX(width) + 2;
    }

    private boolean hasPersistent() {
        return persistent != null && persistent.isManaged();
    }

    private double minimumFor(Stage stage) {
        return left.prefWidth(-1) + gap + stageWidth(stage)
            + (hasPersistent() ? gap + persistent.minWidth(-1) : 0);
    }

    private int stageFor(double inner) {
        // Keep the actions (and the adjacent arrow) anchored as the selected name changes.
        for (int index = 0; index < stages.size(); index++) {
            if (minimumFor(stages.get(index)) <= inner) {
                return index;
            }
        }
        return stages.size() - 1;
    }

    private double spaceBeforeActions(double inner, int stage) {
        if (stage < 0) {
            return Math.max(0, inner);
        }
        return Math.max(0, inner - gap - stageWidth(stages.get(stage)));
    }

    private boolean wraps(double available) {
        return hasPersistent() && left.prefWidth(-1) + gap + persistent.prefWidth(-1) > available;
    }

    private void apply(int index) {
        if (index == applied || stages.isEmpty()) {
            return;
        }
        applied = index;
        Stage stage = stages.get(index);
        Set<Node> shown = new LinkedHashSet<>(stage.visible());
        for (Node node : controls) {
            boolean visible = shown.contains(node);
            if (node.isManaged() != visible) {
                node.setManaged(visible);
            }
            if (node.isVisible() != visible) {
                node.setVisible(visible);
            }
        }
        if (more != null) {
            more.getItems().setAll(stage.menu());
        }
    }

    /** The "⋯" button: the three dots alone, no arrow, as a quiet toolbar button. */
    static MenuButton moreButton(String accessibleText, String tooltip) {
        javafx.scene.shape.SVGPath dots = new javafx.scene.shape.SVGPath();
        dots.setContent("M2 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z M8 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z"
            + " M14 6a2 2 0 1 0 4 0a2 2 0 1 0 -4 0z");
        dots.getStyleClass().add("document-more-glyph");
        MenuButton more = new MenuButton(null, dots);
        more.setAccessibleText(accessibleText);
        more.setTooltip(new javafx.scene.control.Tooltip(tooltip));
        more.getStyleClass().addAll(DesktopUi.QUIET_BUTTON, "document-more");
        return more;
    }

    /**
     * The menu of a stage: the items its controls no longer show, then a separator and the items
     * the menu always holds, when there are both.
     */
    static List<MenuItem> menu(List<MenuItem> folded, List<MenuItem> permanent) {
        List<MenuItem> items = new ArrayList<>(folded);
        if (!folded.isEmpty() && !permanent.isEmpty()) {
            items.add(new SeparatorMenuItem());
        }
        items.addAll(permanent);
        return items;
    }

    @Override
    protected double computePrefWidth(double height) {
        double rightWidth = stages.isEmpty() ? 0 : stageWidth(stages.get(0));
        return snappedLeftInset() + left.prefWidth(-1) + (hasPersistent() ? gap + persistent.prefWidth(-1) : 0)
            + (rightWidth > 0 ? gap + rightWidth : 0)
            + snappedRightInset();
    }

    @Override
    protected double computeMinWidth(double height) {
        return snappedLeftInset() + left.minWidth(-1) + snappedRightInset();
    }

    @Override
    public Orientation getContentBias() {
        return persistent == null ? null : Orientation.HORIZONTAL;
    }

    @Override
    protected double computePrefHeight(double width) {
        double rightHeight = 0;
        for (Node node : controls) {
            rightHeight = Math.max(rightHeight, node.prefHeight(-1));
        }
        double height = Math.max(left.prefHeight(-1), rightHeight);
        if (hasPersistent()) {
            double inner = width - snappedLeftInset() - snappedRightInset();
            double available = spaceBeforeActions(inner, stageFor(inner));
            height = width >= 0 && wraps(available)
                ? height + gap + persistent.prefHeight(Math.min(available, persistent.prefWidth(-1)))
                : Math.max(height, persistent.prefHeight(-1));
        }
        return snappedTopInset() + height + snappedBottomInset();
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected void layoutChildren() {
        double x = snappedLeftInset();
        double y = snappedTopInset();
        double inner = getWidth() - x - snappedRightInset();
        if (!stages.isEmpty()) {
            apply(stageFor(inner));
        }
        double rightWidth = stages.isEmpty() ? 0 : Math.min(stageWidth(stages.get(Math.max(applied, 0))), inner);
        double remaining = Math.max(0, inner - (rightWidth > 0 ? gap + rightWidth : 0));
        double rowHeight = getHeight() - y - snappedBottomInset();
        if (hasPersistent()) {
            boolean below = wraps(remaining);
            double width = Math.min(persistent.prefWidth(-1), remaining);
            double height = persistent.prefHeight(width);
            if (below) {
                rowHeight -= gap + height;
                persistent.resizeRelocate(x + remaining - width, y + rowHeight + gap, width, height);
            } else {
                remaining -= width + gap;
                persistent.resizeRelocate(x + remaining + gap, y + (rowHeight - height) / 2, width, height);
            }
        }
        double leftWidth = persistent == null ? Math.min(left.prefWidth(-1), remaining) : remaining;
        double leftHeight = Math.min(left.prefHeight(leftWidth), rowHeight);
        left.resizeRelocate(x, y + (rowHeight - leftHeight) / 2, leftWidth, leftHeight);
        double rightHeight = Math.min(right.prefHeight(rightWidth), rowHeight);
        right.resizeRelocate(x + inner - rightWidth, y + (rowHeight - rightHeight) / 2, rightWidth, rightHeight);
    }
}
