package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.DOWN_ICON;
import static com.facturxutils.desktop.DesktopUi.MAXIMIZE_ICON;
import static com.facturxutils.desktop.DesktopUi.RESTORE_ICON;
import static com.facturxutils.desktop.DesktopUi.UP_ICON;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import java.util.function.BiFunction;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import java.util.stream.Stream;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.Rectangle;
import javafx.scene.shape.SVGPath;

/** A bottom overlay inside Document, with a viewport for the unobscured part of the invoice. */
final class ValidationDrawer {
    private static final double DEFAULT_HEIGHT = 240;
    private static final double PASSED_HEIGHT = 76;
    private static final double DEFAULT_MAX_SHARE = 0.4;
    private static final double FALLBACK_DIVIDER = 0.58;
    private static final String NOT_RUN_HINT = Messages.text("validate.checks.this.invoice.with.the.selected");

    private Node document;
    private final VBox panel = new VBox();
    private final Region grip = new Region();
    private final StackPane root = new StackPane() {
        @Override
        protected void layoutChildren() {
            double width = getWidth();
            double height = getHeight();
            double zoom = DesktopUi.interfaceZoom().get();
            Region header = usesToolbar() ? toolbar : bar;
            double line = snapSizeY(header.prefHeight(width));
            double wanted = line;
            if (expanded) {
                double opening;
                if (verdict.errors() + verdict.warnings() > 0) {
                    // Include the actual height of both headers, including wrapped release names.
                    opening = (line + content.prefHeight(width) + panel.getInsets().getBottom()) / zoom;
                } else if (verdict.state() == ValidationStateModel.State.COULD_NOT_RUN) {
                    opening = DEFAULT_HEIGHT;
                } else {
                    opening = PASSED_HEIGHT + Math.max(0, line - header.prefHeight(-1)) / zoom;
                }
                wanted = maximized ? height : height * (1 - dividerForOpening(userHeight, zoom, height, opening));
                double minimum = Math.clamp(content.prefHeight(width), ValidationScreen.ROW_HEIGHT * zoom,
                    2 * ValidationScreen.ROW_HEIGHT * zoom);
                wanted = Math.max(wanted, line + panel.getInsets().getBottom() + Math.min(minimum, height / 4));
            }
            double top = snapPositionY(Math.max(0, height - wanted));
            // Keep the scrollbar, caret and finding popover in the visible area, including on the last line.
            if (document != null) {
                document.resizeRelocate(0, 0, width, top);
                document.setVisible(top > 0);
            }
            panel.resizeRelocate(0, top, width, height - top);
            double handle = snapSizeY(8 * zoom);
            grip.resizeRelocate(0, top - handle / 2, width, handle);
        }
    };
    private static final javafx.css.PseudoClass OPEN = javafx.css.PseudoClass.getPseudoClass("open");
    private final HBox bar = new HBox(4);
    private final Label result = new Label();
    private final Label meta = new Label();
    private final Region spacer = new Region();
    private final Button validateAgainButton = new Button(Messages.text("validate.again"));
    private final SVGPath maximizeGlyph = zoomedIcon(MAXIMIZE_ICON, DesktopUi.ICON_DEFAULT, "quiet-icon");
    private final Button maximizeButton = new Button();
    private final SVGPath toggleGlyph = zoomedIcon(UP_ICON, DesktopUi.ICON_DEFAULT, "quiet-icon");
    private final Button toggleButton = new Button();
    private final Supplier<Node> contentFactory;
    private final BiFunction<HBox, Region, Region> toolbarFactory;
    private Node content;
    private Region toolbar;
    private final HBox leading = new HBox();
    private final HBox trailing = new HBox(2);
    private boolean expanded;
    private boolean validating;
    private boolean maximized;
    /** The height in pixels the user dragged the drawer to; NaN until they do. */
    private double userHeight = Double.NaN;
    /** Where a drag of the bar's empty middle started, on screen; NaN when none is under way. */
    private double barDragStartY = Double.NaN;
    private double barDragStartHeight;
    private ValidationVerdict verdict = ValidationVerdict.notRun();
    private String lastRun;
    private String runSummary = "";
    /** Whether the open drawer's "Rule set" list names the rules that ran. */
    private boolean ruleSetListed;

