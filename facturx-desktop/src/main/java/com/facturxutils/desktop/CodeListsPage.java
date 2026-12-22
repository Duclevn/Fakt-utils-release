package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.desktop.CodeListCatalog.CodeList;
import com.facturxutils.desktop.CodeListCatalog.Column;
import com.facturxutils.desktop.CodeListCatalog.Detail;
import com.facturxutils.desktop.CodeListCatalog.Entry;
import com.facturxutils.desktop.CodeListCatalog.Facet;
import com.facturxutils.desktop.CodeListCatalog.Link;
import com.facturxutils.desktop.CodeListCatalog.State;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.application.Platform;
import javafx.beans.property.ReadOnlyStringWrapper;
import javafx.collections.FXCollections;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Cursor;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextArea;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.RowConstraints;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.util.Duration;

/**
 * Tools > Peppol code lists: the OpenPeppol eDEC code lists bundled with the application, one tab
 * per list, as a page under the top bar like About. Each tab has a search field (every word must
 * match, in any column or detail), a state filter, the list's own filters (category and community
 * of a document type, country of a scheme, scheme of a process), the table, and the details of the
 * selected row with copy buttons. A process named by a document type, and a document type that
 * uses a process, are links to the other tab. Close or Esc returns to the invoice. Nothing here
 * touches the network; the source link opens the browser only when clicked.
 */
final class CodeListsPage {
    private static final String ALL_STATES = Messages.text("all.states");
    private static final KeyCodeCombination COPY = new KeyCodeCombination(KeyCode.C, KeyCombination.SHORTCUT_DOWN);
    /** A filter set to something other than its "All …" entry: the chip takes the accent tint. */
    private static final PseudoClass FILTERING = PseudoClass.getPseudoClass("filtering");

    private final VBox page = new VBox(10);
    private final Button closeButton = new Button(Messages.text("close"));
    private final TabPane tabs = new TabPane();
    private final Map<String, CodeList> lists = new LinkedHashMap<>();
    /** Built when its tab is first selected: five tables at once held the window for a fifth of a second. */
    private final Map<String, ListPane> panes = new HashMap<>();

