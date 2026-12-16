package com.facturxutils.desktop;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;
import java.util.stream.IntStream;
import javafx.beans.InvalidationListener;
import javafx.beans.value.ChangeListener;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.fxmisc.richtext.CodeArea;

/**
 * Line markers in the XML editor's gutter for the findings of the last explicit
 * validation run. They never come from live checking: editing the XML only dims
 * them ("out of date"), because the lines of a run describe the text it saw.
 * A marker is a visual cue; the Validation drawer's Line column is the
 * accessible route to the same findings. All methods run on the JavaFX
 * application thread.
 *
 * <p>A finding about a missing element also gets a "ghost line": a drawn line,
 * not text, between the line before it and the line after it. It is made by
 * giving the paragraph box of the preceding line extra bottom padding (the
 * {@code xml-ghost-after} class) and drawing the line in that space from the
 * preceding line's graphic. The document, the undo history, Save and Copy never
 * see it, and it has no line number.
 *
 * <p>The lines of the element the missing one belongs in ({@code SellerTradeParty} for BT-34) get a
 * light red bar at the right edge of the gutter, the scope bar, which the ghost line's own mark
 * continues in full red. Like the ghost line it is drawn by the paragraph graphics and goes away
 * with it. The document element has no scope bar: it would run the length of the file.
 */
final class XmlGutterMarks {
    private static final int MAX_TOOLTIP_ISSUES = 4;
    private static final String GHOST_AFTER_CLASS = "xml-ghost-after";
    private static final String GHOST_PROPERTY = "xml-ghost-graphic";
    /** The height of a line at the editor's font size: 18px at 12.6px text. */
    private static final double LINE_EM = 20.0 / 14.0;
    /** The half pixel of padding the editor leaves under a line's text, as a fraction of the font size. */
    private static final double LINE_GAP_EM = 0.5 / 14.0;

    /**
     * A ghost line: it goes before 1-based line {@code lineBefore}, indented by {@code indent}
     * blanks, shows {@code tag} in a dashed outline and then {@code reason}. Lines
     * {@code scopeFirstLine} to {@code scopeLastLine} (1-based; both 0 for none) get the scope bar.
     */
    record Ghost(int lineBefore, int indent, String tag, String reason, int scopeFirstLine, int scopeLastLine,
        boolean warning) {
    }

    /**
     * The ghost lines for the findings that are about a missing element: one per place and element,
     * however many rules and rule sets found it. The text after the tag is
     * {@code Missing: BT-34 Seller electronic address · BR-FR-13 · FR CTC, Invoice profile rules}.
     */
    static List<Ghost> ghostLines(ValidationLocations locations, List<ValidationIssue> issues) {
        Map<String, MissingElementFinder.Missing> places = new java.util.LinkedHashMap<>();
        Map<String, java.util.Set<String>> rules = new java.util.HashMap<>();
        Map<String, java.util.Set<String>> sets = new java.util.HashMap<>();
        // A place is drawn as a warning only when every finding about it is a warning.
        java.util.Set<String> errors = new java.util.HashSet<>();
        for (ValidationIssue issue : issues) {
            MissingElementFinder.Missing missing = locations.missing(issue).orElse(null);
            if (missing == null) {
                continue;
            }
            String key = missing.lineBefore() + "|" + missing.tag();
            places.putIfAbsent(key, missing);
            if (!issue.warning()) {
                errors.add(key);
            }
            rules.computeIfAbsent(key, ignored -> new java.util.LinkedHashSet<>()).add(issue.code());
            sets.computeIfAbsent(key, ignored -> new java.util.LinkedHashSet<>())
                .add(ValidationUiPresentation.validationSet(issue).label());
        }
        List<Ghost> ghosts = new ArrayList<>();
        places.forEach((key, missing) -> ghosts.add(new Ghost(missing.lineBefore(), missing.indent(), missing.tag(),
            "Missing: " + missing.termLabel() + " · " + String.join(", ", rules.get(key))
                + " · " + String.join(", ", sets.get(key)),
            missing.hasScope() ? missing.scopeFirstLine() : 0, missing.hasScope() ? missing.scopeLastLine() : 0,
            !errors.contains(key))));
        return ghosts;
    }

    private final CodeArea editor;
    private Map<Integer, List<ValidationIssue>> marks = Map.of();
    private Map<Integer, Ghost> ghosts = Map.of();
    /** The paragraphs (0-based) under a scope bar. */
    private Set<Integer> scope = Set.of();
    /** The paragraphs under the scope bar of an error's ghost line; the others are a warning's. */
    private Set<Integer> errorScope = Set.of();
    private boolean stale;

    XmlGutterMarks(CodeArea editor) {
        this.editor = editor;
        install();
    }