    /**
     * @param contentFactory the findings list, built when the drawer first opens
     * @param toolbarFactory responsive filters and actions, built after the findings list
     * @param validateAgain what the "Validate again" link of an out-of-date result runs
     * @param validateDisabled whether that link is unavailable (a run is under way, no invoice)
     */
    ValidationDrawer(Supplier<Node> contentFactory, BiFunction<HBox, Region, Region> toolbarFactory,
        Runnable validateAgain, ObservableValue<Boolean> validateDisabled) {
        this.contentFactory = contentFactory;
        this.toolbarFactory = toolbarFactory;

        result.getStyleClass().add("drawer-result");
        result.setMinWidth(Region.USE_PREF_SIZE);
        result.accessibleTextProperty().bind(result.textProperty());
        result.setMouseTransparent(true);
        meta.getStyleClass().add("drawer-meta");
        meta.setMinWidth(0);
        HBox.setHgrow(spacer, Priority.ALWAYS);
        spacer.setMinWidth(0);
        enableDrag(spacer);

        validateAgainButton.setMinWidth(Region.USE_PREF_SIZE);
        validateAgainButton.setOnAction(event -> validateAgain.run());
        validateAgainButton.disableProperty().bind(validateDisabled);
        validateAgainButton.getStyleClass().add("link-button");
        validateAgainButton.setTooltip(new Tooltip(Messages.text("run.the.validation.again.on.the.invoice")));
        FocusKeeper.tag(validateAgainButton, "validation-drawer-validate-again");

        iconify(maximizeButton, maximizeGlyph);
        maximizeButton.setOnAction(event -> toggleMaximize());
        FocusKeeper.tag(maximizeButton, "validation-drawer-maximize");
        // Show and Hide are arrows; the accessible name and the tooltip keep the words.
        iconify(toggleButton, toggleGlyph);
        toggleButton.setOnAction(event -> toggle());
        FocusKeeper.tag(toggleButton, "validation-drawer-toggle");

        bar.setAlignment(Pos.CENTER_LEFT);
        bar.setPadding(new Insets(3, 8, 3, 12));
        bar.getStyleClass().add("validation-drawer-bar");
        bar.getChildren().setAll(result, meta, spacer, validateAgainButton, toggleButton);

        root.getStyleClass().add("validation-drawer");
        root.setMinSize(0, 0);
        panel.setMinSize(0, 0);
        panel.getStyleClass().add("validation-drawer-panel");
        Rectangle clip = new Rectangle();
        clip.widthProperty().bind(panel.widthProperty());
        clip.heightProperty().bind(panel.heightProperty());
        panel.setClip(clip);
        grip.getStyleClass().add("drawer-grip");
        grip.setCursor(Cursor.V_RESIZE);
        grip.setPickOnBounds(true);
        enableDrag(grip);
        root.getChildren().setAll(panel, grip);
        refresh();
    }

    /** The upper edge and unused space beside the result both resize the drawer. */
    private void enableDrag(Region handle) {
        handle.setOnMousePressed(event -> {
            barDragStartY = Double.NaN;
            if (expanded && !maximized && event.isPrimaryButtonDown()) {
                barDragStartY = event.getScreenY();
                barDragStartHeight = panel.getHeight();
                event.consume();
            }
        });
        handle.setOnMouseDragged(event -> {
            if (Double.isNaN(barDragStartY) || !expanded || maximized) {
                return;
            }
            userHeight = Math.max(0, barDragStartHeight + barDragStartY - event.getScreenY());
            root.requestLayout();
            event.consume();
        });
        handle.setOnMouseReleased(event -> barDragStartY = Double.NaN);
    }