    CodeListsPage(Consumer<String> openLink, Runnable close) {
        page.getStyleClass().add("about-page");
        page.setMinSize(0, 0);

        Label title = new Label(Messages.text("peppol.code.lists"));
        title.getStyleClass().add("about-page-title");
        Label release = new Label(Messages.text("bundled.with.the.app.format", CodeListCatalog.VERSION, CodeListCatalog.RELEASE_DATE));
        release.getStyleClass().add("about-text");
        Hyperlink source = new Hyperlink("docs.peppol.eu");
        source.getStyleClass().add("about-link");
        source.setTooltip(new Tooltip(CodeListCatalog.SOURCE_URL));
        source.setOnAction(event -> openLink.accept(CodeListCatalog.SOURCE_URL));
        title.setMinWidth(Region.USE_PREF_SIZE);
        title.setTooltip(new Tooltip(release.getText()));
        HBox titles = new HBox(12, title, release, source);
        titles.setAlignment(Pos.BASELINE_LEFT);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label escHint = new Label(Messages.shortcut("@esc@"));
        escHint.getStyleClass().add("about-text");
        closeButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.CLOSE_ICON, DesktopUi.ICON_INLINE, "about-close-glyph")), 14, 14));
        closeButton.setContentDisplay(ContentDisplay.LEFT);
        closeButton.setAccessibleText(Messages.text("close.peppol.code.lists"));
        closeButton.setTooltip(new Tooltip(Messages.text("close.peppol.code.lists.esc")));
        closeButton.setOnAction(event -> close.run());
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        closeButton.getStyleClass().add("page-close-button");
        HBox header = new HBox(12, titles, spacer, escHint, closeButton);
        header.setAlignment(Pos.CENTER_LEFT);
        release.visibleProperty().bind(header.widthProperty().greaterThan(DesktopUi.interfaceZoom().multiply(820)));
        release.managedProperty().bind(release.visibleProperty());
        escHint.visibleProperty().bind(header.widthProperty().greaterThan(DesktopUi.interfaceZoom().multiply(500)));
        escHint.managedProperty().bind(escHint.visibleProperty());
        source.setMinWidth(Region.USE_PREF_SIZE);

        tabs.getStyleClass().addAll("workbench-tabs", "about-tabs", "code-lists-tabs");
        tabs.setTabClosingPolicy(TabPane.TabClosingPolicy.UNAVAILABLE);
        try {
            for (CodeList list : CodeListCatalog.load()) {
                lists.put(list.id(), list);
                Tab tab = new Tab(list.title() + " (" + list.entries().size() + ")");
                tab.setUserData(list.id());
                tabs.getTabs().add(tab);
            }
            selectedPane();
        } catch (RuntimeException exception) {
            Label failure = new Label(Messages.text("the.code.lists.could.not.be.read.format", Messages.detailedError(exception)));
            failure.setWrapText(true);
            failure.getStyleClass().add("about-text");
            tabs.getTabs().add(new Tab(Messages.text("code.lists"), failure));
        }
        tabs.getSelectionModel().selectedItemProperty().addListener((obs, was, now) -> {
            selectedPane();
            // The list left takes the focus with it, and the window would hand it to the top bar's search. The
            // tabs keep it when they have it, so the arrow keys go on from list to list.
            if (now != null && !tabs.isFocused()) {
                focusSearch();
            }
        });
        VBox.setVgrow(tabs, Priority.ALWAYS);
        // A TabPane clips what lies outside it, and a focused field draws its ring 1px outside its box, so a
        // search field flush with the pane lost the edges of its ring. The pane is 2px wider on each side and
        // pads its tabs and content by the same 2px (see .code-lists-tabs), so nothing moves.
        VBox.setMargin(tabs, new Insets(0, -2, 0, -2));
        page.getChildren().addAll(header, tabs);
    }

    Region node() {
        return page;
    }

    /** Focuses the selected list's search once the page is laid out (a just-added node cannot take focus yet). */
    void focusSearch() {
        Platform.runLater(() -> {
            ListPane pane = selectedPane();
            if (pane == null) {
                closeButton.requestFocus();
            } else {
                pane.search.requestFocus();
            }
        });
    }

    /** Ctrl+Tab and Ctrl+Shift+Tab: the next or previous list, wrapping around; its search takes the focus. */
    void selectAdjacentList(int step) {
        int count = tabs.getTabs().size();
        if (count < 2) {
            return;
        }
        int current = Math.max(0, tabs.getSelectionModel().getSelectedIndex());
        tabs.getSelectionModel().select(Math.floorMod(current + step, count));
    }

    /** Esc: a focused search with text is cleared first; true when that happened, so the page stays open. */
    boolean clearSearchOnEscape() {
        ListPane pane = selectedPane();
        if (pane != null && pane.search.isFocused() && !pane.search.getText().isEmpty()) {
            pane.search.clear();
            return true;
        }
        return false;
    }

    /** Shows {@code listId} filtered by {@code query}, and selects the row whose code is exactly the query. */
    void show(String listId, String query) {
        if (!lists.containsKey(listId)) {
            return;
        }
        for (Tab tab : tabs.getTabs()) {
            if (listId.equals(tab.getUserData())) {
                tabs.getSelectionModel().select(tab);
            }
        }
        selectedPane().showOnly(query);
    }

    /** The selected list, built now if this is its first time; null when the lists could not be read. */
    private ListPane selectedPane() {
        Tab tab = tabs.getSelectionModel().getSelectedItem();
        CodeList list = tab == null ? null : lists.get(String.valueOf(tab.getUserData()));
        if (list == null) {
            return null;
        }
        ListPane pane = panes.computeIfAbsent(list.id(), id -> new ListPane(list));
        if (tab.getContent() == null) {
            tab.setContent(pane.root);
        }
        return pane;
    }

    /** "All categories", "All communities", "All countries", "All schemes". */
    static String allLabel(String facet) {
        return switch (facet.toLowerCase(Locale.ROOT)) {
            case "category" -> Messages.text("category.all");
            case "community" -> Messages.text("community.all");
            case "scheme" -> Messages.text("scheme.all");
            case "country" -> Messages.text("all.countries");
            default -> throw new IllegalArgumentException(facet);
        };
    }

    /** One list: its filters, table and details. */
    private final class ListPane {
        private final CodeList list;
        private final VBox root = new VBox(10);
        /** Between the search and the filters, and between the table and the details. */
        private static final double GAP = DesktopUi.ZONE_GAP;

        private final javafx.beans.binding.DoubleBinding searchWidth;
        private final TextField search = new TextField();
        private final ComboBox<String> state = new ComboBox<>();
        private final List<ComboBox<String>> facetFilters = new ArrayList<>();
        private final Label count = new Label();
        private final Button clearFilters = DesktopUi.quietTextButton(DesktopUi.CLOSE_ICON, Messages.text("clear"), Messages.text("clear.the.search.and.filters"));
        private final FilteredList<Entry> rows;
        private final TableView<Entry> table = new TableView<>();
        private final VBox details = new VBox(12);

        ListPane(CodeList list) {
            this.list = list;
            rows = new FilteredList<>(FXCollections.observableArrayList(list.entries()));

            Label description = new Label(list.description());
            description.setWrapText(true);
            description.getStyleClass().add("about-text");

            search.setPromptText(Messages.text("search.format", list.title()));
            search.setAccessibleText(Messages.text("search.list", list.title()));
            search.setTooltip(new Tooltip(Messages.text("every.word.must.appear.in.a.column")));
            search.getStyleClass().addAll("tonal-search-field", "code-lists-search");
            search.setMaxWidth(Double.MAX_VALUE);
            search.textProperty().addListener((obs, was, now) -> refilter());
            // A text field takes its accessible name only from a label linked to it.
            Label searchName = hiddenLabelFor(search, Messages.text("search.list", list.title()));
            StackPane searchGlyph = zoomedSize(
                new StackPane(zoomedIcon(DesktopUi.SEARCH_ICON, DesktopUi.ICON_DEFAULT, "code-lists-search-glyph")), 16, 16);
            searchGlyph.setMouseTransparent(true);
            StackPane.setAlignment(searchGlyph, Pos.CENTER_LEFT);
            StackPane.setMargin(searchGlyph, new Insets(0, 0, 0, 9));
            StackPane searchBox = new StackPane(search, searchGlyph);
            searchBox.setMinWidth(0);

            searchWidth = root.widthProperty().divide(DesktopUi.interfaceZoom());
            state.getItems().setAll(ALL_STATES, State.ACTIVE.label(), State.DEPRECATED.label(), State.REMOVED.label());
            state.setValue(ALL_STATES);
            state.setAccessibleText(Messages.text("state"));
            configureFilter(state, "state", Messages.text("state"));
            state.valueProperty().addListener((obs, was, now) -> refilter());
            // A combo box, like a text field, takes its accessible name only from a linked label.
            HBox filters = new HBox(8, hiddenLabelFor(state, Messages.text("state")), state);
            filters.setAlignment(Pos.CENTER_LEFT);
            filters.setMinWidth(0);
            HBox.setHgrow(state, Priority.ALWAYS);
            for (Facet facet : list.facets()) {
                ComboBox<String> filter = new ComboBox<>();
                filter.getItems().add(allLabel(facet.key()));
                for (String value : list.facetValues(facet)) {
                    filter.getItems().add(CodeListCatalog.facetDisplay(facet, value));
                }
                filter.getSelectionModel().selectFirst();
                filter.setUserData(facet);
                filter.setAccessibleText(facet.label());
                // In a narrow window the filter shows only the start of its value.
                Tooltip whole = new Tooltip();
                whole.textProperty().bind(filter.valueProperty().map(value -> Messages.text("label.value", facet.label(), value)));
                filter.setTooltip(whole);
                configureFilter(filter, facet.key(), facet.label());
                filter.valueProperty().addListener((obs, was, now) -> refilter());
                facetFilters.add(filter);
                HBox.setHgrow(filter, Priority.ALWAYS);
                filters.getChildren().addAll(hiddenLabelFor(filter, facet.label()), filter);
            }
            clearFilters.setOnAction(event -> clearAll());
            count.getStyleClass().add("code-lists-count");
            count.setMinWidth(Region.USE_PREF_SIZE);
            // Keep the same space for filters across tabs. Below laptop widths let search give
            // up some room, then stack the two rows before the filters become indistinguishable.
            GridPane searchRow = twoThirds();
            searchRow.add(searchName, 0, 0);
            searchRow.add(searchBox, 0, 0);
            searchRow.add(filters, 1, 0);
            searchRow.setVgap(6);
            searchWidth.subscribe(value -> {
                double width = value.doubleValue();
                boolean stacked = width < 610;
                share(searchRow, stacked ? 1 : Math.min(2.0 / 3, 1 - 284 / (width - GAP)));
                GridPane.setColumnSpan(searchBox, stacked ? 2 : 1);
                GridPane.setConstraints(filters, stacked ? 0 : 1, stacked ? 1 : 0, stacked ? 2 : 1, 1);
            });
            searchRow.setMinHeight(Region.USE_PREF_SIZE);
            searchRow.getStyleClass().add("code-lists-filters");
            HBox.setHgrow(description, Priority.ALWAYS);
            description.setMaxWidth(Double.MAX_VALUE);
            clearFilters.setMinWidth(Region.USE_PREF_SIZE);
            HBox about = new HBox(8, description, clearFilters, count);
            about.setAlignment(Pos.CENTER_LEFT);

            for (Column column : list.columns()) {
                TableColumn<Entry, String> tableColumn = new TableColumn<>(column.header());
                tableColumn.setCellValueFactory(cell -> new ReadOnlyStringWrapper(cell.getValue().cell(column.key())));
                tableColumn.setPrefWidth(column.width());
                boolean first = table.getColumns().isEmpty();
                if ("state".equals(column.key())) {
                    tableColumn.setCellFactory(ignored -> new StateCell());
                } else {
                    tableColumn.setCellFactory(ignored -> new TextCell(column.monospace(), first));
                }
                table.getColumns().add(tableColumn);
            }
            // Clicking a header sorts the shown rows; a click on no header keeps the lists' own order.
            SortedList<Entry> sorted = new SortedList<>(rows);
            sorted.comparatorProperty().bind(table.comparatorProperty());
            table.setItems(sorted);
            table.setColumnResizePolicy(TableView.CONSTRAINED_RESIZE_POLICY_FLEX_LAST_COLUMN);
            Label noMatch = new Label(Messages.text("no.row.matches.the.search.and.filters"));
            noMatch.getStyleClass().add("code-lists-placeholder");
            table.setPlaceholder(noMatch);
            table.setAccessibleText(list.title());
            table.getStyleClass().add("code-lists-table");
            table.getSelectionModel().selectedItemProperty().addListener((obs, was, now) -> showDetails(now));
            table.setOnKeyPressed(event -> {
                Entry selected = table.getSelectionModel().getSelectedItem();
                if (selected != null && COPY.match(event)) {
                    DesktopUi.copyToClipboard(selected.code());
                    event.consume();
                }
            });

            details.getStyleClass().addAll("about-content", "code-lists-details");
            ScrollPane detailScroll = new ScrollPane(details);
            detailScroll.setFitToWidth(true);
            detailScroll.getStyleClass().add("about-scroll");
            VBox detailCard = new VBox(detailScroll);
            VBox.setVgrow(detailScroll, Priority.ALWAYS);
            detailCard.getStyleClass().add("about-card");
            detailCard.setMinWidth(0);
            VBox tableCard = new VBox(table);
            VBox.setVgrow(table, Priority.ALWAYS);
            tableCard.getStyleClass().addAll("about-card", "code-lists-table-card");
            DesktopUi.roundCorners(tableCard, 8);
            tableCard.setMinWidth(0);

            // Align the table with the search when there is room for the normal split;
            // dragging the gap changes the columns' shares.
            GridPane body = twoThirds();
            RowConstraints bodyRow = new RowConstraints();
            bodyRow.setVgrow(Priority.ALWAYS);
            bodyRow.setMinHeight(0);
            body.getRowConstraints().add(bodyRow);
            body.add(tableCard, 0, 0);
            body.add(detailCard, 1, 0);
            body.add(gap(body), 1, 0);
            body.setMinHeight(0);
            VBox.setVgrow(body, Priority.ALWAYS);

            root.getChildren().addAll(searchRow, about, body);
            refilter();
        }

        private void configureFilter(ComboBox<String> box, String key, String name) {
            box.getStyleClass().add("code-lists-filter");
            // Leave more space for the two longer facet labels than for State.
            if (key.equals("community")) {
                box.setStyle("-fx-pref-width: 2.75em;");
            } else if (!key.equals("state")) {
                box.setStyle("-fx-pref-width: 1.35em;");
            }
            box.setButtonCell(new javafx.scene.control.ListCell<>() {
                {
                    searchWidth.addListener(obs -> showValue());
                }

                @Override
                protected void updateItem(String value, boolean empty) {
                    super.updateItem(value, empty);
                    showValue();
                }

                private void showValue() {
                    boolean concise = searchWidth.get() < 1240
                        && box.getItems().getFirst().equals(getItem());
                    setText(isEmpty() ? null : concise ? name : getItem());
                }
            });
        }

        /** A row of two columns: two thirds of the page and the last third. */
        private static GridPane twoThirds() {
            GridPane grid = new GridPane();
            grid.setHgap(GAP);
            grid.getColumnConstraints().addAll(new ColumnConstraints(), new ColumnConstraints());
            share(grid, 2.0 / 3);
            return grid;
        }

        private static void share(GridPane grid, double first) {
            grid.getColumnConstraints().get(0).setPercentWidth(100 * first);
            grid.getColumnConstraints().get(1).setPercentWidth(100 * (1 - first));
        }

        /** The gap between the table and the details: it draws nothing, and dragging it resizes both. */
        private static Region gap(GridPane body) {
            Region gap = new Region();
            gap.setMinWidth(GAP);
            gap.setMaxWidth(GAP);
            gap.setTranslateX(-GAP);
            gap.setCursor(Cursor.H_RESIZE);
            gap.getStyleClass().add("code-lists-gap");
            gap.setPickOnBounds(true);
            GridPane.setHalignment(gap, HPos.LEFT);
            double[] grabbed = new double[1];
            gap.setOnMousePressed(event -> grabbed[0] = event.getX());
            gap.setOnMouseDragged(event -> {
                double tableWidth = body.sceneToLocal(event.getSceneX(), event.getSceneY()).getX() - grabbed[0];
                share(body, Math.clamp(tableWidth / (body.getWidth() - GAP), 0.2, 0.8));
            });
            return gap;
        }

        void showOnly(String query) {
            resetFilters();
            search.setText(query);
            for (Entry entry : table.getItems()) {
                if (entry.code().equals(query)) {
                    table.getSelectionModel().select(entry);
                    table.scrollTo(entry);
                    break;
                }
            }
            // After the focus a change of list gives to the search.
            Platform.runLater(table::requestFocus);
        }

        private void resetFilters() {
            state.setValue(ALL_STATES);
            for (ComboBox<String> filter : facetFilters) {
                filter.getSelectionModel().selectFirst();
            }
        }

        private void clearAll() {
            resetFilters();
            search.clear();
            search.requestFocus();
        }

        private void refilter() {
            Entry selected = table.getSelectionModel().getSelectedItem();
            String query = search.getText();
            String wantedState = state.getValue();
            WheelGlide.stop(table);
            rows.setPredicate(entry -> {
                if (wantedState != null && !ALL_STATES.equals(wantedState)
                    && !entry.state().label().equals(wantedState)) {
                    return false;
                }
                for (ComboBox<String> filter : facetFilters) {
                    Facet facet = (Facet) filter.getUserData();
                    if (filter.getSelectionModel().getSelectedIndex() > 0
                        && !CodeListCatalog.facetDisplay(facet, entry.cell(facet.key())).equals(filter.getValue())) {
                        return false;
                    }
                }
                return CodeListCatalog.matches(entry, query);
            });
            count.setText(rows.size() == list.entries().size()
                ? Messages.text("rows", Integer.toString(list.entries().size()))
                : Messages.text("rows.filtered", rows.size(), list.entries().size()));
            boolean filtering = !search.getText().isBlank();
            state.pseudoClassStateChanged(FILTERING, wantedState != null && !ALL_STATES.equals(wantedState));
            filtering |= wantedState != null && !ALL_STATES.equals(wantedState);
            for (ComboBox<String> filter : facetFilters) {
                boolean narrowed = filter.getSelectionModel().getSelectedIndex() > 0;
                filter.pseudoClassStateChanged(FILTERING, narrowed);
                filtering |= narrowed;
            }
            clearFilters.setVisible(filtering);
            clearFilters.setManaged(filtering);
            if (selected != null && rows.contains(selected)) {
                table.getSelectionModel().select(selected);
            } else if (!table.getItems().isEmpty()) {
                table.getSelectionModel().select(0);
            } else {
                table.getSelectionModel().clearSelection();
                showDetails(null);
            }
        }

        private void showDetails(Entry entry) {
            details.getChildren().clear();
            if (entry == null) {
                Label empty = new Label(Messages.text("select.a.row.to.see.its.details"));
                empty.getStyleClass().add("about-text");
                details.getChildren().add(empty);
                return;
            }
            Label name = new Label(entry.name());
            name.setWrapText(true);
            name.getStyleClass().add("code-lists-detail-title");

            Label meaning = new Label(entry.state().meaning());
            meaning.setWrapText(true);
            meaning.getStyleClass().add("about-text");
            HBox stateLine = new HBox(8, stateBadge(entry.state()), meaning);
            stateLine.setAlignment(Pos.CENTER_LEFT);
            VBox heading = new VBox(6, name, stateLine);

            // The code on a grey well: the one value a user comes for, whole and selectable.
            TextArea code = DesktopUi.selectableText(entry.code());
            code.getStyleClass().addAll("code-lists-code", "code-lists-mono");
            code.setAccessibleText(Messages.text("code"));
            HBox.setHgrow(code, Priority.ALWAYS);
            Button copyCode = copyButton(entry.code(), Messages.text("copy.the.code.ctrl.c.in.the"));
            HBox codeWell = new HBox(8, hiddenLabelFor(code, Messages.text("code")), code, copyCode);
            codeWell.setAlignment(Pos.CENTER_LEFT);
            codeWell.getStyleClass().add("code-lists-code-well");

            VBox fields = new VBox(10);
            for (Detail detail : entry.details()) {
                if (detail.monospace() && detail.links().isEmpty() && detail.value().equals(entry.code())) {
                    continue;   // the well above shows it, with its own Copy
                }
                fields.getChildren().add(detailField(detail));
            }
            details.getChildren().setAll(heading, codeWell);
            if (!fields.getChildren().isEmpty()) {
                details.getChildren().add(fields);
            }
        }

        /** One detail: its label above its value, as in the Peppol lookup; a code value has a Copy on the label line. */
        private Region detailField(Detail detail) {
            Label key = new Label(detail.label());
            key.getStyleClass().add("code-lists-key");
            key.setWrapText(true);
            Region value = detailValue(detail);
            if (value instanceof TextArea area) {
                key.setLabelFor(area);
            }
            HBox keyLine = new HBox(6, key);
            keyLine.setAlignment(Pos.CENTER_LEFT);
            keyLine.getStyleClass().add("code-lists-key-line");
            if (detail.monospace() && detail.links().isEmpty()) {
                Region spacer = new Region();
                HBox.setHgrow(spacer, Priority.ALWAYS);
                keyLine.getChildren().addAll(spacer, copyButton(detail.value(), Messages.text("copy.format", detail.label())));
            }
            return new VBox(1, keyLine, value);
        }

        private Region detailValue(Detail detail) {
            if (!detail.links().isEmpty()) {
                VBox links = new VBox(4);
                for (Link link : detail.links()) {
                    Hyperlink hyperlink = new Hyperlink(link.text());
                    hyperlink.setWrapText(true);
                    hyperlink.getStyleClass().add("code-lists-link");
                    if (detail.monospace()) {
                        hyperlink.getStyleClass().add("code-lists-mono");
                    }
                    ListPane target = panes.get(link.listId());
                    hyperlink.setTooltip(new Tooltip(Messages.text("show.list", target == null ? Messages.text("its.list") : target.list.title())));
                    hyperlink.setOnAction(event -> show(link.listId(), link.query()));
                    links.getChildren().add(hyperlink);
                }
                return links;
            }
            TextArea value = DesktopUi.selectableText(detail.value());
            value.getStyleClass().add("code-lists-value");
            if (detail.monospace()) {
                value.getStyleClass().add("code-lists-mono");
            }
            return value;
        }
    }

    private static Label hiddenLabelFor(javafx.scene.Node field, String name) {
        Label label = new Label(name);
        label.setLabelFor(field);
        label.setVisible(false);
        label.setManaged(false);
        return label;
    }

    /** An icon-only Copy: the copy glyph turns into a check for a moment once the value is on the clipboard. */
    private static Button copyButton(String value, String description) {
        SVGPath glyph = zoomedIcon(DesktopUi.COPY_ICON, DesktopUi.ICON_INLINE, "code-lists-copy-glyph");
        StackPane icon = zoomedSize(new StackPane(glyph), 14, 14);
        icon.setMouseTransparent(true);
        Button copy = new Button();
        copy.setGraphic(icon);
        zoomedSize(copy, 24, 24);
        copy.getStyleClass().add("code-lists-copy-button");
        Tooltip tooltip = new Tooltip(description);
        copy.setTooltip(tooltip);
        copy.setAccessibleText(description);
        PauseTransition copied = new PauseTransition(Duration.millis(1500));
        copied.setOnFinished(event -> {
            glyph.setContent(DesktopUi.COPY_ICON);
            copy.getStyleClass().remove("code-lists-copied");
            tooltip.setText(description);
        });
        copy.setOnAction(event -> {
            DesktopUi.copyToClipboard(value);
            glyph.setContent(DesktopUi.CHECK_ICON);
            if (!copy.getStyleClass().contains("code-lists-copied")) {
                copy.getStyleClass().add("code-lists-copied");
            }
            tooltip.setText(Messages.text("copied"));
            copied.playFromStart();
        });
        return copy;
    }

    private static Label stateBadge(State state) {
        Label badge = new Label(state.label());
        badge.getStyleClass().addAll("code-lists-state", "code-lists-state-" + state.name().toLowerCase(Locale.ROOT));
        badge.setMinWidth(Region.USE_PREF_SIZE);
        return badge;
    }

    /**
     * The state column: a deprecated or removed code as a small tinted badge, whose word carries it, not only the
     * tint. Most codes are active, so an active one shows nothing and the exceptions stand out.
     */
    private static final class StateCell extends TableCell<Entry, String> {
        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            setText(null);
            if (empty || getTableRow() == null || getTableRow().getItem() == null
                || getTableRow().getItem().state() == State.ACTIVE) {
                setGraphic(null);
                return;
            }
            setGraphic(stateBadge(getTableRow().getItem().state()));
        }
    }

    /** A text cell; the first column reads in the main ink, the others in the quieter value ink. */
    private static final class TextCell extends TableCell<Entry, String> {
        TextCell(boolean monospace, boolean primary) {
            if (primary) {
                getStyleClass().add("code-lists-primary-cell");
            }
            if (monospace) {
                getStyleClass().add("code-lists-mono");
            }
        }

        @Override
        protected void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty ? null : item);
        }
    }
}