    /** Marks the given lines and draws a ghost line for each missing element. */
    void show(Map<Integer, List<ValidationIssue>> next, List<Ghost> missing) {
        marks = Map.copyOf(next);
        Map<Integer, Ghost> byParagraph = new java.util.TreeMap<>();
        Set<Integer> scoped = new HashSet<>();
        Set<Integer> errorScoped = new HashSet<>();
        for (Ghost ghost : missing) {
            if (ghost.lineBefore() >= 2) {
                // The ghost hangs below the paragraph (0-based) of the line before it.
                byParagraph.putIfAbsent(ghost.lineBefore() - 2, ghost);
                for (int line = Math.max(1, ghost.scopeFirstLine()); line <= ghost.scopeLastLine(); line++) {
                    scoped.add(line - 1);
                    if (!ghost.warning()) {
                        errorScoped.add(line - 1);
                    }
                }
            }
        }
        ghosts = Map.copyOf(byParagraph);
        scope = Set.copyOf(scoped);
        errorScope = Set.copyOf(errorScoped);
        stale = false;
        install();
    }

    /** The XML changed since the run: keep the markers, dimmed, and say so. */
    void markStale() {
        if (stale || (marks.isEmpty() && ghosts.isEmpty())) {
            return;
        }
        stale = true;
        install();
    }

    void clear() {
        if (marks.isEmpty() && ghosts.isEmpty() && !stale) {
            return;
        }
        marks = Map.of();
        ghosts = Map.of();
        scope = Set.of();
        errorScope = Set.of();
        stale = false;
        install();
    }

    /** The CSS class of the worst severity among the findings of a line. */
    static String toneOf(List<ValidationIssue> issues) {
        boolean error = issues.stream().anyMatch(issue ->
            issue.severity() == Severity.ERROR || issue.severity() == Severity.FATAL);
        return error ? "gutter-mark-error" : "gutter-mark-warning";
    }

    // Setting a new factory makes the editor rebuild the paragraph graphics.
    private void install() {
        XmlFolding folding = XmlFolding.of(editor);
        IntFunction<Node> numbers = folding.gutter();
        Map<Integer, List<ValidationIssue>> shown = marks;
        // A ghost line describes the text of its run, so it goes away with the run instead of dimming.
        Map<Integer, Ghost> drawn = stale ? Map.of() : ghosts;
        Set<Integer> scoped = stale ? Set.of() : scope;
        Set<Integer> errorScoped = errorScope;
        boolean dimmed = stale;
        editor.setParagraphGraphicFactory(paragraph -> {
            Node number = numbers.apply(paragraph);
            if (folding.isHidden(paragraph)) {
                return number;
            }
            Region dot = new Region();
            dot.getStyleClass().add("gutter-mark");
            // A collapsed line also carries the mark of the lines it hides.
            List<ValidationIssue> issues = IntStream.rangeClosed(paragraph, folding.lastHidden(paragraph))
                .mapToObj(line -> shown.getOrDefault(line + 1, List.of())).flatMap(List::stream).toList();
            if (issues.isEmpty()) {
                dot.setVisible(false);
            } else {
                dot.getStyleClass().add(toneOf(issues));
                if (dimmed) {
                    dot.getStyleClass().add("gutter-mark-stale");
                }
                Tooltip.install(dot, new Tooltip(describe(paragraph + 1, issues, dimmed)));
            }
            HBox row = new HBox(2, dot, number);
            row.getStyleClass().add("xml-gutter");
            row.setAlignment(Pos.CENTER_LEFT);
            if (scoped.contains(paragraph)) {
                row.getChildren().add(new ScopeBar(row, !errorScoped.contains(paragraph)));
            }
            // The ghost line of a collapsed element's first child hides with the element.
            Ghost ghost = folding.isCollapsed(paragraph) ? null : drawn.get(paragraph);
            if (ghost != null) {
                row.getProperties().put(GHOST_PROPERTY, Boolean.TRUE);
                row.getChildren().add(new GhostOverlay(row, number.lookup(".lineno"), ghost));
                ChangeListener<Parent> follow = (observable, oldParent, newParent) -> {
                    refreshGhostPadding(oldParent);
                    refreshGhostPadding(newParent);
                };
                row.parentProperty().addListener(follow);
                refreshGhostPadding(row.getParent());
            }
            return row;
        });
    }

