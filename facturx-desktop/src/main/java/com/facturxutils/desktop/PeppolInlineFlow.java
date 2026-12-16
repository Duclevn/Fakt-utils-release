package com.facturxutils.desktop;

import java.util.ArrayList;
import java.util.List;
import javafx.application.Platform;
import javafx.geometry.Bounds;
import javafx.geometry.Orientation;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.Region;
import javafx.scene.text.Text;

/**
 * One line of the Peppol document-type sheet: a fixed label column, then a run
 * of selectable values that reads like text, then an optional trailing node.
 *
 * <p>Values (each an ordinary read-only {@link TextArea}, optionally led by a
 * "·" separator) and small icon buttons are placed left to right on a shared
 * text baseline with the label and the trailing node, and an item that no
 * longer fits moves to the next line. A value wider than the whole line is
 * wrapped inside its own area, so a long identifier or URL that contains no
 * space never widens the panel. The height depends on the width (the pane
 * reports a horizontal content bias), and the layout measures the text itself
 * instead of reading the text areas' own size, so a resize needs no second
 * pass.
 */
final class PeppolInlineFlow extends Region {
    /** Room beyond the measured text so a value never wraps by a rounding error. */
    private static final double SLACK = 2;
    /** Space between items, in pixels at 100%. */
    private static final double GAP = 4;
    /** Space between the label column, the values and the trailing node, in pixels at 100%. */
    private static final double COLUMN_GAP = 8;
    /** Default width of the label column, in pixels at 100% (5.333em). */
    private static final double LABEL_COLUMN = 64;
    /** Least room a value needs to wrap beside an icon rather than below it, in pixels at 100%. */
    private static final double MIN_BESIDE_ICON = 80;
    /** Space between wrapped lines, in pixels at 100%. */
    private static final double LINE_GAP = 2;
    /** Preferred width cap of the values, in pixels at 100%: the panel decides the real width. */
    private static final double PREF_WIDTH_CAP = 288;

    private final List<Item> items = new ArrayList<>();
    private final Text measure = new Text();
    private double labelColumn = LABEL_COLUMN;
    private Label label;
    private Node trailing;

    PeppolInlineFlow() {
        setMinWidth(0);
        setMaxWidth(Double.MAX_VALUE);
    }

    /** Width of the label column in pixels at 100%; a tab uses one width for all its lines. */
    PeppolInlineFlow labelColumn(double pixels) {
        labelColumn = pixels;
        return this;
    }

    /** The label in the fixed first column. */
    PeppolInlineFlow label(Label value) {
        label = value;
        getChildren().add(value);
        return this;
    }

    /** A node at the right edge of the first line, such as a status badge or a copy button. */
    PeppolInlineFlow trailing(Node value) {
        trailing = value;
        getChildren().add(value);
        return this;
    }

    /** Adds a value; {@code separated} puts a "·" before it. */
    PeppolInlineFlow addValue(TextArea field, boolean separated) {
        Label lead = null;
        if (separated) {
            lead = new Label("·");
            lead.setMinWidth(USE_PREF_SIZE);
            lead.setFocusTraversable(false);
            // The separator is punctuation: assistive technology reads the values.
            lead.setAccessibleRole(AccessibleRole.NODE);
            lead.getStyleClass().add("peppol-inline-lead");
            getChildren().add(lead);
        }
        getChildren().add(field);
        // The style sheet sets the font after the first measurement.
        // A font that arrives while a layout pass is running would have its request dropped, so
        // ask again once the pass is over.
        field.fontProperty().addListener(observable -> {
            requestLayout();
            Platform.runLater(this::requestLayout);
        });
        items.add(new Item(lead, field, null));
        return this;
    }

    /** Adds a small control, centred on the text line. */
    PeppolInlineFlow addIcon(Node icon) {
        getChildren().add(icon);
        items.add(new Item(null, null, icon));
        return this;
    }