    private static void iconify(Button button, SVGPath glyph) {
        StackPane icon = zoomedSize(new StackPane(glyph), 16, 16);
        icon.setMouseTransparent(true);
        button.setGraphic(icon);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.getStyleClass().add("quiet-icon-button");
    }

    Node node() {
        return root;
    }

    /** The invoice views above the drawer. */
    void setBody(Node body) {
        if (document != null) {
            root.getChildren().remove(document);
        }
        document = body;
        root.getChildren().addFirst(body);
    }

    boolean isExpanded() {
        return expanded;
    }

    /**
     * What the last explicit run says, when it ran ("14:02", or null before any
     * run), what it checked (the line's tooltip), and whether the open drawer's
     * version list names its rules, so that the line need not.
     */
    void show(ValidationVerdict next, String runTime, String checked, boolean rulesInList) {
        verdict = next == null ? ValidationVerdict.notRun() : next;
        lastRun = runTime;
        runSummary = checked == null ? "" : checked;
        ruleSetListed = rulesInList;
        refresh();
    }

    /** Moves keyboard focus to the line, so assistive technology reads the outcome of a run. */
    void focusLine() {
        result.requestFocus();
    }

    void setValidating(boolean running) {
        if (validating != running) {
            validating = running;
            refresh();
        }
    }

    void toggle() {
        if (expanded) {
            collapse();
        } else {
            expand();
        }
    }

    /**
     * Opens a closed drawer on the result of a validation run the user started. A drawer the
     * user already opened keeps its height.
     */
    void reveal() {
        expand();
    }

    /** Opens the drawer: the user's own action, or {@link #reveal()} after a run. */
    void expand() {
        if (!expanded) {
            expanded = true;
            refresh();
            // Fade the findings in place so the scrollbar stays clear of the rounded edge on every frame.
            Motion.enter(content, 0, 0);
        }
    }

    void collapse() {
        if (expanded) {
            Motion.finish(content);
        }
        expanded = false;
        maximized = false;
        refresh();
    }

    private void toggleMaximize() {
        if (expanded) {
            maximized = !maximized;
            refresh();
        }
    }

    private boolean usesToolbar() {
        return expanded || (ruleSetListed && !verdict.outdated());
    }

    private void updatePanel() {
        if (usesToolbar() && toolbar == null) {
            content = contentFactory.get();
            VBox.setVgrow(content, Priority.ALWAYS);
            leading.setAlignment(Pos.CENTER_LEFT);
            leading.setSpacing(6);
            trailing.setAlignment(Pos.CENTER_RIGHT);
            toolbar = toolbarFactory.apply(leading, trailing);
            toolbar.getStyleClass().add("validation-drawer-bar");
            toolbar.setPadding(new Insets(4, 8, 4, 10));
            toolbar.setMaxHeight(Region.USE_PREF_SIZE);
        }
        if (usesToolbar()) {
            if (toolbar.getParent() != panel) {
                bar.getChildren().clear();
                leading.getChildren().setAll(result, validateAgainButton, spacer);
                trailing.getChildren().setAll(maximizeButton, toggleButton);
                panel.getChildren().setAll(toolbar, content);
            }
            setShown(content, expanded);
        } else if (bar.getParent() != panel) {
            leading.getChildren().clear();
            trailing.getChildren().clear();
            bar.getChildren().setAll(result, meta, spacer, validateAgainButton, toggleButton);
            panel.getChildren().setAll(bar);
        }
        panel.pseudoClassStateChanged(OPEN, expanded);
        grip.setVisible(expanded && !maximized);
        spacer.setCursor(expanded && !maximized ? Cursor.V_RESIZE : null);
        root.requestLayout();
    }

