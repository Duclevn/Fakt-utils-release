package com.facturxutils.desktop;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Consumer;
import java.util.function.IntFunction;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import javafx.util.Duration;
import org.fxmisc.richtext.CodeArea;
import org.fxmisc.richtext.LineNumberFactory;
import org.fxmisc.richtext.NavigationActions.SelectionPolicy;
import org.fxmisc.richtext.model.PlainTextChange;
import org.fxmisc.richtext.model.ReadOnlyStyledDocument;
import org.fxmisc.richtext.model.TwoDimensional.Bias;

/**
 * Collapses and expands the elements of an XML editor, as code editors do: a chevron between the line number
 * and the text, and a "⋯" after a collapsed line. Hidden lines stay in the text, so Save, Copy, Find,
 * validation and the line numbers see the whole XML, and collapsing is neither an edit nor an undo step.
 *
 * <p>The caret is never left on a hidden line: the arrow keys step over a collapsed part, and whatever else
 * puts the caret inside one (Find, a finding, Undo) expands it. An edit that joins or splits the lines of a
 * collapsed part expands it too. All methods run on the JavaFX application thread.
 */
final class XmlFolding {
    static final KeyCodeCombination COLLAPSE = new KeyCodeCombination(
        KeyCode.OPEN_BRACKET, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
    static final KeyCodeCombination EXPAND = new KeyCodeCombination(
        KeyCode.CLOSE_BRACKET, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
    /**
     * How many lines may hide within {@link #NEAR} shown lines. The editor still builds a cell of no height for
     * every hidden line between the lines on the screen: about a second for 3,000, minutes for 50,000. A longer
     * element has no chevron.
     */
    static final int MAX_HIDDEN = 3_000;
    /** More lines than an editor shows at once. */
    private static final int NEAR = 100;
    static final String TOO_MANY =
        Messages.text("too.many.lines.are.already.collapsed.here");
    /** RichTextFX's own class for a hidden paragraph (styled-text-area.css). */
    private static final String HIDDEN = "collapse";
    private static final String INSTANCE_KEY = "peppol-utils.xml-folding";

    private final CodeArea editor;
    private final PauseTransition pause = new PauseTransition(Duration.millis(200));
    /** What can be collapsed and what is: the first line (0-based) to the last line that hides. */
    private TreeMap<Integer, Integer> ranges = new TreeMap<>();
    private TreeMap<Integer, Integer> folded = new TreeMap<>();
    private BitSet hidden = new BitSet();
    /** The line of the document element, the longest range (a comment before it can come first), or -1. */
    private int documentElement = -1;
    private long revision;
    private Runnable onHidden = () -> { };
    private Consumer<String> onRefused = message -> { };

    private XmlFolding(CodeArea editor) {
        this.editor = editor;
        pause.setOnFinished(event -> readRanges());
        editor.multiPlainChanges().subscribe(this::textChanged);
        editor.caretPositionProperty().addListener((observable, was, now) -> {
            if (!folded.isEmpty()) {
                // Later, not now: the editor is still moving its caret and selection.
                Platform.runLater(() -> reveal(editor.getCurrentParagraph()));
            }
        });
        editor.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        textChanged(List.of());
    }

    /** The editor's folding, made on first use. */
    static XmlFolding of(CodeArea editor) {
        return (XmlFolding) editor.getProperties().computeIfAbsent(INSTANCE_KEY, key -> new XmlFolding(editor));
    }

    /** Runs after lines were hidden, so that what is drawn over them can go. */
    void setOnHidden(Runnable action) {
        onHidden = action;
    }

    /** Hears why a collapse did not happen. */
    void setOnRefused(Consumer<String> action) {
        onRefused = action;
    }

    boolean isHidden(int paragraph) {
        return paragraph >= 0 && hidden.get(paragraph);
    }

    /** Whether this line shows and the rest of its element is hidden. */
    boolean isCollapsed(int paragraph) {
        return folded.containsKey(paragraph);
    }

    /** The last line a collapsed line hides, or the line itself when it is not collapsed. */
    int lastHidden(int paragraph) {
        return folded.getOrDefault(paragraph, paragraph);
    }

    /** How many lines are hidden. */
    int hiddenLines() {
        return hidden.cardinality();
    }

    /** The line number and the chevron of a paragraph, for the editor's gutter. */
    IntFunction<Node> gutter() {
        // Without RichTextFX's own fold mark, a "+" in the line number.
        IntFunction<Node> numbers = LineNumberFactory.<Collection<String>>get(
            editor, digits -> "%1$" + digits + "s", null, null);
        return paragraph -> {
            if (isHidden(paragraph)) {
                return new Region();
            }
            StackPane chevron = new StackPane();
            chevron.getStyleClass().add("xml-fold");
            HBox row = new HBox(numbers.apply(paragraph), chevron);
            row.getStyleClass().add("xml-gutter");
            row.setAlignment(Pos.CENTER_LEFT);
            if (ranges.containsKey(paragraph)) {
                boolean collapsed = folded.containsKey(paragraph);
                Region glyph = new Region();
                glyph.getStyleClass().addAll("xml-fold-glyph", collapsed ? "xml-fold-collapsed" : "xml-fold-expanded");
                chevron.getChildren().add(glyph);
                makeToggle(chevron, paragraph, collapsed);
                if (collapsed) {
                    row.getChildren().add(new More(row, paragraph));
                }
            }
            return row;
        };
    }

    private void makeToggle(Node node, int paragraph, boolean collapsed) {
        node.getStyleClass().add("xml-fold-toggle");
        Tooltip.install(node, new Tooltip(collapsed ? Messages.text("click.to.expand.the.range") : Messages.text("click.to.collapse.the.range")));
        // The editor would move its caret on the press.
        node.addEventHandler(MouseEvent.MOUSE_PRESSED, MouseEvent::consume);
        node.addEventHandler(MouseEvent.MOUSE_CLICKED, event -> {
            event.consume();
            if (event.getButton() == MouseButton.PRIMARY) {
                toggle(paragraph);
            }
        });
    }

    void toggle(int paragraph) {
        if (folded.containsKey(paragraph)) {
            folded.remove(paragraph);
        } else if (ranges.containsKey(paragraph)) {
            TreeMap<Integer, Integer> next = new TreeMap<>(folded);
            next.put(paragraph, ranges.get(paragraph));
            if (!withinLimit(next).equals(next)) {
                onRefused.accept(TOO_MANY);
                return;
            }
            folded = next;
        } else {
            return;
        }
        apply();
    }

    /** Collapses the innermost expanded element around the caret; false when there is none. */
    boolean collapseAtCaret() {
        int paragraph = editor.getCurrentParagraph();
        for (Map.Entry<Integer, Integer> range : ranges.headMap(paragraph, true).descendingMap().entrySet()) {
            if (range.getValue() >= paragraph && !folded.containsKey(range.getKey())) {
                toggle(range.getKey());
                return true;
            }
        }
        return false;
    }

    /** Expands the collapsed element on the caret's line; false when there is none. */
    boolean expandAtCaret() {
        int paragraph = editor.getCurrentParagraph();
        if (!folded.containsKey(paragraph)) {
            return false;
        }
        toggle(paragraph);
        return true;
    }

    /**
     * Collapses every element inside the document element, which itself stays open: closing it too would
     * leave two lines on the screen.
     */
    void collapseAll() {
        if (ranges.isEmpty()) {
            return;
        }
        folded = new TreeMap<>(ranges);
        folded.remove(documentElement);
        folded = withinLimit(folded);
        apply();
    }

    /** The collapsed parts without those that would hide more than {@link #MAX_HIDDEN} lines close together. */
    static TreeMap<Integer, Integer> withinLimit(TreeMap<Integer, Integer> folds) {
        TreeMap<Integer, Integer> result = new TreeMap<>();
        // The outermost collapsed parts among the last shown lines: which shown line each is on, what it hides.
        ArrayDeque<int[]> near = new ArrayDeque<>();
        int nearHidden = 0;
        int hiddenBefore = 0;
        int hiddenTo = -1;
        for (Map.Entry<Integer, Integer> fold : folds.entrySet()) {
            int start = fold.getKey();
            int end = fold.getValue();
            if (start <= hiddenTo) {
                // Inside a collapsed part: it hides nothing more.
                result.put(start, end);
                continue;
            }
            int shownLine = start - hiddenBefore;
            while (!near.isEmpty() && near.peekFirst()[0] < shownLine - NEAR) {
                nearHidden -= near.removeFirst()[1];
            }
            int hides = end - start;
            if (nearHidden + hides > MAX_HIDDEN) {
                continue;
            }
            near.addLast(new int[] {shownLine, hides});
            nearHidden += hides;
            hiddenBefore += hides;
            hiddenTo = end;
            result.put(start, end);
        }
        return result;
    }

    void expandAll() {
        folded.clear();
        apply();
    }

    /** Expands whatever hides a paragraph. */
    void reveal(int paragraph) {
        if (isHidden(paragraph)) {
            folded.entrySet().removeIf(fold -> fold.getKey() < paragraph && fold.getValue() >= paragraph);
            apply();
        }
    }

    /** The paragraph {@code lines} shown lines above another: hidden lines take no room. */
    int above(int paragraph, int lines) {
        int target = paragraph;
        for (int left = lines; left > 0 && target > 0; left--) {
            target = shown(target, -1);
        }
        return Math.max(0, target);
    }

    /** The next paragraph that shows in a direction, or one outside the text when there is none. */
    private int shown(int paragraph, int step) {
        int target = paragraph + step;
        while (target >= 0 && hidden.get(target)) {
            target += step;
        }
        return target;
    }

    private void keyPressed(KeyEvent event) {
        if (COLLAPSE.match(event)) {
            collapseAtCaret();
            event.consume();
            return;
        }
        if (EXPAND.match(event)) {
            expandAtCaret();
            event.consume();
            return;
        }
        if (folded.isEmpty() || event.isShortcutDown() || event.isAltDown()) {
            return;
        }
        int paragraph = editor.getCurrentParagraph();
        int column = editor.getCaretColumn();
        int step = switch (event.getCode()) {
            case DOWN, KP_DOWN -> 1;
            case UP, KP_UP -> -1;
            case RIGHT, KP_RIGHT -> column == editor.getParagraphLength(paragraph) ? 1 : 0;
            case LEFT, KP_LEFT -> column == 0 ? -1 : 0;
            default -> 0;
        };
        if (step == 0 || !isHidden(paragraph + step)) {
            return;
        }
        boolean sideways = event.getCode() != KeyCode.DOWN && event.getCode() != KeyCode.KP_DOWN
            && event.getCode() != KeyCode.UP && event.getCode() != KeyCode.KP_UP;
        if (sideways && !event.isShiftDown() && editor.getSelection().getLength() > 0) {
            // The arrow only drops the selection.
            return;
        }
        event.consume();
        int target = shown(paragraph, step);
        if (target < 0 || target >= editor.getParagraphs().size()) {
            return;
        }
        int length = editor.getParagraphLength(target);
        editor.moveTo(target, sideways ? (step > 0 ? 0 : length) : Math.min(column, length),
            event.isShiftDown() ? SelectionPolicy.EXTEND : SelectionPolicy.CLEAR);
        editor.requestFollowCaret();
    }

    private void textChanged(List<PlainTextChange> changes) {
        revision++;
        pause.playFromStart();
        boolean linesChanged = changes.stream()
            .anyMatch(change -> change.getRemoved().indexOf('\n') >= 0 || change.getInserted().indexOf('\n') >= 0);
        if (!linesChanged) {
            return;
        }
        TreeMap<Integer, Integer> drawn = new TreeMap<>(ranges);
        if (changes.size() > 1) {
            // Replace all with line breaks: the places of the single changes no longer exist.
            ranges.clear();
            folded.clear();
        } else {
            PlainTextChange change = changes.getFirst();
            int first = editor.offsetToPosition(change.getPosition(), Bias.Forward).getMajor();
            int removed = lineBreaks(change.getRemoved());
            int moved = lineBreaks(change.getInserted()) - removed;
            ranges = moved(ranges, first, first + removed, moved);
            folded = moved(folded, first, first + removed, moved);
        }
        if (!hidden.isEmpty()) {
            apply();
        } else if (!ranges.equals(drawn)) {
            // The editor drew the arrows of the moved lines from the ranges before the edit.
            refreshGutter();
        }
    }

    private static int lineBreaks(String text) {
        return (int) text.chars().filter(character -> character == '\n').count();
    }

    /** The ranges after an edit of lines {@code first} to {@code last}: those it touched go, later ones move. */
    static TreeMap<Integer, Integer> moved(TreeMap<Integer, Integer> ranges, int first, int last, int lines) {
        TreeMap<Integer, Integer> result = new TreeMap<>();
        ranges.forEach((start, end) -> {
            if (end < first) {
                result.put(start, end);
            } else if (start > last) {
                result.put(start + lines, end + lines);
            } else if (start < first && end > last) {
                // The edit is inside: the range grows or shrinks with it.
                result.put(start, end + lines);
            }
        });
        return result;
    }

    /** The typing pause ended: read the XML off the JavaFX thread. */
    private void readRanges() {
        long read = revision;
        String text = editor.getText();
        Thread.ofVirtual().name("xml-folding").start(() -> {
            TreeMap<Integer, Integer> next = XmlFoldRanges.of(text);
            Platform.runLater(() -> {
                if (read == revision) {
                    setRanges(next);
                }
            });
        });
    }

    /** For tests too: the ranges of the present text. */
    void setRanges(TreeMap<Integer, Integer> next) {
        documentElement = next.entrySet().stream()
            .max(Comparator.comparingInt(range -> range.getValue() - range.getKey()))
            .map(Map.Entry::getKey).orElse(-1);
        next.entrySet().removeIf(range -> range.getValue() - range.getKey() > MAX_HIDDEN);
        if (next.equals(ranges)) {
            return;
        }
        ranges = next;
        TreeMap<Integer, Integer> kept = new TreeMap<>();
        folded.keySet().stream().filter(next::containsKey).forEach(start -> kept.put(start, next.get(start)));
        boolean changed = !kept.equals(folded);
        folded = kept;
        if (changed) {
            apply();
        } else {
            refreshGutter();
        }
    }

    /** Hides and shows paragraphs to match what is collapsed. */
    private void apply() {
        BitSet next = new BitSet();
        folded.forEach((start, end) -> next.set(start + 1, end + 1));
        int caret = editor.getCurrentParagraph();
        hidden = next;
        if (next.get(caret)) {
            // The caret goes to the line that stays.
            int line = shown(caret, -1);
            editor.moveTo(line, editor.getParagraphLength(line));
        }
        restyle();
        refreshGutter();
        onHidden.run();
    }

    /** Gives every paragraph the style its state needs, in one change from the first wrong one to the last. */
    private void restyle() {
        int first = -1;
        int last = -1;
        int index = 0;
        for (var paragraph : editor.getParagraphs()) {
            if (paragraph.getParagraphStyle().contains(HIDDEN) != hidden.get(index)) {
                first = first < 0 ? index : first;
                last = index;
            }
            index++;
        }
        if (first < 0) {
            return;
        }
        if (first == 0) {
            // A join of lines can leave the first paragraph with the style of a hidden one.
            editor.setParagraphStyle(0, List.of());
            first = 1;
            if (last < first) {
                return;
            }
        }
        // A replacement's first paragraph keeps the style of the text it joins, so it starts a line earlier.
        int from = editor.getAbsolutePosition(first - 1, 0);
        int to = editor.getAbsolutePosition(last, editor.getParagraphLength(last));
        var part = (ReadOnlyStyledDocument<Collection<String>, String, Collection<String>>)
            editor.subDocument(from, to);
        for (int offset = 1; offset < part.getParagraphCount(); offset++) {
            boolean hide = hidden.get(first - 1 + offset);
            if (part.getParagraph(offset).getParagraphStyle().contains(HIDDEN) != hide) {
                part = part.replaceParagraph(offset, paragraph ->
                    paragraph.setParagraphStyle(withHidden(paragraph.getParagraphStyle(), hide))).get1();
            }
        }
        int anchor = editor.getAnchor();
        int caret = editor.getCaretPosition();
        editor.replace(from, to, part);
        editor.selectRange(anchor, caret);
    }

    private static Collection<String> withHidden(Collection<String> style, boolean hide) {
        List<String> next = new ArrayList<>(style);
        next.removeIf(HIDDEN::equals);
        if (hide) {
            next.add(HIDDEN);
        }
        return next;
    }

    /** The editor rebuilds its paragraph graphics when their factory changes. */
    private void refreshGutter() {
        var factory = editor.getParagraphGraphicFactory();
        if (factory != null) {
            editor.setParagraphGraphicFactory(null);
            editor.setParagraphGraphicFactory(factory);
        }
    }

    /**
     * The "⋯" after the text of a collapsed line. Like the ghost line it is drawn by the line's graphic and is
     * not managed, so it is no part of the text and never changes the size of the gutter.
     */
    private final class More extends Pane {
        private final Region owner;
        private final Label label = new Label("⋯");
        private final InvalidationListener relayout = observable -> requestLayout();
        private Parent watched;

        private More(Region owner, int paragraph) {
            this.owner = owner;
            setManaged(false);
            setPickOnBounds(false);
            label.getStyleClass().add("xml-fold-more");
            makeToggle(label, paragraph, true);
            getChildren().add(label);
            owner.boundsInParentProperty().addListener(relayout);
            // The paragraph's box is laid out after its graphic is made, and again as its text is styled or the
            // editor scrolls sideways.
            owner.localToSceneTransformProperty().addListener(relayout);
        }

        /** The box of the line, in which the gutter's nodes can lie some levels deep. */
        private Parent paragraphBox() {
            Parent box = owner.getParent();
            while (box != null && !box.getStyleClass().contains("paragraph-box")) {
                box = box.getParent();
            }
            return box;
        }

        @Override
        protected void layoutChildren() {
            Parent box = paragraphBox();
            if (box != null && watched != box) {
                watched = box;
                box.layoutBoundsProperty().addListener(relayout);
            }
            Node text = box == null ? null : box.getChildrenUnmodifiable().stream()
                .filter(child -> child.getStyleClass().contains("paragraph-text")).findFirst().orElse(null);
            if (!(text instanceof Parent flow)) {
                label.setVisible(false);
                return;
            }
            double end = flow.getChildrenUnmodifiable().stream().filter(Text.class::isInstance)
                .mapToDouble(child -> child.getBoundsInParent().getMaxX()).max().orElse(0);
            double x = owner.sceneToLocal(flow.localToScene(end, 0)).getX() + 6;
            double height = label.prefHeight(-1);
            // Scrolled sideways, the end of the text can lie under the gutter.
            label.setVisible(x >= owner.getWidth());
            // The first line has room above its text.
            double top = flow instanceof Region region ? region.getInsets().getTop() : 0;
            label.resizeRelocate(x, Math.round((owner.getHeight() + top - height) / 2), label.prefWidth(-1), height);
        }
    }
}