    @Override
    public Orientation getContentBias() {
        return Orientation.HORIZONTAL;
    }

    @Override
    protected double computeMinWidth(double height) {
        return 0;
    }

    @Override
    protected double computePrefWidth(double height) {
        double total = 0;
        for (Item item : items) {
            total += (total > 0 ? gap() : 0) + naturalWidth(item);
        }
        double values = Math.min(total, PREF_WIDTH_CAP * DesktopUi.interfaceZoom().get());
        return leadingWidth() + trailingWidth() + values;
    }

    @Override
    protected double computePrefHeight(double width) {
        double available = width < 0 ? computePrefWidth(-1) : width;
        return plan(Math.max(available, 1)).height();
    }

    @Override
    public double getBaselineOffset() {
        double available = getWidth() > 0 ? getWidth() : computePrefWidth(-1);
        return plan(Math.max(available, 1)).firstBaseline();
    }

    @Override
    protected void layoutChildren() {
        for (Slot slot : plan(Math.max(getWidth(), 1)).slots()) {
            if (slot.item.lead() != null) {
                slot.item.lead().setVisible(slot.leadShown);
                if (slot.leadShown) {
                    slot.item.lead().resizeRelocate(slot.x, slot.y + slot.leadDrop,
                        slot.leadWidth - gap(), slot.item.lead().prefHeight(-1));
                }
            }
            Node node = slot.item.field() != null ? slot.item.field() : slot.item.node();
            node.resizeRelocate(slot.x + slot.leadWidth, slot.y + slot.fieldDrop,
                slot.width, slot.fieldHeight);        }
    }