    /**
     * The divider position that leaves the drawer {@code userHeight} pixels tall, or about 240px
     * (scaled by the interface zoom) while the user has not dragged it, within sensible bounds.
     * It depends on the split's height only to turn pixels into a ratio, so the drawer keeps its
     * height when the window is resized.
     */
    static double dividerFor(double userHeight, double zoom, double splitHeight) {
        return dividerFor(userHeight, zoom, splitHeight, false);
    }

    /**
     * As above; {@code passed} is a result with nothing to list, whose drawer opens shorter. The
     * height the drawer opens at is also capped at 40% of the split, so in a short window the
     * document above it keeps more than a couple of lines. A height the user dragged to is kept.
     */
    static double dividerFor(double userHeight, double zoom, double splitHeight, boolean passed) {
        return dividerForOpening(userHeight, zoom, splitHeight, passed ? PASSED_HEIGHT : DEFAULT_HEIGHT);
    }

    static double dividerForOpening(double userHeight, double zoom, double splitHeight, double openingHeight) {
        if (!(splitHeight > 0)) {
            return FALLBACK_DIVIDER;
        }
        if (Double.isNaN(userHeight)) {
            double opening = Math.min(openingHeight * zoom, DEFAULT_MAX_SHARE * splitHeight);
            return Math.max(0.3, Math.min(0.95, 1 - opening / splitHeight));
        }
        return Math.max(0.3, Math.min(0.95, 1 - userHeight / splitHeight));
    }

    private static void setShown(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private static String joined(String... parts) {
        return Stream.of(parts).filter(part -> !part.isEmpty()).collect(Collectors.joining(" · "));
    }

    private void refresh() {
        updatePanel();
        result.setText(validating ? Messages.text("validation.progress") : verdict.resultText());
        result.setGraphic(null);
        if (!validating && verdict.state() == ValidationStateModel.State.RESULT && !verdict.outdated()) {
            HBox words = new HBox();
            words.setAlignment(Pos.BASELINE_LEFT);
            for (var part : verdict.resultParts()) {
                var word = new javafx.scene.text.Text(part.text());
                word.getStyleClass().add("drawer-" + part.style());
                words.getChildren().add(word);
            }
            result.setGraphic(words);
        }
        result.setContentDisplay(result.getGraphic() == null ? ContentDisplay.TEXT_ONLY : ContentDisplay.GRAPHIC_ONLY);
        String when = lastRun == null || verdict.state() == ValidationStateModel.State.NOT_RUN ? "" : lastRun;
        String line = verdict.state() == ValidationStateModel.State.NOT_RUN ? NOT_RUN_HINT
            : joined(verdict.meta(), when, verdict.reasonNote());
        // The tooltip and the accessible text keep the whole line.
        String shown = expanded && ruleSetListed ? joined(verdict.staleNote(), verdict.reasonNote()) : line;
        meta.setText(shown);
        setShown(meta, !expanded && !validating && !shown.isEmpty());

        setShown(validateAgainButton, verdict.outdated() && !validating);

        String state = expanded ? Messages.text("hide.validation") : Messages.text("show.validation");
        toggleButton.setText(state);
        toggleGlyph.setContent(expanded ? DOWN_ICON : UP_ICON);
        toggleButton.setAccessibleText(state);
        maximizeButton.setVisible(expanded);
        String size = maximized ? Messages.text("restore") : Messages.text("maximize");
        maximizeButton.setText(size);
        maximizeGlyph.setContent(maximized ? RESTORE_ICON : MAXIMIZE_ICON);
        maximizeButton.setAccessibleText(size);
        maximizeButton.setTooltip(new Tooltip(maximized
            ? Messages.text("return.the.validation.results.to.their.usual")
            : Messages.text("give.the.validation.results.the.height.of")));
        String details = joined(line, runSummary);
        result.setAccessibleHelp(details);
        toggleButton.setTooltip(new Tooltip(details.isEmpty() || validating ? state : state + "\n" + details));
        bar.requestLayout();
    }
}
