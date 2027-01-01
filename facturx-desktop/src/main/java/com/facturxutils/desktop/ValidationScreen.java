package com.facturxutils.desktop;

import com.facturxutils.core.RuleSetVersions;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.desktop.ValidationStateModel.State;
import com.facturxutils.desktop.ValidationUiPresentation.Group;
import com.facturxutils.desktop.ValidationUiPresentation.ValidationSet;
import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;
import javafx.animation.AnimationTimer;
import javafx.application.Platform;
import javafx.beans.binding.DoubleExpression;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.IndexedCell;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuButton;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.Tooltip;
import javafx.scene.control.skin.VirtualFlow;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.ScrollEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

import static com.facturxutils.desktop.DesktopUi.COPY_ICON;
import static com.facturxutils.desktop.DesktopUi.MORE_ICON;
import static com.facturxutils.desktop.DesktopUi.WARNING_ICON;
import static com.facturxutils.desktop.DesktopUi.copyToClipboard;
import static com.facturxutils.desktop.DesktopUi.quietIconButton;
import static com.facturxutils.desktop.DesktopUi.selectableText;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;
import static com.facturxutils.desktop.ValidationUiPresentation.cleanMessage;
import static com.facturxutils.desktop.ValidationUiPresentation.validationSet;

/**
 * The validation results shown in the drawer: the findings of the last run as a table with one
 * 24px line per finding (severity, rule, message, element, line), blocking first, with a header
 * per validation set when the report has several. The filters and report actions sit in the
 * drawer's header (see {@link #toolbar(Region, Region)}).
 *
 * <p>Selecting a finding with the mouse or the keys shows it: a finding that has a place in the XML
 * is handed to the application (see {@link #setOnFindingShown}), which opens the XML editor on that
 * line with a card under it; a finding without a place (a PDF/A rule, a container finding) expands
 * in place in the table with the same card content. The screen is always in exactly one state: not
 * validated, showing a result (possibly marked out of date), or "could not run". All methods must
 * run on the JavaFX application thread.
 */
final class ValidationScreen {
    /** Filter entry for the validation-set selector; a null set means every set. */
    private record SetOption(ValidationSet set, String label) {
        @Override
        public String toString() {
            return label;
        }
    }

    /** A line of the table: a group header or a finding. */
    private sealed interface Row permits GroupRow, FindingRow {
    }

    private record GroupRow(ValidationSet set, String text) implements Row {
    }

    /** A finding; identity decides equality, so two identical findings stay two rows. */
    private static final class FindingRow implements Row {
        private final ValidationIssue issue;
        private boolean expanded;

        private FindingRow(ValidationIssue issue) {
            this.issue = issue;
        }
    }

