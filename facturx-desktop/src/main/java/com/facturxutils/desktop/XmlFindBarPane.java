package com.facturxutils.desktop;

import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.TextField;
import javafx.scene.layout.Pane;

/**
 * The find bar's layout: the query field, the match count, Previous, Next and
 * Close (and the field's label, when it is shown), with the arrow that opens the Replace row to
 * the left of the field. The Replace row repeats the field's left edge and width, with Replace and
 * Replace all where the count and the buttons are. It is one compact group at
 * the right edge, under the toolbar's Find button and at most
 * {@value #GROUP_MAX_EMS} characters wide, while the field keeps at least
 * {@value #FIELD_MIN_EMS} characters' width beside every control at its
 * natural width. The field takes the slack, so the buttons never move when the
 * count appears. Narrower (a small window or a large interface zoom), the
 * buttons and the count move to a second row instead of being cut to "…",
 * and the field takes the whole first row.
 */
final class XmlFindBarPane extends Pane {
    static final double FIELD_MIN_EMS = 12;
    static final double GROUP_MAX_EMS = 40;
    private static final double GAP = 8;
    private static final double ROW_GAP = 6;

    private final Node label;
    private final Node toggle;
    private final TextField field;
    private final Node previous;
    private final Node next;
    private final Node close;
    private final Node status;
    private final TextField replaceField;
    private final Node replaceLabel;
    private final Node replace;
    private final Node replaceAll;

    XmlFindBarPane(Node label, Node toggle, TextField field, Node previous, Node next, Node close, Node status,
        Node replaceLabel, TextField replaceField, Node replace, Node replaceAll) {
        this.label = label;
        this.toggle = toggle;
        this.field = field;
        this.replaceLabel = replaceLabel;
        this.replaceField = replaceField;
        this.replace = replace;
        this.replaceAll = replaceAll;
        this.previous = previous;
        this.next = next;
        this.close = close;
        this.status = status;
        getChildren().addAll(label, toggle, field, previous, next, close, status,
            replaceLabel, replaceField, replace, replaceAll);
    }

    /** Whether everything fits on one row at the given inner width; an empty count takes no width. */
    static boolean oneRow(double available, double label, double fieldMin, double previous, double next,
        double close, double status) {
        return oneRow(available, label, fieldMin, previous, next, close, status, 0);
    }

    /**
     * Like the other overload, with the width of the Replace and Replace all buttons (0 while the Replace row is
     * closed). They sit under the count and the buttons, so the wider of the two groups sets the room taken.
     */
    static boolean oneRow(double available, double label, double fieldMin, double previous, double next,
        double close, double status, double replaceButtons) {
        double actions = previous + next + close + 2 * GAP + (status > 0 ? status + GAP : 0);
        return (label > 0 ? label + GAP : 0) + fieldMin + GAP + Math.max(actions, replaceButtons) <= available;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        Insets insets = getInsets();
        double queryRow = leadingWidth() + fieldMin();
        double actionRow = Math.max(actionsWidth(), replaceButtonsWidth());
        return insets.getLeft() + Math.max(queryRow, actionRow) + insets.getRight();
    }

    @Override
    protected double computePrefWidth(double height) {
        Insets insets = getInsets();
        return insets.getLeft() + leadingWidth() + snapSizeX(field.prefWidth(-1)) + GAP
            + Math.max(actionsWidth(), replaceButtonsWidth()) + insets.getRight();
    }

    /** The compact group and the card's padding: a floating bar never stretches across a wide editor. */
    @Override
    protected double computeMaxWidth(double height) {
        Insets insets = getInsets();
        return insets.getLeft() + groupMax() + insets.getRight();
    }

    @Override
    protected double computeMinHeight(double width) {
        return computePrefHeight(width);
    }

    @Override
    protected double computePrefHeight(double width) {
        Insets insets = getInsets();
        boolean oneRow = oneRowFor(width < 0 ? computePrefWidth(-1) : width);
        double rowsHeight = oneRow
            ? Math.max(queryHeight(), actionsHeight())
            : queryHeight() + ROW_GAP + actionsHeight();
        if (replaceRowShown()) {
            rowsHeight += ROW_GAP + (oneRow
                ? Math.max(replaceFieldHeight(), replaceButtonsHeight())
                : replaceFieldHeight() + ROW_GAP + replaceButtonsHeight());
        }
        return insets.getTop() + rowsHeight + insets.getBottom();
    }