    /** The paragraph box has room under its text exactly while it holds a ghost line's graphic. */
    private static void refreshGhostPadding(Parent box) {
        if (box == null) {
            return;
        }
        boolean hasGhost = false;
        for (Node child : box.getChildrenUnmodifiable()) {
            if (child.getProperties().containsKey(GHOST_PROPERTY)) {
                hasGhost = true;
                break;
            }
        }
        if (hasGhost) {
            if (!box.getStyleClass().contains(GHOST_AFTER_CLASS)) {
                box.getStyleClass().add(GHOST_AFTER_CLASS);
            }
        } else {
            box.getStyleClass().remove(GHOST_AFTER_CLASS);
        }
    }

    /**
     * The ghost line, drawn in the space under its paragraph. It is not managed, so it never changes
     * the size of the gutter; its position and sizes follow the editor's font size (zoom) at layout.
     */
    private static final class GhostOverlay extends Pane {
        private final Region owner;
        private final Node number;
        private final Region band = new Region();
        private final Region mark = new Region();
        private final HBox content;

        private GhostOverlay(Region owner, Node number, Ghost ghost) {
            this.owner = owner;
            this.number = number;
            setManaged(false);
            setMouseTransparent(true);
            band.getStyleClass().add("xml-ghost-band");
            mark.getStyleClass().add("xml-ghost-mark");
            Label indent = new Label(" ".repeat(Math.max(0, ghost.indent())));
            indent.getStyleClass().add("xml-ghost-indent");
            Label tag = new Label(ghost.tag());
            tag.getStyleClass().add("xml-ghost-tag");
            Label reason = new Label(ghost.reason());
            reason.getStyleClass().add("xml-ghost-why");
            content = new HBox(0, indent, tag, reason);
            content.setAlignment(Pos.CENTER_LEFT);
            content.getStyleClass().add("xml-ghost-content");
            getChildren().addAll(band, mark, content);
            if (ghost.warning()) {
                getStyleClass().add("xml-ghost-warning");
            }
            if (number instanceof Labeled labeled) {
                labeled.fontProperty().addListener((observable, oldFont, newFont) -> requestLayout());
            }
        }

        @Override
        protected void layoutChildren() {
            double fontSize = number instanceof Labeled labeled ? labeled.getFont().getSize() : 13;
            double height = Math.round(fontSize * LINE_EM);
            double top = owner.getHeight() + Math.round(fontSize * LINE_GAP_EM);
            double gutter = owner.getWidth();
            band.resizeRelocate(0, top, 4000, height);
            // At the gutter's right edge, where the scope bar of the lines around it runs.
            mark.resizeRelocate(gutter - 2, top, 2, height);
            // Four pixels of paragraph padding, as the text of a line has.
            content.resizeRelocate(gutter + 4, top, content.prefWidth(height), height);
        }
    }

    /**
     * The scope bar of one line: 2px at the right edge of the gutter, the full height of the
     * paragraph box (its padding included), so the bars of consecutive lines join. It is not
     * managed, so the gutter keeps its size.
     */
    private static final class ScopeBar extends Pane {
        private final Region owner;
        private final Region bar = new Region();
        private final InvalidationListener relayout = observable -> requestLayout();

        private ScopeBar(Region owner, boolean warning) {
            this.owner = owner;
            setManaged(false);
            setMouseTransparent(true);
            bar.getStyleClass().add("xml-scope-bar");
            if (warning) {
                bar.getStyleClass().add("xml-scope-warning");
            }
            getChildren().add(bar);
            owner.boundsInParentProperty().addListener(relayout);
            owner.parentProperty().addListener((observable, oldParent, newParent) -> {
                if (oldParent != null) {
                    oldParent.layoutBoundsProperty().removeListener(relayout);
                }
                if (newParent != null) {
                    newParent.layoutBoundsProperty().addListener(relayout);
                }
                requestLayout();
            });
            if (owner.getParent() != null) {
                owner.getParent().layoutBoundsProperty().addListener(relayout);
            }
        }

        @Override
        protected void layoutChildren() {
            Parent box = owner.getParent();
            double height = box != null ? box.getLayoutBounds().getHeight() : owner.getHeight();
            bar.resizeRelocate(owner.getWidth() - 2, -owner.getLayoutY(), 2, height);
        }
    }

    private static String describe(int line, List<ValidationIssue> issues, boolean dimmed) {
        List<String> parts = new ArrayList<>();
        for (ValidationIssue issue : issues.subList(0, Math.min(MAX_TOOLTIP_ISSUES, issues.size()))) {
            parts.add(issue.code() + ": " + ValidationUiPresentation.displayMessage(issue));
        }
        if (issues.size() > MAX_TOOLTIP_ISSUES) {
            parts.add("and " + (issues.size() - MAX_TOOLTIP_ISSUES) + " more");
        }
        return "Line " + line + (dimmed ? " (out of date: the XML changed after the last validation)" : "")
            + "\n" + String.join("\n", parts);
    }
}
