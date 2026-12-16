package com.facturxutils.desktop;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.BoundingBox;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.TextInputControl;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.shape.Polyline;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.StrokeLineCap;
import org.fxmisc.richtext.CodeArea;

/**
 * A layer over the XML editor that holds the finding card and the mark on the finding's line: a
 * light red band and a dotted red underline. It sits beside the editor, not in it, so the card is
 * never part of the document text, the undo history, Save or Copy XML, and the keys and clicks on
 * the card never reach the editor. The card hangs right under the line (under the ghost line for a
 * missing element) and follows the editor's scrolling, also when its line has gone out at the top, so
 * that a card taller than the editor can be read to its end. All methods run on the JavaFX application
 * thread.
 *
 * <p>The card is drawn over the lines under it instead of making room for them: a card whose height
 * changes (a longer message, the expanded technical details) cannot live in a paragraph box of the
 * virtualised editor without taking its keys and focus with it. The one room it makes is under the last
 * line: the editor scrolls no further than its text, so a card near the end would stay cut off. That
 * line's box gets a transparent border as tall as what is missing, for as long as the card shows.
 */
final class FindingCardOverlay extends Pane {
    private static final double CARD_LEFT = 56;
    private static final double CARD_MAX_WIDTH = 700;
    private static final double CARD_RIGHT_MARGIN = 18;
    private static final double GAP = 8;
    private static final double NOTCH = 12;
    /** The dotted underline: a dot this wide every pitch, at 100 % zoom. */
    static final double DOT_SIZE = 1.8;
    static final double DOT_PITCH = 4.5;
    /** The free space kept under a card that was brought into view. */
    private static final double BOTTOM_MARGIN = 8;
    /** Bringing a card into view can take a few rounds: the room under the last line exists only once it shows. */
    private static final int REVEAL_ROUNDS = 5;