    static final double ROW_HEIGHT = 24;
    private static final double GROUP_HEIGHT = 22;
    private static final double ICON_COLUMN = 16;
    private static final double CODE_COLUMN = 168;
    private static final double ELEMENT_COLUMN = 250;
    private static final double LINE_COLUMN = 64;
    private static final int PAGE_STEP = 6;
    /** What the Element and Line columns say for a finding that has none (a PDF container finding). */
    private static final String NO_VALUE = "—";
    private static final KeyCodeCombination COPY_SHORTCUT =
        new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);
    private static final SetOption ALL_SETS = new SetOption(null, Messages.text("all.sets"));
    private static final DoubleExpression ZOOM = DesktopUi.interfaceZoom();

    private final Button validationEmptyStateButton;
    private final Button repairPdfButton;
    private final Runnable validateAction;
    private final Runnable repairAction;
    private final Consumer<String> statusAction;
    private ListView<Row> table;
    private final Button copyReportButton = quietIconButton(COPY_ICON, Messages.text("copy.report"));
    private final MenuButton moreMenu = new MenuButton();
    private final MenuItem copyReportItem = new MenuItem(Messages.text("copy.report"));
    private final MenuItem copyFindingItem = new MenuItem(Messages.text("copy.finding.ctrl.c"));
    private final SeparatorMenuItem repairSeparator = new SeparatorMenuItem();
    private final MenuItem repairItem = new MenuItem(Messages.text("repair.pdf.container"));
    private final ComboBox<SetOption> setFilterBox = new ComboBox<>();
    private final Label versionLabel = new Label(Messages.text("rule.set"));
    private final ComboBox<String> versionBox = new ComboBox<>();
    /** The rule set in plain text when it has one version only, so there is nothing to choose. */
    private final Label versionName = new Label();
    private final HBox versionGroup = new HBox(5, versionLabel, versionBox, versionName) {
        @Override
        protected double computePrefHeight(double width) {
            double height = super.computePrefHeight(-1);
            if (versionName.isManaged()) {
                return width < 0 ? height : Math.max(height,
                    versionName.prefHeight(Math.max(1, width - versionLabel.prefWidth(-1) - getSpacing())));
            }
            if (width < 0 || width >= prefWidth(-1) || versionBox.getButtonCell() == null) {
                return height;
            }
            double room = width - versionLabel.prefWidth(-1) - getSpacing() - Math.ceil(22 * ZOOM.get());
            return Math.max(height, versionBox.getButtonCell().prefHeight(Math.max(1, room)) + 4 * ZOOM.get());
        }
    };
    /** The rule set the report on screen ran and its registered versions; null when it states none. */
    private RuleSetVersions ruleSetVersions;
    private Consumer<String> onRuleSetVersionChosen = version -> { };
    private boolean updatingVersions;
    private static final javafx.css.PseudoClass OLDER_RULES = javafx.css.PseudoClass.getPseudoClass("older");
    private final BooleanProperty technicalOpen = new SimpleBooleanProperty(false);
    private final Region scrollGap = new Region();
    private String runSummary = "";
    private VBox pane;
    private HBox headerRow;
    private ValidationReport displayedValidationReport = new ValidationReport();
    private List<ValidationIssue> actionableIssues = List.of();
    private List<FindingRow> findingRows = List.of();
    private FindingRow activeRow;
    private final Map<ValidationIssue, String> terms = new IdentityHashMap<>();
    private final ValidationStateModel model = new ValidationStateModel();
    private Runnable onVerdictChanged = () -> { };
    private ValidationLocations locations;
    private Consumer<FindingCard.View> onFindingShown = view -> { };
    private Runnable onFindingHidden = () -> { };
    private boolean updatingFilters;

    ValidationScreen(
        Button validationEmptyStateButton,
        Button repairPdfButton,
        Runnable validateAction,
        Runnable repairAction,
        Consumer<String> statusAction
    ) {
        this.validationEmptyStateButton = validationEmptyStateButton;
        this.repairPdfButton = repairPdfButton;
        this.validateAction = validateAction;
        this.repairAction = repairAction;
        this.statusAction = statusAction;
    }

    /** Width shared by header and cells. Message receives the remaining space. */
    static double columnWidth(double tableWidth, double zoom, double minimum, double maximum, double share) {
        return Math.clamp(tableWidth * share, minimum * zoom, maximum * zoom);
    }

    /** Called after every change of what the screen says, so the drawer's line and the gutter can follow. */
    void setOnVerdictChanged(Runnable listener) {
        onVerdictChanged = listener == null ? () -> { } : listener;
    }

    /**
     * Called with a finding when the user shows one that has a place in the XML (mouse, keys, the
     * card's previous and next buttons, F8): the application opens the XML there with a card.
     */
    void setOnFindingShown(Consumer<FindingCard.View> listener) {
        onFindingShown = listener == null ? view -> { } : listener;
    }

    /** Called when no finding is shown any more or the one shown has no place in the XML. */
    void setOnFindingHidden(Runnable listener) {
        onFindingHidden = listener == null ? () -> { } : listener;
    }

    /** What the last explicit run says; never a guess. */
    ValidationVerdict verdict() {
        return new ValidationVerdict(
            model.state(),
            model.isOutdated(),
            model.reportProfile(),
            model.hasReport() ? ValidationUiPresentation.blockingCount(displayedValidationReport) : 0,
            model.hasReport() ? ValidationUiPresentation.warningCount(displayedValidationReport) : 0,
            model.couldNotRunSummary(),
            model.isOutdated() ? model.outdatedReason() : "",
            model.hasReport() && ruleSetVersions != null
                ? ruleSetVersions.usedName() + (ruleSetVersions.defaultUsed() ? ""
                    : ruleSetVersions.olderThanDefault() ? Messages.text("older") : Messages.text("newer")) : "",
            model.hasReport() && !ValidationUiPresentation.rulesNotRunNote(displayedValidationReport).isEmpty());
    }

    /**
     * Called with the version the user chose in the drawer's Version list: empty for the newest,
     * else an older version of the rule set the report on screen ran. The application validates
     * again with it.
     */
    /**
     * What a run is asked for when the user picks {@code version}: nothing (Auto) for the default version,
     * the version itself for every other one, the newest included, because the default is not always the
     * newest (a Peppol release registered ahead of its validity date).
     */
    static String requestedVersion(RuleSetVersions versions, String version) {
        return version.equals(versions.defaultVersion()) ? "" : version;
    }

    void setOnRuleSetVersionChosen(Consumer<String> listener) {
        onRuleSetVersionChosen = listener == null ? version -> { } : listener;
    }

    /**
     * Where the findings of the report on screen sit in the XML that was validated.
     * Set with the report, so the Ln column and the gutter use the run's own text.
     */
    void setLocations(ValidationLocations next) {
        locations = next;
        if (table != null) {
            table.refresh();
        }
    }

    /** The findings of the report on screen (those that matter: errors, warnings and the like). */
    List<ValidationIssue> reportedIssues() {
        return List.copyOf(actionableIssues);
    }

    ValidationLocations locations() {
        return locations;
    }

    /** The shared open or closed state of every card's "Technical details". */
    BooleanProperty technicalOpen() {
        return technicalOpen;
    }

    /** The 1-based line of the finding's element in the validated XML, or 0 when it is not known. */
    private int lineOf(ValidationIssue issue) {
        return locations == null ? 0 : locations.line(issue);
    }

    /** Whether the finding points at a place in the validated XML: a line, or a missing element's slot. */
    boolean hasXmlPlace(ValidationIssue issue) {
        return lineOf(issue) > 0;
    }

    /** The element this finding says is missing from the validated XML, with the place it would go. */
    private Optional<MissingElementFinder.Missing> missingOf(ValidationIssue issue) {
        return locations == null ? Optional.empty() : locations.missing(issue);
    }

    private String termOf(ValidationIssue issue) {
        Optional<MissingElementFinder.Missing> missing = missingOf(issue);
        if (missing.isPresent()) {
            return missing.get().termLabel();
        }
        return terms.computeIfAbsent(issue, key -> {
            String named = ValidationUiPresentation.termLabel(key);
            return named.isEmpty() ? FindingTarget.of(key, displayedValidationReport).termLabel() : named;
        });
    }

    /** What the Element column says: the term the finding is about, else the short path. */
    private String elementOf(ValidationIssue issue) {
        String term = termOf(issue);
        if (missingOf(issue).isPresent()) {
            return term;
        }
        if (!XmlLocationFinder.isXPath(issue.location())) {
            return NO_VALUE;
        }
        FindingTarget target = FindingTarget.of(issue, displayedValidationReport);
        if (term.isEmpty()) {
            return target.breadcrumb();
        }
        return target.attribute().isEmpty() ? term : term + " · " + target.attributeLabel();
    }

    boolean isOutdated() {
        return model.isOutdated();
    }

    /** Marks the displayed report stale because the selected profile no longer matches it. */
    void profileSelected(ValidationProfile selected) {
        if (model.staleForProfile(selected)) {
            markOutdated(Messages.text("validation.profile.changed"));
        }
    }

    /** Marks the displayed report stale; the first reason wins until the next run. */
    void markOutdated(String reason) {
        if (model.markOutdated(reason)) {
            renderState();
            onVerdictChanged.run();
        }
    }

    // ---- The finding on show ----

    /** The card's data for the finding on show in the XML, or empty when none is. */
    Optional<FindingCard.View> activeView() {
        return activeRow != null && hasXmlPlace(activeRow.issue) ? Optional.of(view(activeRow)) : Optional.empty();
    }

    private FindingCard.View view(FindingRow row) {
        ValidationIssue issue = row.issue;
        return new FindingCard.View(issue, displayedValidationReport, validationSet(issue), missingOf(issue),
            termOf(issue), Math.max(1, findingRows.indexOf(row) + 1), findingRows.size(), isOutdated());
    }

    /** Shows the finding {@code delta} rows from the one on show, wrapping at the ends (F8, the card's arrows). */
    void activateRelative(int delta) {
        if (findingRows.isEmpty()) {
            return;
        }
        // With nothing on show, F8 starts at the first finding and Shift+F8 at the last.
        int current = activeRow != null ? findingRows.indexOf(activeRow) : -1;
        int next = current < 0
            ? (delta > 0 ? 0 : findingRows.size() - 1)
            : Math.floorMod(current + delta, findingRows.size());
        activate(findingRows.get(next));
    }

    private void moveSelection(int delta, boolean absolute) {
        if (findingRows.isEmpty()) {
            return;
        }
        int current = selectedFindingIndex();
        int target = absolute ? (delta < 0 ? 0 : findingRows.size() - 1)
            : Math.max(0, Math.min(findingRows.size() - 1, (current < 0 ? (delta > 0 ? -1 : 0) : current) + delta));
        activate(findingRows.get(target));
    }

    private int selectedFindingIndex() {
        if (table == null) {
            return -1;
        }
        Row selected = table.getSelectionModel().getSelectedItem();
        return selected instanceof FindingRow row ? findingRows.indexOf(row) : -1;
    }

    /** Selects a finding and shows it: the XML card for one with a place, the expanded row for one without. */
    void setOnFindingActivated(Runnable listener) {
        onFindingActivated = listener;
    }

    private void activate(FindingRow row) {
        onFindingActivated.run();
        if (activeRow != null && activeRow != row && activeRow.expanded) {
            activeRow.expanded = false;
        }
        activeRow = row;
        table.getSelectionModel().select(row);
        ensureVisible(table.getItems().indexOf(row));
        if (hasXmlPlace(row.issue)) {
            row.expanded = false;
            table.refresh();
            onFindingShown.accept(view(row));
        } else {
            row.expanded = true;
            onFindingHidden.run();
            table.refresh();
            ensureVisible(table.getItems().indexOf(row));
        }
    }

    /** Closes whatever finding is on show: the expanded row, and the card in the XML. */
    void closeActive() {
        boolean wasExpanded = activeRow != null && activeRow.expanded;
        if (activeRow != null) {
            activeRow.expanded = false;
        }
        activeRow = null;
        if (wasExpanded && table != null) {
            table.refresh();
        }
        onFindingHidden.run();
    }

    /** Moves keyboard focus to the findings table, on its selected row. */
    void focusTable() {
        if (table != null) {
            table.requestFocus();
        }
    }

    /** Whether keyboard focus is in the findings table (or in an expanded row's card). */
    boolean tableHasFocus() {
        if (table == null || table.getScene() == null) {
            return false;
        }
        return DesktopUi.isInside(table.getScene().getFocusOwner(), table);
    }

    /** Copies the finding on show, or the selected one. */
    void copyActive() {
        FindingRow row = activeRow;
        if (row == null) {
            Row selected = table == null ? null : table.getSelectionModel().getSelectedItem();
            row = selected instanceof FindingRow found ? found : null;
        }
        if (row != null) {
            copyFinding(row.issue);
        }
    }

    /**
     * An expanded row changed height (Technical details, Show all): draw the rows again, keep keyboard
     * focus in the table, and scroll so the whole expansion is in view.
     */
    private void relayoutRows() {
        int before = userInputs;
        Platform.runLater(() -> {
            boolean hadFocus = tableHasFocus();
            table.refresh();
            if (hadFocus) {
                table.requestFocus();
            }
            if (userInputs == before) {
                revealWhenSettled.begin();
            }
        });
    }

    /**
     * An expanded row takes its new height over the next frames. This scrolls to it once, when the height has
     * stayed the same for two frames, and not at all when the user scrolls, clicks or presses a key first.
     */
    private final class RevealWhenSettled extends AnimationTimer {
        private static final int LONGEST = 30;
        private int frames;
        private int same;
        private double height;

        void begin() {
            frames = 0;
            same = 0;
            height = -1;
            start();
        }

        @Override
        public void handle(long now) {
            int index = activeRow == null ? -1 : table.getItems().indexOf(activeRow);
            if (index < 0) {
                stop();
                return;
            }
            IndexedCell<?> cell = table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow
                ? flow.getVisibleCell(index) : null;
            double current = cell == null ? 0 : cell.getHeight();
            same = current == height ? same + 1 : 0;
            height = current;
            if (same >= 2 || ++frames >= LONGEST) {
                stop();
                reveal(index, true);
            }
        }
    }

    private void ensureVisible(int index) {
        ensureVisible(index, false);
    }

    /** As above; {@code toEnd} scrolls a row taller than the table to its bottom edge, not its top. */
    private void ensureVisible(int index, boolean toEnd) {
        if (index < 0 || table == null) {
            return;
        }
        Platform.runLater(() -> reveal(index, toEnd));
    }

    private void reveal(int index, boolean toEnd) {
        if (!(table.lookup(".virtual-flow") instanceof VirtualFlow<?> flow)) {
            return;
        }
        WheelGlide.stop(table);
        table.applyCss();
        table.layout();
        if (flow.getVisibleCell(index) == null) {
            flow.scrollTo(index);
            table.layout();
        }
        IndexedCell<?> cell = flow.getVisibleCell(index);
        if (cell != null) {
            flow.scrollPixels(scrollToReveal(cell.getBoundsInParent().getMinY(),
                cell.getBoundsInParent().getMaxY(), flow.getHeight(), toEnd));
        }
    }

    /**
     * How far to scroll (positive: down) so that the row from {@code top} to {@code bottom} is fully in a
     * viewport {@code height} tall, moving as little as possible. A row taller than the viewport is
     * scrolled to its top edge, so the row itself stays on screen.
     */
    static double scrollToReveal(double top, double bottom, double height) {
        return scrollToReveal(top, bottom, height, false);
    }

    /**
     * As above; for a row taller than the viewport {@code toEnd} chooses the bottom edge, which is what
     * the user needs after opening something at the bottom of the row (Technical details).
     */
    static double scrollToReveal(double top, double bottom, double height, boolean toEnd) {
        if (bottom - top > height) {
            return toEnd ? bottom - height : top;
        }
        if (top < 0) {
            return top;
        }
        return bottom > height ? bottom - height : 0;
    }

    // ---- The pane ----

    /**
     * The findings table with its header line. Build it before {@link #toolbar(Region, Region)}.
     */
    Node pane() {
        // A report can hold thousands of findings: the tree that UI Automation sees stays bounded.
        table = BoundedAccessibleListSkin.listView();
        table.setCellFactory(list -> new RowCell());
        table.getStyleClass().add("validation-list");
        table.setMinHeight(0);
        table.setAccessibleText(Messages.text("validation.findings.up.and.down.select.a"));
        table.addEventFilter(InputEvent.ANY, event -> {
            if (event.getEventType() == ScrollEvent.SCROLL || event.getEventType() == KeyEvent.KEY_PRESSED
                || event.getEventType() == MouseEvent.MOUSE_PRESSED) {
                userInputs++;
                revealWhenSettled.stop();
            }
        });
        table.addEventFilter(KeyEvent.KEY_PRESSED, this::handleKey);
        validationEmptyStateButton.setOnAction(event -> validateAction.run());
        validationEmptyStateButton.getStyleClass().addAll("tab-empty-state-button", "validate-action");

        configureSetFilter();
        configureActions();
        table.getSelectionModel().selectedItemProperty().addListener((obs, old, row) -> {
            if (row instanceof GroupRow) {
                // A header is never a choice: step to the finding under it.
                int index = table.getItems().indexOf(row);
                if (index + 1 < table.getItems().size()) {
                    table.getSelectionModel().select(index + 1);
                } else {
                    table.getSelectionModel().clearSelection();
                }
            }
        });

        headerRow = headerRow();
        HBox header = new HBox(headerRow, scrollGap);
        HBox.setHgrow(headerRow, Priority.ALWAYS);
        header.getStyleClass().add("finding-header-line");
        header.visibleProperty().bind(javafx.beans.binding.Bindings.isEmpty(table.getItems()).not());
        header.managedProperty().bind(header.visibleProperty());

        pane = new VBox(header, table);
        VBox.setVgrow(table, Priority.ALWAYS);
        pane.getStyleClass().addAll("validation-pane", "validation-results");
        pane.setMinHeight(0);
        pane.setMinWidth(0);
        table.skinProperty().addListener((obs, old, skin) -> Platform.runLater(this::trackScrollBar));
        renderState();
        return pane;
    }

    /** The header line keeps its right edge on the rows' while the table shows a scroll bar. */
    private void trackScrollBar() {
        for (Node node : table.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar bar && bar.getOrientation() == Orientation.VERTICAL) {
                Runnable update = () -> {
                    double width = bar.isVisible() ? bar.getWidth() : 0;
                    scrollGap.setMinWidth(width);
                    scrollGap.setPrefWidth(width);
                    scrollGap.setMaxWidth(width);
                };
                bar.visibleProperty().addListener(obs -> update.run());
                bar.widthProperty().addListener(obs -> update.run());
                update.run();
            }
        }
    }

    private HBox headerRow() {
        Region icon = new Region();
        fixedWidth(icon, ICON_COLUMN);
        Label code = headerLabel(Messages.text("code"));
        responsiveWidth(code, 88, CODE_COLUMN, 0.16);
        Label message = headerLabel(Messages.text("message"));
        message.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(message, Priority.ALWAYS);
        Label element = headerLabel(Messages.text("element"));
        elementColumn(element);
        Label line = headerLabel(Messages.text("line.column"));
        responsiveWidth(line, 38, LINE_COLUMN, 0.08);
        line.setAlignment(Pos.CENTER_RIGHT);
        HBox row = new HBox(6, icon, code, message, element, line);
        row.setAlignment(Pos.CENTER_LEFT);
        row.getStyleClass().add("finding-header");
        fixedHeight(row, 18);
        return row;
    }

    private static Label headerLabel(String text) {
        Label label = new Label(text);
        label.getStyleClass().add("finding-header-label");
        label.setMinWidth(0);
        return label;
    }

    private void elementColumn(Region column) {
        responsiveWidth(column, 96, ELEMENT_COLUMN, 0.16);
        column.visibleProperty().bind(table.widthProperty().greaterThanOrEqualTo(ZOOM.multiply(870)));
        column.managedProperty().bind(column.visibleProperty());
    }

    private void responsiveWidth(Region region, double minimum, double maximum, double share) {
        var width = javafx.beans.binding.Bindings.createDoubleBinding(
            () -> columnWidth(table.getWidth(), ZOOM.get(), minimum, maximum, share), table.widthProperty(), ZOOM);
        region.minWidthProperty().bind(width);
        region.prefWidthProperty().bind(width);
        region.maxWidthProperty().bind(width);
    }

    private static void fixedWidth(Region region, double width) {
        region.minWidthProperty().bind(ZOOM.multiply(width));
        region.prefWidthProperty().bind(ZOOM.multiply(width));
        region.maxWidthProperty().bind(ZOOM.multiply(width));
    }

    private static void fixedHeight(Region region, double height) {
        region.minHeightProperty().bind(ZOOM.multiply(height));
        region.prefHeightProperty().bind(ZOOM.multiply(height));
        region.maxHeightProperty().bind(ZOOM.multiply(height));
    }

    private void handleKey(KeyEvent event) {
        if (COPY_SHORTCUT.match(event)) {
            copyActive();
            event.consume();
            return;
        }
        if (event.getCode() == KeyCode.F8 && !event.isAltDown() && !event.isShortcutDown()) {
            activateRelative(event.isShiftDown() ? -1 : 1);
            event.consume();
            return;
        }
        if (event.isAltDown() || event.isShortcutDown() || event.isShiftDown()) {
            return;
        }
        switch (event.getCode()) {
            case UP -> moveSelection(-1, false);
            case DOWN -> moveSelection(1, false);
            case HOME -> moveSelection(-1, true);
            case END -> moveSelection(1, true);
            case PAGE_UP -> moveSelection(-PAGE_STEP, false);
            case PAGE_DOWN -> moveSelection(PAGE_STEP, false);
            case ENTER -> focusDetail();
            case ESCAPE -> {
                if (activeRow == null) {
                    return;
                }
                closeActive();
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    /** Enter on a row: into the card of the finding on show; for a row not yet shown, show it first. */
    private void focusDetail() {
        Row selected = table.getSelectionModel().getSelectedItem();
        if (selected instanceof FindingRow row && activeRow != row) {
            activate(row);
        }
        if (activeRow == null) {
            return;
        }
        if (activeRow.expanded) {
            Platform.runLater(() -> {
                for (Node node : table.lookupAll(".finding-tech-toggle")) {
                    if (node.isVisible() && node.getParent() != null) {
                        node.requestFocus();
                        return;
                    }
                }
            });
        } else {
            onFocusCard.run();
        }
    }

    private Runnable onFindingActivated = () -> { };
    private Runnable onFocusCard = () -> { };
    private final RevealWhenSettled revealWhenSettled = new RevealWhenSettled();
    /** Counts the scrolls, clicks and keys on the table: one that came since means the user has taken over. */
    private int userInputs;

    /** What Enter on a row runs for a finding shown in the XML: the application focuses the card. */
    void setOnFocusCard(Runnable action) {
        onFocusCard = action == null ? () -> { } : action;
    }

    /** Copy folds first, followed by the set filter. The rule picker can use its own line. */
    Region toolbar(HBox leading, Region trailing) {
        FoldingToolbar toolbar = new FoldingToolbar(leading, versionGroup, 6);
        Label setFilterName = new Label(setFilterBox.getAccessibleText());
        setFilterName.setLabelFor(setFilterBox);
        setFilterName.setVisible(false);
        setFilterName.setManaged(false);
        StackPane set = new StackPane(setFilterName, setFilterBox);
        Menu sets = new Menu(Messages.text("filter.validation.results.by.validation.set"));
        sets.visibleProperty().bind(setFilterBox.visibleProperty());
        moreMenu.setOnShowing(event -> choices(sets, setFilterBox));
        List<MenuItem> permanent = List.of(copyFindingItem, repairSeparator, repairItem);
        List<Node> full = List.of(set, copyReportButton, moreMenu, trailing);
        toolbar.setStages(full, moreMenu, List.of(
            new FoldingToolbar.Stage(full, permanent),
            new FoldingToolbar.Stage(List.of(set, moreMenu, trailing),
                FoldingToolbar.menu(List.of(copyReportItem), permanent)),
            new FoldingToolbar.Stage(List.of(moreMenu, trailing),
                FoldingToolbar.menu(List.of(copyReportItem, sets), permanent))));
        return toolbar;
    }

    private static <T> void choices(Menu menu, ComboBox<T> box) {
        menu.getItems().clear();
        for (T value : box.getItems()) {
            String name = box.getConverter() == null ? value.toString() : box.getConverter().toString(value);
            RadioMenuItem item = new RadioMenuItem(name);
            item.setSelected(value.equals(box.getValue()));
            item.setOnAction(event -> box.setValue(value));
            menu.getItems().add(item);
        }
    }

    /** What the last run checked, set by set, for the drawer line's tooltip; empty before a run. */
    String runSummary() {
        return runSummary;
    }

    private void configureSetFilter() {
        rebuildSetFilter();
        setFilterBox.setAccessibleText(Messages.text("filter.validation.results.by.validation.set"));
        setFilterBox.setTooltip(new Tooltip(Messages.text("filter.by.validation.set")));
        setFilterBox.getStyleClass().add("drawer-set-filter");
        setFilterBox.valueProperty().addListener((obs, old, value) -> refreshList());
    }

    private void configureActions() {
        copyReportButton.setTooltip(new Tooltip(Messages.text("copy.every.finding.of.this.report.to")));
        copyReportButton.setOnAction(event -> copyReport());

        moreMenu.setGraphic(zoomedSize(new StackPane(zoomedIcon(MORE_ICON, DesktopUi.ICON_DEFAULT, "quiet-icon")), 16, 16));
        moreMenu.setAccessibleText(Messages.text("more.validation.actions"));
        moreMenu.setTooltip(new Tooltip(Messages.text("more.validation.actions")));
        moreMenu.getStyleClass().addAll("quiet-icon-button", "drawer-more");
        copyReportItem.setOnAction(event -> copyReport());
        copyFindingItem.setOnAction(event -> copyActive());
        copyFindingItem.disableProperty().bind(table.getSelectionModel().selectedItemProperty().isNull());
        // The repair command belongs to the Factur-X PDF: the app drives its visibility and
        // availability through the button it created, and the menu item follows it.
        repairItem.setOnAction(event -> repairAction.run());
        repairItem.visibleProperty().bind(repairPdfButton.visibleProperty());
        repairItem.disableProperty().bind(repairPdfButton.disableProperty());
        repairSeparator.visibleProperty().bind(repairPdfButton.visibleProperty());
        configureVersionList();
    }

    /**
     * The Version list: the registered versions of the rule set the report ran, newest first.
     * Choosing one validates again with it, for a receiver whose platform has not installed the
     * newest rules yet. A rule set with one version is named in plain text in the same place, so that
     * a passed invoice says too which rules it meets.
     */
    private void configureVersionList() {
        versionLabel.getStyleClass().add("drawer-version-label");
        versionLabel.setMinWidth(Region.USE_PREF_SIZE);
        versionLabel.setLabelFor(versionBox);
        versionBox.getStyleClass().add("drawer-version-box");
        versionBox.setAccessibleText(Messages.text("rule.set"));
        versionBox.setConverter(new javafx.util.StringConverter<>() {
            @Override
            public String toString(String version) {
                if (version == null) {
                    return "";
                }
                if (ruleSetVersions == null) {
                    return version;
                }
                boolean latest = version.equals(ruleSetVersions.latestVersion());
                boolean standard = version.equals(ruleSetVersions.defaultVersion());
                return ruleSetVersions.nameOf(version) + (latest ? Messages.text("latest") : standard ? Messages.text("default") : "");
            }

            @Override
            public String fromString(String text) {
                return text;
            }
        });
        versionBox.setButtonCell(new ListCell<>() {
            @Override
            protected void updateItem(String version, boolean empty) {
                super.updateItem(version, empty);
                String name = empty || version == null || ruleSetVersions == null ? "" : ruleSetVersions.nameOf(version);
                setText(name);
                setAccessibleText(name);
            }
        });
        versionBox.getButtonCell().setWrapText(true);
        versionBox.getButtonCell().setAlignment(Pos.CENTER_RIGHT);
        versionBox.getButtonCell().setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
        versionBox.valueProperty().addListener((obs, old, version) -> {
            if (updatingVersions || version == null || ruleSetVersions == null
                || version.equals(ruleSetVersions.usedVersion())) {
                return;
            }
            onRuleSetVersionChosen.accept(requestedVersion(ruleSetVersions, version));
        });
        // No new run can start while one is under way or without an invoice.
        versionBox.disableProperty().bind(validationEmptyStateButton.disableProperty());
        FocusKeeper.tag(versionBox, "validation-rule-set-version");
        versionGroup.setAlignment(Pos.CENTER_RIGHT);
        // Fold optional actions using a stable budget for the label, release and arrow.
        versionGroup.minWidthProperty().bind(ZOOM.multiply(174));
        // Size the closed face from the selected release, independently of the longest popup item.
        var measure = new javafx.scene.text.Text();
        measure.textProperty().bind(versionBox.getButtonCell().textProperty());
        measure.fontProperty().bind(versionBox.getButtonCell().fontProperty());
        versionBox.minWidthProperty().bind(ZOOM.multiply(64));
        versionBox.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
            () -> Math.ceil(measure.getLayoutBounds().getWidth()) + Math.ceil(24 * ZOOM.get()),
            measure.layoutBoundsProperty(), ZOOM));
        versionBox.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(versionBox, Priority.ALWAYS);
        versionName.getStyleClass().add("drawer-version-name");
        versionName.setWrapText(true);
        versionName.setMinWidth(0);
        versionName.setMinHeight(Region.USE_PREF_SIZE);
        versionName.setTextAlignment(javafx.scene.text.TextAlignment.RIGHT);
        updateVersionList();
    }

    /** Whether the bar above the findings names the rules of the report on screen. */
    boolean rulesNamed() {
        return ruleSetVersions != null;
    }

    /** Whether the rules of the report on screen have other versions to choose from. */
    boolean versionListShown() {
        return ruleSetVersions != null && ruleSetVersions.versions().size() > 1;
    }

    void openRulePicker() {
        if (versionListShown() && versionBox.getScene() != null && !versionBox.isDisabled()) {
            versionBox.requestFocus();
            versionBox.show();
        }
    }

    /** The Version list follows the report on screen. */
    private void updateVersionList() {
        ruleSetVersions = model.state() == State.RESULT
            ? RuleSetVersions.of(displayedValidationReport).orElse(null)
            : null;
        boolean shown = versionListShown();
        updatingVersions = true;
        try {
            if (shown) {
                versionBox.getItems().setAll(ruleSetVersions.versions());
                versionBox.setValue(ruleSetVersions.usedVersion());
                versionBox.setTooltip(new Tooltip(Messages.text("choose.which.version.of.the.validation.rules.format", versionBox.getConverter().toString(versionBox.getValue()))));
            } else {
                versionBox.getItems().clear();
                versionBox.setValue(null);
            }
        } finally {
            updatingVersions = false;
        }
        boolean different = shown && !ruleSetVersions.defaultUsed();
        versionLabel.setText(!different ? Messages.text("rule.set") : ruleSetVersions.olderThanDefault()
            ? Messages.text("rule.set.older") : Messages.text("rule.set.newer"));
        versionBox.setAccessibleText(versionLabel.getText());
        versionBox.pseudoClassStateChanged(OLDER_RULES, different);
        versionBox.setVisible(shown);
        versionBox.setManaged(shown);
        boolean single = rulesNamed() && !shown;
        versionName.setText(single ? ruleSetVersions.usedName() : "");
        versionName.setVisible(single);
        versionName.setManaged(single);
        versionLabel.setLabelFor(single ? versionName : versionBox);
        versionGroup.setVisible(rulesNamed());
        versionGroup.setManaged(rulesNamed());
    }

    String forClipboard(String text) {
        return isOutdated() ? Messages.text("out.of.date.format", model.outdatedReason(), System.lineSeparator(), text) : text;
    }

    private void copyFinding(ValidationIssue issue) {
        copyToClipboard(forClipboard(ValidationUiPresentation.formatIssue(displayedValidationReport, issue)));
        statusAction.accept(Messages.text("copied.the.format", issue.code()));
    }

    private void copyReport() {
        if (model.state() != State.RESULT) {
            return;
        }
        copyToClipboard(forClipboard(ValidationUiPresentation.formatValidationDetails(displayedValidationReport)));
        statusAction.accept(isOutdated() ? Messages.text("copied.the.previous.validation.report.out.of")
            : Messages.text("copied.the.validation.report.to.the.clipboard"));
    }

    /** Shows a fresh report produced with {@code profile}. */
    void setReport(ValidationReport report, ValidationProfile profile) {
        model.showReport(profile);
        displayedValidationReport = report == null ? new ValidationReport() : report;
        actionableIssues = ValidationUiPresentation.actionableIssues(displayedValidationReport.issues());
        newResults();
        rebuildSetFilter();
        updateVersionList();
        renderState();
        onVerdictChanged.run();
    }

    /** What the screen shows for one document, kept while another document of the row is selected. */
    record Snapshot(
        ValidationStateModel.State state,
        ValidationProfile profile,
        String outdatedReason,
        String couldNotRunSummary,
        String couldNotRunTechnical,
        ValidationReport report,
        ValidationLocations locations
    ) {
        static final Snapshot NOT_RUN = new Snapshot(
            ValidationStateModel.State.NOT_RUN, ValidationProfile.DEFAULT, null, "", "", new ValidationReport(), null);

        static Snapshot result(ValidationReport report, ValidationProfile profile, ValidationLocations locations) {
            return new Snapshot(ValidationStateModel.State.RESULT, profile, null, "", "", report, locations);
        }

        static Snapshot couldNotRun(String summary, String technical) {
            return new Snapshot(ValidationStateModel.State.COULD_NOT_RUN, ValidationProfile.DEFAULT, null,
                summary, technical, new ValidationReport(), null);
        }

        /** The same report marked out of date; the first reason wins, as on screen. */
        Snapshot outdated(String reason) {
            if (state != ValidationStateModel.State.RESULT || outdatedReason != null) {
                return this;
            }
            return new Snapshot(state, profile, reason, couldNotRunSummary, couldNotRunTechnical, report, locations);
        }
    }

    Snapshot snapshot() {
        return new Snapshot(model.state(), model.reportProfile(), model.outdatedReason(),
            model.couldNotRunSummary(), model.couldNotRunTechnical(), displayedValidationReport, locations);
    }

    /** Shows what {@link #snapshot()} kept for a document: its report (stale or not), its failure, or nothing. */
    void restore(Snapshot snapshot, ValidationProfile selectedProfile) {
        Snapshot shown = snapshot == null ? Snapshot.NOT_RUN : snapshot;
        switch (shown.state()) {
            case NOT_RUN -> setNotRun();
            case COULD_NOT_RUN -> setCouldNotRun(shown.couldNotRunSummary(), shown.couldNotRunTechnical());
            case RESULT -> {
                locations = shown.locations();
                setReport(shown.report(), shown.profile());
                if (shown.outdatedReason() != null) {
                    markOutdated(shown.outdatedReason());
                }
                profileSelected(selectedProfile);
            }
        }
    }

    void setNotRun() {
        model.showNotRun();
        locations = null;
        displayedValidationReport = new ValidationReport();
        actionableIssues = List.of();
        newResults();
        rebuildSetFilter();
        updateVersionList();
        renderState();
        onVerdictChanged.run();
    }

    /**
     * Replaces any displayed report with a distinct "could not run" state so a
     * validator failure is never mistaken for a verdict about the invoice.
     */
    void setCouldNotRun(String summary, String technical) {
        model.showCouldNotRun(summary, technical);
        locations = null;
        displayedValidationReport = new ValidationReport();
        actionableIssues = List.of();
        newResults();
        rebuildSetFilter();
        updateVersionList();
        renderState();
        onVerdictChanged.run();
    }

    /** A new run replaces the results: nothing of the old report stays on show. */
    private void newResults() {
        terms.clear();
        boolean wasShown = activeRow != null;
        activeRow = null;
        findingRows = List.of();
        if (wasShown) {
            onFindingHidden.run();
        }
    }

    private void rebuildSetFilter() {
        updatingFilters = true;
        try {
            setFilterBox.getItems().setAll(ALL_SETS);
            actionableIssues.stream()
                .map(ValidationUiPresentation::validationSet)
                .distinct()
                .sorted()
                .forEach(set -> setFilterBox.getItems().add(new SetOption(set, set.label())));
            setFilterBox.setValue(ALL_SETS);
        } finally {
            updatingFilters = false;
        }
    }

    /** Single place that turns the screen state into the run summary, styling, filters and list. */
    private void renderState() {
        boolean stale = isOutdated();
        switch (model.state()) {
            case NOT_RUN -> runSummary = "";
            case COULD_NOT_RUN -> runSummary = Messages.text("no.verdict.was.produced.for.this.invoice.format", model.couldNotRunSummary());
            case RESULT -> {
                String ran = ValidationUiPresentation.runSummary(model.reportProfile(), displayedValidationReport);
                runSummary = stale ? Messages.text("stale.summary", model.outdatedReason(), ran) : ran;
            }
        }
        setStyleClass(pane, "validation-stale", stale);
        boolean hasReport = model.hasReport();
        String copyName = stale ? Messages.text("copy.previous.report") : Messages.text("copy.report");
        copyReportButton.setAccessibleText(copyName);
        copyReportButton.getTooltip().setText(stale ? Messages.text("copy.previous.report.out.of.date")
            : Messages.text("copy.every.finding.of.this.report.to"));
        copyReportItem.setText(copyName);
        copyReportButton.setDisable(!hasReport);
        copyReportItem.setDisable(!hasReport);
        boolean severalSets = hasReport && ValidationUiPresentation.severalSets(actionableIssues);
        setFilterBox.setVisible(severalSets);
        setFilterBox.setManaged(severalSets);
        refreshList();
    }

    private static void setStyleClass(Node node, String styleClass, boolean present) {
        if (node == null) {
            return;
        }
        node.getStyleClass().remove(styleClass);
        if (present) {
            node.getStyleClass().add(styleClass);
        }
    }

    private void refreshList() {
        if (table == null || updatingFilters) {
            return;
        }
        ValidationIssue selectedIssue = table.getSelectionModel().getSelectedItem() instanceof FindingRow row
            ? row.issue : null;
        ValidationIssue activeIssue = activeRow == null ? null : activeRow.issue;
        List<ValidationIssue> shown = model.hasReport()
            ? ValidationUiPresentation.filter(
                actionableIssues,
                setFilterBox.getValue() == null ? null : setFilterBox.getValue().set())
            : List.of();
        List<Row> rows = new ArrayList<>();
        List<FindingRow> findings = new ArrayList<>();
        boolean grouped = ValidationUiPresentation.severalSets(actionableIssues);
        List<Group> groups = grouped
            ? ValidationUiPresentation.groupBySet(shown)
            : (shown.isEmpty() ? List.of() : List.of(new Group(null, shown)));
        for (Group group : groups) {
            if (grouped) {
                rows.add(new GroupRow(group.set(), group.set().label() + " · " + group.counts()));
            }
            for (ValidationIssue issue : group.issues()) {
                FindingRow row = new FindingRow(issue);
                findings.add(row);
                rows.add(row);
            }
        }
        findingRows = findings;
        FindingRow keptActive = null;
        FindingRow keptSelection = null;
        for (FindingRow row : findings) {
            if (row.issue == activeIssue) {
                keptActive = row;
            }
            if (row.issue == selectedIssue) {
                keptSelection = row;
            }
        }
        boolean hadActive = activeRow != null;
        activeRow = keptActive;
        if (keptActive != null && !hasXmlPlace(keptActive.issue)) {
            keptActive.expanded = true;
        }
        WheelGlide.stop(table);
        table.getItems().setAll(rows);
        // The drawer measures the header separately and caps the initial list at five visible rows.
        double openingRows = rows.stream().limit(5)
            .mapToDouble(row -> row instanceof GroupRow ? GROUP_HEIGHT : ROW_HEIGHT).sum();
        table.prefHeightProperty().bind(ZOOM.multiply(openingRows));
        table.setPlaceholder(placeholder());
        if (keptSelection != null) {
            table.getSelectionModel().select(keptSelection);
        }
        // After a new run nothing is selected: a selected row means "this finding is on show", and
        // nothing opens until the user clicks a finding, presses an arrow or uses F8.
        if (hadActive && keptActive == null) {
            onFindingHidden.run();
        } else if (keptActive != null && hasXmlPlace(keptActive.issue)) {
            // Same finding, new position or out-of-date note: the card in the XML refreshes itself.
            onFindingShown.accept(view(keptActive));
        }
    }

    private Node placeholder() {
        switch (model.state()) {
            case NOT_RUN:
                return validationEmptyStateButton;
            case COULD_NOT_RUN:
                return couldNotRunPlaceholder();
            default:
                boolean clean = actionableIssues.isEmpty() && !isOutdated();
                Label empty = new Label(clean ? Messages.text("no.errors.or.warnings")
                    : actionableIssues.isEmpty() ? verdict().staleNote() + " · " + model.outdatedReason()
                        : Messages.text("no.findings.match.this.filter"));
                if (clean) {
                    empty.setGraphic(DesktopUi.zoomedIcon(DesktopUi.CHECK_ICON, DesktopUi.ICON_DEFAULT, "drawer-passed"));
                    empty.setGraphicTextGap(8);
                    empty.setTooltip(new Tooltip(runSummary));
                    empty.setAccessibleHelp(runSummary);
                }
                empty.setWrapText(true);
                empty.getStyleClass().add("validation-empty-message");
                return empty;
        }
    }

    /** "Why validation could not run": the cause, a retry, and the technical text in the same disclosure. */
    private Node couldNotRunPlaceholder() {
        Label heading = new Label(Messages.text("why.validation.could.not.run"));
        heading.getStyleClass().add("finding-code");
        Label message = new Label(model.couldNotRunSummary());
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.getStyleClass().add("finding-message");
        Button retry = new Button(Messages.text("retry.validation"));
        retry.getStyleClass().addAll("primary-action", "validate-action");
        retry.setOnAction(event -> validateAction.run());
        VBox box = new VBox(10, heading, message, retry);
        String technical = model.couldNotRunTechnical();
        if (technical != null && !technical.isBlank()) {
            box.getChildren().add(FindingCard.disclosure("", selectableText(technical), technicalOpen,
                () -> {
                    copyToClipboard(technical);
                    statusAction.accept(Messages.text("copied.the.technical.details.to.the.clipboard"));
                }, null));
        }
        box.setAlignment(Pos.TOP_LEFT);
        box.getStyleClass().addAll("finding-card", "finding-card-error", "finding-could-not-run");
        ScrollPane scroll = new ScrollPane(box);
        scroll.setFitToWidth(true);
        scroll.getStyleClass().add("validation-scroll");
        return scroll;
    }

    /**
     * One line of the table: a group header, or a finding with its severity icon, rule, message,
     * element and line; an expanded finding also carries its card under the line.
     */
    private final class RowCell extends ListCell<Row> {
        private final ContextMenu menu = new ContextMenu();
        private final SVGPath severityGlyph = zoomedIcon(WARNING_ICON, DesktopUi.ICON_DEFAULT, "validation-severity-icon");
        private final StackPane severityIcon = zoomedSize(new StackPane(severityGlyph), 16, 16);
        private final Label code = new Label();
        private final Label message = new Label();
        private final Tooltip messageTip = new Tooltip();
        private final Label element = new Label();
        private final Label missingTag = FindingCard.missingTag(false);
        private final HBox elementBox = new HBox(3, element, missingTag);
        private final Label line = new Label();
        private final HBox lineBox = new HBox(6, severityIcon, code, message, elementBox, line);
        private final VBox findingBox = new VBox(lineBox);
        private final Label groupLabel = new Label();
        private final HBox groupBox = new HBox(groupLabel);

        private RowCell() {
            MenuItem copyFinding = new MenuItem(Messages.text("copy.finding.ctrl.c"));
            copyFinding.setOnAction(event -> {
                if (getItem() instanceof FindingRow row) {
                    copyFinding(row.issue);
                }
            });
            MenuItem copyReport = new MenuItem(Messages.text("copy.report"));
            copyReport.textProperty().bind(copyReportItem.textProperty());
            copyReport.setOnAction(event -> copyReport());
            menu.getItems().setAll(copyFinding, copyReport);

            severityIcon.setMouseTransparent(true);
            severityIcon.getStyleClass().add("issue-severity");
            code.getStyleClass().add("issue-rule");
            responsiveWidth(code, 88, CODE_COLUMN, 0.16);
            code.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
            message.getStyleClass().add("issue-message");
            message.setMinWidth(0);
            message.setPrefWidth(0);
            message.setMaxWidth(Double.MAX_VALUE);
            message.setTextOverrun(OverrunStyle.ELLIPSIS);
            message.setTooltip(messageTip);
            messageTip.setWrapText(true);
            messageTip.setMaxWidth(560);
            HBox.setHgrow(message, Priority.ALWAYS);
            element.getStyleClass().add("issue-element");
            element.setMinWidth(0);
            element.setTextOverrun(OverrunStyle.ELLIPSIS);
            HBox.setHgrow(element, Priority.SOMETIMES);
            elementBox.setAlignment(Pos.CENTER_LEFT);
            elementColumn(elementBox);
            line.getStyleClass().add("issue-line");
            line.setAlignment(Pos.CENTER_RIGHT);
            responsiveWidth(line, 38, LINE_COLUMN, 0.08);
            lineBox.setAlignment(Pos.CENTER_LEFT);
            lineBox.getStyleClass().add("finding-line");
            fixedHeight(lineBox, ROW_HEIGHT);
            findingBox.setMinWidth(0);
            findingBox.setPrefWidth(0);

            groupLabel.getStyleClass().add("finding-group-label");
            groupBox.setAlignment(Pos.CENTER_LEFT);
            groupBox.getStyleClass().add("finding-group");
            fixedHeight(groupBox, GROUP_HEIGHT);
            groupBox.setMinWidth(0);
            groupBox.setPrefWidth(0);

            setPrefWidth(0);
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            setOnMousePressed(event -> {
                if (!isEmpty() && event.getButton() == MouseButton.PRIMARY && getItem() instanceof FindingRow row
                    && !isInsideCard(event.getTarget())) {
                    activate(row);
                }
            });
            setOnContextMenuRequested(event -> {
                if (!isEmpty() && getItem() instanceof FindingRow) {
                    table.getSelectionModel().select(getIndex());
                }
            });
        }

        private boolean isInsideCard(Object target) {
            return target instanceof Node node && DesktopUi.isInside(node, findingBox)
                && !DesktopUi.isInside(node, lineBox);
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            setText(null);
            getStyleClass().remove("finding-group-cell");
            if (empty || row == null) {
                setGraphic(null);
                setContextMenu(null);
                setAccessibleText(null);
                setMouseTransparent(false);
                return;
            }
            if (row instanceof GroupRow group) {
                groupLabel.setText(group.text());
                getStyleClass().add("finding-group-cell");
                setGraphic(groupBox);
                setContextMenu(null);
                setMouseTransparent(true);
                setAccessibleText(group.text());
                return;
            }
            setMouseTransparent(false);
            FindingRow finding = (FindingRow) row;
            ValidationIssue issue = finding.issue;
            severityGlyph.setContent(FindingCard.severityGlyph(issue.severity()).getContent());
            severityIcon.getStyleClass().removeAll("severity-info", "severity-warning", "severity-fatal");
            severityIcon.getStyleClass().add(ValidationUiPresentation.severityStyle(issue.severity()));
            code.setText(issue.code());
            code.setTooltip(new Tooltip(issue.code()));
            String clean = cleanMessage(issue);
            message.setText(clean);
            messageTip.setText(clean);
            Optional<MissingElementFinder.Missing> missing = missingOf(issue);
            String elementText = elementOf(issue);
            element.setText(elementText);
            element.setTooltip(new Tooltip(elementText));
            FindingCard.setMissingTagSeverity(missingTag, issue.warning());
            missingTag.setVisible(missing.isPresent());
            missingTag.setManaged(missing.isPresent());
            int lineNumber = lineOf(issue);
            line.setText(lineNumber > 0 ? Messages.text("ln.format", lineNumber) : NO_VALUE);
            findingBox.getChildren().setAll(lineBox);
            if (finding.expanded) {
                VBox card = FindingCard.forRow(view(finding),
                    new FindingCard.Actions(() -> { }, () -> { }, ValidationScreen.this::closeActive,
                        () -> copyFinding(issue)),
                    technicalOpen, ValidationScreen.this::relayoutRows);
                findingBox.getChildren().add(card);
            }
            setGraphic(findingBox);
            setContextMenu(menu);
            setAccessibleText(ValidationUiPresentation.rowAccessibleText(
                issue, NO_VALUE.equals(elementText) ? "" : elementText, missing.isPresent(), lineNumber));
        }
    }
}