    private Plan plan(double width) {
        double gap = gap();
        double contentX = leadingWidth();
        double limit = Math.max(width - trailingWidth(), contentX + 40);
        List<List<Slot>> lines = new ArrayList<>();
        List<Slot> line = new ArrayList<>();
        if (label != null) {
            line.add(nodeSlot(new Item(null, null, label), 0, labelColumn * zoom(), true));
        }
        if (trailing != null) {
            double trailingWidth = trailing.prefWidth(-1);
            line.add(nodeSlot(new Item(null, null, trailing), Math.max(width - trailingWidth, 0),
                trailingWidth, isAligned(trailing)));
        }
        boolean lineHasValues = false;
        boolean lineHasField = false;
        double x = contentX;
        for (int index = 0; index < items.size(); index++) {
            Item item = items.get(index);
            double natural = naturalWidth(item);
            // A value wider than a whole line that is followed by an icon (a copy
            // button) starts a line, wraps short of the icon, and keeps the icon
            // beside its first line, as the identifier keeps its copy button.
            Item next = index + 1 < items.size() ? items.get(index + 1) : null;
            if (item.field() != null && next != null && next.field() == null) {
                double fullWithoutLead = natural - (item.lead() == null ? 0 : item.lead().prefWidth(-1) + gap);
                if (fullWithoutLead > limit - contentX) {
                    if (lineHasValues) {
                        lines.add(line);
                        line = new ArrayList<>();
                    }
                    double iconWidth = next.node().prefWidth(-1);
                    Slot value = slot(item, contentX, fullWithoutLead,
                        Math.max(limit - contentX - gap - iconWidth, 1), false);
                    line.add(value);
                    line.add(slot(next, limit - iconWidth, iconWidth, -1, false));
                    lines.add(line);
                    line = new ArrayList<>();
                    lineHasValues = false;
                    lineHasField = false;
                    x = contentX;
                    index++;
                    continue;
                }
            }
            // A value that follows only an icon stays beside it and wraps to
            // the room that is left, so an icon never stands alone on a line.
            boolean besideIcon = lineHasValues && !lineHasField && item.field() != null
                && limit - x - gap >= MIN_BESIDE_ICON * zoom();
            double room = besideIcon ? limit - x - gap : limit - contentX;
            boolean tooWide = item.field() != null && natural > room;
            if (lineHasValues && !besideIcon && (tooWide || x + gap + natural > limit)) {
                lines.add(line);
                line = new ArrayList<>();
                lineHasValues = false;
                lineHasField = false;
                x = contentX;
            }
            // A separator at the start of a line would point at nothing.
            boolean dropLead = !lineHasValues && item.lead() != null;
            if (dropLead) {
                natural -= item.lead().prefWidth(-1) + gap;
                tooWide = natural > room;
            }
            if (lineHasValues) {
                x += gap;
            }
            Slot slot = slot(item, x, natural, tooWide ? limit - x : -1, !dropLead);
            line.add(slot);
            lineHasValues = true;
            lineHasField |= item.field() != null;
            x += slot.leadWidth + slot.width;
            if (tooWide) {
                lines.add(line);
                line = new ArrayList<>();
                lineHasValues = false;
                lineHasField = false;
                x = contentX;
            }
        }
        if (!line.isEmpty()) {
            lines.add(line);
        }

        List<Slot> slots = new ArrayList<>();
        double y = 0;
        double firstBaseline = 0;
        for (int index = 0; index < lines.size(); index++) {
            List<Slot> current = lines.get(index);
            double baseline = 0;
            for (Slot slot : current) {
                if (slot.isText()) {
                    baseline = Math.max(baseline, slot.ascent);
                }
            }
            // Icons and buttons are centred on the first text line, not on a
            // value that wraps to several.
            double textHeight = 0;
            for (Slot slot : current) {
                textHeight = Math.max(textHeight,
                    slot.isText() ? baseline - slot.ascent + slot.firstLineHeight() : slot.height());
            }
            double lowest = 0;
            for (Slot slot : current) {
                slot.y = slot.isText() ? baseline - slot.ascent : (textHeight - slot.height()) / 2;
                lowest = Math.min(lowest, slot.y);
            }
            // An icon taller than the text rises above it: shift the line down.
            double lineHeight = 0;
            for (Slot slot : current) {
                slot.y += y - lowest;
                lineHeight = Math.max(lineHeight, slot.y - y + slot.height());
                slots.add(slot);
            }
            if (index == 0) {
                firstBaseline = baseline - lowest;
            }
            y += lineHeight + (index < lines.size() - 1 ? LINE_GAP * zoom() : 0);
        }
        return new Plan(slots, y, firstBaseline);
    }

    /** Measures a label or a trailing node; {@code aligned} when it has a text baseline to share. */
    private Slot nodeSlot(Item item, double x, double width, boolean aligned) {
        Slot slot = new Slot(item, x);
        slot.width = width;
        slot.fieldHeight = item.node().prefHeight(width);
        slot.lineHeight = slot.fieldHeight;
        slot.ascent = aligned ? item.node().getBaselineOffset() : Double.NaN;
        return slot;
    }