    private final CodeArea editor;
    private final Region band = new Region();
    private final Polyline dots = new Polyline();
    private final Region notch = new Region();
    private final Rectangle clip = new Rectangle();
    private Region card;
    private int anchorParagraph = -1;
    private int markedParagraph = -1;
    private int markFrom = -1;
    private int markTo = -1;
    private boolean warning;
    private int reveal;
    /** The last line's box while it carries the room under the text, and how much it was given. */
    private Region roomBox;
    private double room;
    private Runnable onClose = () -> { };
    private Runnable onCopy = () -> { };
    private static final KeyCodeCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);

    FindingCardOverlay(CodeArea editor) {
        this.editor = editor;
        setPickOnBounds(false);
        clip.widthProperty().bind(widthProperty());
        clip.heightProperty().bind(heightProperty());
        setClip(clip);
        band.getStyleClass().add("finding-line-band");
        dots.getStyleClass().add("finding-line-dots");
        dots.setStrokeLineCap(StrokeLineCap.ROUND);
        notch.getStyleClass().add("finding-notch");
        for (Node node : List.of(band, dots, notch)) {
            node.setManaged(false);
            node.setMouseTransparent(true);
            node.setVisible(false);
        }
        getChildren().addAll(band, dots, notch);
        InvalidationListener relayout = observable -> {
            if (card != null) {
                requestLayout();
            }
        };
        editor.estimatedScrollYProperty().addListener(relayout);
        editor.totalHeightEstimateProperty().addListener(relayout);
        editor.widthProperty().addListener(relayout);
        editor.heightProperty().addListener(relayout);
        editor.getVisibleParagraphs().addListener(relayout);
    }

    /** What runs when Esc is pressed in the card; the app closes the card and returns focus to the table. */
    void setOnClose(Runnable action) {
        onClose = action == null ? () -> { } : action;
    }

    /** What runs when Ctrl+C is pressed in the card; the app copies the finding on show. */
    void setOnCopy(Runnable action) {
        onCopy = action == null ? () -> { } : action;
    }

    boolean isShowing() {
        return card != null;
    }

    /** The paragraph (0-based) the card hangs under, or -1 while there is no card. */
    int anchorParagraph() {
        return card == null ? -1 : anchorParagraph;
    }

    /** Whether the finding's element is collapsed, or inside one that is. */
    boolean isHiddenBy(XmlFolding folding) {
        if (card == null) {
            return false;
        }
        // A missing element goes after the anchor's line, so it hides with the line below.
        return markedParagraph < 0 ? folding.isHidden(anchorParagraph + 1)
            : folding.isHidden(markedParagraph) || folding.isCollapsed(markedParagraph);
    }

    /**
     * Shows {@code content} under paragraph {@code anchor}, marking paragraph {@code marked} (or none
     * when it is -1, as for a missing element, whose ghost line already marks the place).
     */
    void show(Region content, int anchor, int marked, boolean isWarning) {
        show(content, anchor, marked, -1, -1, isWarning);
    }

    /**
     * As {@link #show(Region, int, int, boolean)}, underlining only the characters from {@code from} to
     * {@code to} (absolute offsets in the editor, for a faulty attribute) instead of the whole line.
     */
    void show(Region content, int anchor, int marked, int from, int to, boolean isWarning) {
        replaceCard(content);
        anchorParagraph = anchor;
        markedParagraph = marked;
        markFrom = to > from ? from : -1;
        markTo = to > from ? to : -1;
        warning = isWarning;
        reveal = REVEAL_ROUNDS;
        band.getStyleClass().removeAll("finding-line-warning");
        dots.getStyleClass().removeAll("finding-line-warning");
        notch.getStyleClass().removeAll("finding-notch-warning", "finding-notch-error");
        notch.getStyleClass().add(isWarning ? "finding-notch-warning" : "finding-notch-error");
        if (isWarning) {
            band.getStyleClass().add("finding-line-warning");
            dots.getStyleClass().add("finding-line-warning");
        }
        requestLayout();
    }

    /** The card changed height (Technical details opened): lay out again and keep it fully in view. */
    void relayoutAndReveal() {
        reveal = REVEAL_ROUNDS;
        requestLayout();
    }

    /** Swaps the card's content in place (the same finding refreshed), keeping the line and the scroll. */
    void replaceContent(Region content) {
        if (card != null) {
            replaceCard(content);
            requestLayout();
        }
    }

    void hide() {
        if (card == null) {
            return;
        }
        getChildren().remove(card);
        card = null;
        anchorParagraph = -1;
        markedParagraph = -1;
        reveal = 0;
        giveRoom(null, 0);
        for (Node node : List.of(band, dots, notch)) {
            node.setVisible(false);
        }
    }

    /** Moves keyboard focus into the card, onto its first button. */
    boolean focusCard() {
        if (card == null) {
            return false;
        }
        for (Node node : card.lookupAll(".button")) {
            if (node instanceof Button button && button.isVisible() && !button.isDisabled()) {
                button.requestFocus();
                return true;
            }
        }
        return false;
    }

    /** Whether keyboard focus is inside the card. */
    boolean hasFocus() {
        Node owner = getScene() == null ? null : getScene().getFocusOwner();
        return card != null && DesktopUi.isInside(owner, card);
    }

    private void replaceCard(Region content) {
        if (card != null) {
            getChildren().remove(card);
        }
        card = content;
        card.setManaged(false);
        // Esc closes the card and Ctrl+C copies its finding. Every other key goes on to the window, so its
        // accelerators (Ctrl+S, Ctrl+O, F8 and the rest) work while focus is in the card; the editor
        // never sees them because focus is not in the editor.
        card.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE) {
                onClose.run();
                event.consume();
            } else if (COPY.match(event) && !(getScene() != null
                && getScene().getFocusOwner() instanceof TextInputControl)) {
                onCopy.run();
                event.consume();
            }
        });
        card.addEventHandler(MouseEvent.ANY, MouseEvent::consume);
        // The card sits over the editor, so the wheel over it scrolls the editor underneath; the card has
        // no scrollable part of its own.
        WheelGlide.scrollUnder(card, editor);
        card.addEventHandler(ScrollEvent.SCROLL, event -> {
            if (event.getDeltaY() != 0) {
                editor.scrollYBy(-event.getDeltaY());
            }
            event.consume();
        });
        card.heightProperty().addListener(observable -> {
            reveal = REVEAL_ROUNDS;
            requestLayout();
        });
        getChildren().add(card);
    }

    private double zoom() {
        return DesktopUi.interfaceZoom().get();
    }

    @Override
    protected void layoutChildren() {
        if (card == null) {
            return;
        }
        Bounds anchor = anchorBounds(anchorParagraph);
        if (anchor == null) {
            anchor = anchorAboveTheView();
        }
        if (anchor == null) {
            card.setVisible(false);
            band.setVisible(false);
            dots.setVisible(false);
            notch.setVisible(false);
            return;
        }
        double z = zoom();
        double bottom = anchor.getMaxY();
        double x = CARD_LEFT * z;
        double width = Math.max(240 * z, Math.min(CARD_MAX_WIDTH * z, getWidth() - x - CARD_RIGHT_MARGIN * z));
        double top = bottom + GAP * z;
        card.setVisible(true);
        card.resizeRelocate(x, top, width, card.prefHeight(width));
        notch.setVisible(true);
        double side = NOTCH * z;
        notch.resizeRelocate(x + 16 * z, top - side / 2 - 1, side, side);
        notch.setRotate(45);
        layoutMark(z);
        double cardBottom = top + card.getHeight() + BOTTOM_MARGIN * z;
        boolean roomChanged = makeRoomUnderTheEnd(cardBottom);
        if (reveal > 0) {
            reveal--;
            // The editor ends above its horizontal scroll bar. Never push the finding's own line out of its top.
            double view = Math.min(getHeight(), editor.getHeight());
            double shift = Math.min(cardBottom - view, anchor.getMinY() - 4 * z);
            if (shift > 0.5 || roomChanged) {
                Platform.runLater(() -> {
                    if (card != null) {
                        WheelGlide.stop(editor);
                        editor.scrollYBy(Math.max(0, shift));
                        requestLayout();
                    }
                });
            } else {
                reveal = 0;
            }
        }
    }

    /**
     * Gives the last line the room a card that ends at {@code cardBottom} needs under the text. Nothing
     * happens while the last line is out of view: the text under the card is room enough until it shows.
     */
    private boolean makeRoomUnderTheEnd(double cardBottom) {
        int last = lastShownParagraph();
        Bounds end = anchorBounds(last);
        Region box = end == null ? null : boxOf(last);
        if (box == null) {
            return false;
        }
        double missing = Math.max(0, Math.ceil(cardBottom - end.getMaxY()));
        // A scroll position is a fraction of a pixel off from one layout to the next.
        if (box == roomBox ? Math.abs(missing - room) < 1.5 : missing == 0 && roomBox == null) {
            return false;
        }
        // After this layout: a style set during one leaves the line's number without its own.
        Platform.runLater(() -> {
            if (card != null) {
                giveRoom(box, missing);
            }
        });
        return true;
    }

    private void giveRoom(Region box, double height) {
        if (roomBox != null && roomBox != box) {
            roomBox.setStyle("");
        }
        roomBox = height > 0 ? box : null;
        room = height;
        if (box != null) {
            box.setStyle(height > 0
                ? String.format(Locale.ROOT, "-fx-border-color: transparent; -fx-border-width: 0 0 %.0fpx 0;", height)
                : "");
        }
    }

    private int lastShownParagraph() {
        XmlFolding folding = XmlFolding.of(editor);
        int last = editor.getParagraphs().size() - 1;
        while (last > 0 && folding.isHidden(last)) {
            last--;
        }
        return last;
    }

    /** The box of a paragraph in view: the gutter's graphic sits in it. */
    private Region boxOf(int paragraph) {
        Node graphic = editor.getParagraphGraphic(paragraph);
        return graphic != null && graphic.getParent() instanceof Region box ? box : null;
    }

    /**
     * Where the card's line is after it went out at the top, counted in lines from the first one in view,
     * or {@code null} once the card has gone out too.
     */
    private Bounds anchorAboveTheView() {
        int visible = editor.getVisibleParagraphs().size();
        int first = visible == 0 ? -1 : editor.visibleParToAllParIndex(0);
        if (anchorParagraph < 0 || anchorParagraph >= first) {
            return null;
        }
        Bounds top = anchorBounds(first);
        // Hidden lines are 0px tall and a line with a ghost line under it is two lines tall.
        double line = IntStream.range(first, first + Math.min(visible, 8)).mapToObj(this::anchorBounds)
            .filter(bounds -> bounds != null && bounds.getHeight() > 1).mapToDouble(Bounds::getHeight).min().orElse(0);
        if (top == null || line == 0) {
            return null;
        }
        XmlFolding folding = XmlFolding.of(editor);
        double reach = card.getHeight() + GAP * zoom();
        double bottom = top.getMinY();
        for (int paragraph = first - 1; paragraph > anchorParagraph && bottom + reach > 0; paragraph--) {
            bottom -= folding.isHidden(paragraph) ? 0 : line;
        }
        return bottom + reach > 0 ? new BoundingBox(0, bottom - line, getWidth(), line) : null;
    }

    /** The band over the finding's line and the dotted underline under its text. */
    private void layoutMark(double z) {
        Bounds line = markedParagraph >= 0 ? anchorBounds(markedParagraph) : null;
        if (line == null) {
            band.setVisible(false);
            dots.setVisible(false);
            return;
        }
        band.setVisible(true);
        band.resizeRelocate(0, line.getMinY(), getWidth(), line.getHeight());
        // Read the line in place: a whole invoice can sit on one line of megabytes, and this runs at every scroll.
        var text = editor.getParagraph(markedParagraph);
        int start = 0;
        while (start < text.length() && Character.isWhitespace(text.charAt(start))) {
            start++;
        }
        int end = text.length();
        while (end > start && Character.isWhitespace(text.charAt(end - 1))) {
            end--;
        }
        if (end <= start) {
            dots.setVisible(false);
            return;
        }
        int from = editor.getAbsolutePosition(markedParagraph, start);
        int to = editor.getAbsolutePosition(markedParagraph, end);
        if (markFrom >= 0 && markTo <= editor.getLength()) {
            from = markFrom;
            to = markTo;
        }
        Optional<Bounds> chars = editor.getCharacterBoundsOnScreen(from, to);
        Bounds local = chars.map(this::toLocal).orElse(null);
        if (local == null) {
            dots.setVisible(false);
            return;
        }
        List<Double> points = dotPoints(local.getMinX(), local.getMaxX(), getWidth(), line.getMaxY() - 2 * z, z);
        if (points.isEmpty()) {
            dots.setVisible(false);
            return;
        }
        // A zero-length dash with round caps is a dot: one every DOT_PITCH px, DOT_SIZE px across.
        dots.setStrokeWidth(DOT_SIZE * z);
        dots.getStrokeDashArray().setAll(0.0, DOT_PITCH * z);
        dots.getPoints().setAll(points);
        dots.setVisible(true);
    }

    /**
     * The two ends of the dotted underline from {@code minX} to {@code maxX} at height {@code y}, cut to
     * the part a layer {@code visibleWidth} wide shows. A finding on an invoice written on one line can
     * span millions of pixels, so only the part in view is drawn. The start stays on the dots' own grid
     * (a whole number of pitches from {@code minX}), so that scrolling sideways does not make the dots
     * slide. Empty when none of it is in view.
     */
    static List<Double> dotPoints(double minX, double maxX, double visibleWidth, double y, double z) {
        double pitch = DOT_PITCH * z;
        double first = minX < -pitch ? minX + Math.floor((-pitch - minX) / pitch) * pitch : minX;
        double last = Math.min(maxX, Math.max(0, visibleWidth) + pitch);
        if (last < first) {
            return List.of();
        }
        return List.of(first, y, last, y);
    }

    private Bounds anchorBounds(int paragraph) {
        if (paragraph < 0 || paragraph >= editor.getParagraphs().size()) {
            return null;
        }
        Bounds shown = editor.getParagraphBoundsOnScreen(paragraph).map(this::toLocal).orElse(null);
        Region box = shown == null ? null : boxOf(paragraph);
        Point2D top = box == null ? null : sceneToLocal(box.localToScene(0, 0));
        if (top == null) {
            return shown;
        }
        // The editor answers with the part of the line in view. The card needs the whole line, without the
        // room under the last one.
        double under = box == roomBox && box.getBorder() != null ? box.getBorder().getInsets().getBottom() : 0;
        return new BoundingBox(shown.getMinX(), top.getY(), shown.getWidth(), box.getHeight() - under);
    }

    private Bounds toLocal(Bounds screen) {
        Point2D min = screenToLocal(screen.getMinX(), screen.getMinY());
        Point2D max = screenToLocal(screen.getMaxX(), screen.getMaxY());
        if (min == null || max == null) {
            return null;
        }
        return new BoundingBox(min.getX(), min.getY(), max.getX() - min.getX(), max.getY() - min.getY());
    }
}