    @Override
    protected void layoutChildren() {
        Insets insets = getInsets();
        double left = insets.getLeft();
        double right = getWidth() - insets.getRight();
        double top = insets.getTop();
        boolean oneRow = oneRowFor(getWidth());

        double firstRowHeight = oneRow ? Math.max(queryHeight(), actionsHeight()) : queryHeight();
        double groupLeft = oneRow ? Math.max(left, right - groupMax()) : left;
        double fieldX = groupLeft;
        if (toggle.isManaged()) {
            fieldX = place(toggle, fieldX, top, width(toggle), firstRowHeight);
        }
        if (label.isManaged()) {
            fieldX = place(label, fieldX, top, width(label), firstRowHeight);
        }
        double sideWidth = Math.max(actionsWidth(), replaceButtonsWidth());
        double fieldEnd = oneRow ? right - sideWidth - GAP : right;
        double fieldWidth = Math.max(fieldMin(), fieldEnd - fieldX);
        place(field, fieldX, top, fieldWidth, firstRowHeight);

        double actionsTop = oneRow ? top : top + firstRowHeight + ROW_GAP;
        double actionsHeight = oneRow ? firstRowHeight : actionsHeight();
        double x = oneRow ? fieldEnd + GAP : left;
        for (Node node : new Node[] {status, previous, next, close}) {
            if (node.isManaged()) {
                x = place(node, x, actionsTop, width(node), actionsHeight);
            }
        }

        if (replaceRowShown()) {
            double replaceTop = actionsTop + actionsHeight + ROW_GAP;
            double replaceRowHeight = oneRow ? Math.max(replaceFieldHeight(), replaceButtonsHeight())
                : replaceFieldHeight();
            if (replaceLabel.isManaged()) {
                place(replaceLabel, fieldX, replaceTop, width(replaceLabel), replaceRowHeight);
            }
            place(replaceField, fieldX, replaceTop, fieldWidth, replaceRowHeight);
            double buttonsTop = oneRow ? replaceTop : replaceTop + replaceRowHeight + ROW_GAP;
            double buttonsHeight = oneRow ? replaceRowHeight : replaceButtonsHeight();
            double buttonX = oneRow ? fieldEnd + GAP : left;
            for (Node node : new Node[] {replace, replaceAll}) {
                buttonX = place(node, buttonX, buttonsTop, width(node), buttonsHeight);
            }
        }
    }

    private boolean oneRowFor(double width) {
        Insets insets = getInsets();
        return oneRow(width - insets.getLeft() - insets.getRight(),
            leading(), fieldMin(), width(previous), width(next), width(close), width(status), replaceButtonsWidth());
    }

    private boolean replaceRowShown() {
        return replaceField.isManaged();
    }

    /** The arrow and the field's label (hidden in the app), side by side; 0 when neither is shown. */
    private double leading() {
        double arrow = width(toggle);
        double text = width(label);
        return arrow > 0 && text > 0 ? arrow + GAP + text : arrow + text;
    }

    /** {@link #leading()} and the gap after it. */
    private double leadingWidth() {
        double leading = leading();
        return leading > 0 ? leading + GAP : 0;
    }

    private double replaceButtonsWidth() {
        return replaceRowShown() ? width(replace) + width(replaceAll) + GAP : 0;
    }

    private double replaceFieldHeight() {
        return Math.max(height(replaceLabel), height(replaceField));
    }

    private double replaceButtonsHeight() {
        return Math.max(height(replace), height(replaceAll));
    }

    /** The field's smallest useful width, in characters of its own font so it follows the interface zoom. */
    private double fieldMin() {
        return snapSizeX(field.getFont().getSize() * FIELD_MIN_EMS);
    }

    /** The widest the one-row group gets, in characters of the field's font so it follows the interface zoom. */
    private double groupMax() {
        return snapSizeX(field.getFont().getSize() * GROUP_MAX_EMS);
    }

    private double actionsWidth() {
        double statusWidth = width(status);
        return width(previous) + width(next) + width(close) + 2 * GAP + (statusWidth > 0 ? statusWidth + GAP : 0);
    }

    private double queryHeight() {
        return Math.max(Math.max(height(label), height(toggle)), height(field));
    }

    private double actionsHeight() {
        return Math.max(Math.max(height(previous), height(next)), Math.max(height(close), height(status)));
    }

    /** Lays a control out at the given width, centred in the row; returns where the next one starts. */
    private double place(Node node, double x, double rowTop, double width, double rowHeight) {
        layoutInArea(node, x, rowTop, width, rowHeight, 0, Insets.EMPTY, true, false, HPos.LEFT, VPos.CENTER);
        return x + width + GAP;
    }

    /** A control's natural width, never below its minimum: the count keeps its place while it is empty. */
    private double width(Node node) {
        return node.isManaged() ? snapSizeX(Math.max(node.prefWidth(-1), node.minWidth(-1))) : 0;
    }

    private double height(Node node) {
        return node.isManaged() ? snapSizeY(node.prefHeight(-1)) : 0;
    }
}