    /** Measures one item; {@code wrapWidth} is the width to wrap the value to, or -1 for a single line. */
    private Slot slot(Item item, double x, double natural, double wrapWidth, boolean showLead) {
        Slot slot = new Slot(item, x);
        if (item.field() == null) {
            slot.width = item.node().prefWidth(-1);
            slot.fieldHeight = item.node().prefHeight(-1);
            slot.lineHeight = slot.fieldHeight;
            slot.ascent = Double.NaN;
            return slot;
        }
        slot.leadShown = item.lead() != null && showLead;
        slot.leadWidth = slot.leadShown ? item.lead().prefWidth(-1) + gap() : 0;
        slot.width = wrapWidth < 0 ? natural - slot.leadWidth : Math.max(wrapWidth - slot.leadWidth, 1);
        TextArea field = item.field();
        text(field);
        // The text sits inside the area's border and padding: measure the room the
        // area really leaves it, and place the baseline below its top inset.
        double insetsTop = field.snappedTopInset();
        double insetsBottom = field.snappedBottomInset();
        double insetsWidth = field.snappedLeftInset() + field.snappedRightInset();
        measure.setWrappingWidth(wrapWidth < 0 ? 0 : Math.max(slot.width - insetsWidth - SLACK, 1));
        Bounds bounds = measure.getLayoutBounds();
        slot.fieldHeight = insetsTop + Math.ceil(bounds.getHeight()) + insetsBottom + SLACK;
        // The text origin is its baseline, so the top of the bounds is the
        // ascent. getBaselineOffset() can lag behind a font change.
        double fieldAscent = insetsTop - bounds.getMinY();        measure.setWrappingWidth(0);
        measure.setText("Xg");
        slot.lineHeight = insetsTop + Math.ceil(measure.getLayoutBounds().getHeight()) + insetsBottom;
        double leadAscent = slot.leadShown ? item.lead().getBaselineOffset() : 0;
        slot.ascent = Math.max(fieldAscent, leadAscent);
        slot.fieldDrop = slot.ascent - fieldAscent;
        slot.leadDrop = slot.ascent - leadAscent;
        return slot;
    }

    private double naturalWidth(Item item) {
        if (item.field() == null) {
            return item.node().prefWidth(-1);
        }
        text(item.field());
        measure.setWrappingWidth(0);
        double lead = item.lead() == null ? 0 : item.lead().prefWidth(-1) + gap();
        TextArea field = item.field();
        return lead + Math.ceil(measure.getLayoutBounds().getWidth())
            + field.snappedLeftInset() + field.snappedRightInset() + SLACK;
    }

    private void text(TextArea field) {
        // Measure with the font the style sheet gives the value (the mono identifiers), not the
        // default one a new field has before its first CSS pass.
        if (field.getScene() != null) {
            field.applyCss();
        }
        measure.setText(field.getText());
        measure.setFont(field.getFont());
    }

    /** Width of the label column and the space after it. */
    private double leadingWidth() {
        return label == null ? 0 : (labelColumn + COLUMN_GAP) * zoom();
    }

    /** Width of the trailing node and the space before it. */
    private double trailingWidth() {
        return trailing == null ? 0 : trailing.prefWidth(-1) + COLUMN_GAP * zoom();
    }

    /** Labels have a text baseline; a button does not and is centred instead. */
    private static boolean isAligned(Node node) {
        return node instanceof Label;
    }

    private static double zoom() {
        return DesktopUi.interfaceZoom().get();
    }

    private static double gap() {
        return GAP * zoom();
    }

    private record Item(Label lead, TextArea field, Node node) {
    }

    /** Where and how large one item is; positions are in the flow's own coordinates. */
    private static final class Slot {
        final Item item;
        final double x;
        double y;
        /** Width of the text area or node, without the separator. */
        double width;
        double fieldHeight;
        /** Height of the first text line alone, for centring icons on it. */
        double lineHeight;
        double leadWidth;
        boolean leadShown;
        /** Distance from the slot's top to the text baseline; NaN for a node that is centred. */
        double ascent;
        double fieldDrop;
        double leadDrop;

        Slot(Item item, double x) {
            this.item = item;
            this.x = x;
        }

        boolean isText() {
            return !Double.isNaN(ascent);
        }

        /** The slot's own extent: the taller of the field and its separator. */
        double height() {
            double lead = leadShown ? leadDrop + item.lead().prefHeight(-1) : 0;
            return Math.max(fieldDrop + fieldHeight, lead);
        }

        /** The slot's extent down to the end of its first text line. */
        double firstLineHeight() {
            double lead = leadShown ? leadDrop + item.lead().prefHeight(-1) : 0;
            return Math.max(fieldDrop + Math.min(lineHeight, fieldHeight), lead);
        }
    }

    private record Plan(List<Slot> slots, double height, double firstBaseline) {
    }
}
