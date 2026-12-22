package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.isInside;

import com.facturxutils.desktop.PaletteSearch.Result;
import com.facturxutils.desktop.PaletteSearch.Row;
import java.util.function.Supplier;
import javafx.beans.binding.Bindings;
import javafx.css.PseudoClass;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * Ctrl+Shift+P: one field over the window that finds and runs every command, searches the bundled code
 * lists (#) and starts a Peppol lookup (@). {@link PaletteSearch} decides the rows.
 *
 * <p>The field keeps the focus while the arrows move through the rows; Tab moves the focus into the list
 * and back, so a screen reader can read the rows too. Closing gives the focus back before a command runs,
 * so the command acts from where the user was. A press outside closes it. All methods run on the JavaFX
 * application thread.
 */
final class CommandPalette {
    static final KeyCodeCombination SHORTCUT = new KeyCodeCombination(
        KeyCode.P, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
    static final String NAME = Messages.text("command.palette");
    private static final PseudoClass UNAVAILABLE = PseudoClass.getPseudoClass("unavailable");
    private static final int VISIBLE_ROWS = 10;
    /** In steps of 4px a row is whole device pixels at 125, 150 and 175 %, so rows that fit never scroll. */
    private static final int ROW_HEIGHT_STEP = 4;
    private static final int ROW_HEIGHT_STEPS = 7;

    private final PaletteSearch search;
    /** Where the focus goes when the control that had it is gone. */
    private final Supplier<Node> fallbackFocus;
    private final StackPane layer = new StackPane();
    private final TextField field = new TextField();
    private final ListView<Row> list = BoundedAccessibleListSkin.listView();
    private final Label message = new Label();
    private final VBox panel;
    private Node returnFocus;
    /** The row at the top of the list, so the arrows scroll it no more than needed. */
    private int firstRow;

    CommandPalette(PaletteSearch search, Supplier<Node> fallbackFocus) {
        this.search = search;
        this.fallbackFocus = fallbackFocus;

        field.setPromptText(Messages.text("type.a.command.for.a.peppol.code"));
        field.getStyleClass().add("command-palette-field");
        field.textProperty().addListener((obs, was, now) -> refresh());
        // A text field takes its accessible name only from a label linked to it.
        Label name = new Label(NAME);
        name.setLabelFor(field);
        name.setVisible(false);
        name.setManaged(false);

        list.setCellFactory(view -> new RowCell());
        list.setAccessibleText(Messages.text("commands"));
        list.getStyleClass().add("command-palette-list");
        list.fixedCellSizeProperty().bind(Bindings.createDoubleBinding(
            () -> (double) ROW_HEIGHT_STEP * Math.round(ROW_HEIGHT_STEPS * DesktopUi.interfaceZoom().get()),
            DesktopUi.interfaceZoom()));
        list.prefHeightProperty().bind(Bindings.min(VISIBLE_ROWS, Bindings.size(list.getItems()))
            .multiply(list.fixedCellSizeProperty()));
        list.setMinHeight(0);
        message.setWrapText(true);
        message.getStyleClass().add("command-palette-message");
        Label keys = new Label(Messages.text("choose.enter.run.esc.close"));
        keys.getStyleClass().add("command-palette-keys");
        panel = new VBox(name, field, list, message, keys);
        panel.setMaxHeight(Region.USE_PREF_SIZE);
        panel.getStyleClass().add("command-palette");

        layer.getChildren().setAll(panel);
        StackPane.setAlignment(panel, Pos.TOP_CENTER);
        layer.getStyleClass().add("command-palette-layer");
        layer.setVisible(false);
        layer.setManaged(false);
        layer.addEventHandler(MouseEvent.MOUSE_PRESSED, event -> {
            if (event.getTarget() == layer) {
                close();
            }
            event.consume();
        });
        layer.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        // A shortcut of the window behind (Ctrl+S, F5, Alt+F) must not run while the palette is in front.
        layer.addEventHandler(KeyEvent.KEY_PRESSED, KeyEvent::consume);
        layer.sceneProperty().addListener((obs, was, scene) -> {
            if (scene != null) {
                scene.focusOwnerProperty().addListener((focusObs, previous, owner) -> {
                    if (isOpen() && owner != null && !isInside(owner, layer)) {
                        hide();
                    }
                });
            }
        });
    }

    /** The layer over the window's content; it is hidden and takes no input until the palette opens. */
    StackPane node() {
        return layer;
    }

    TextField field() {
        return field;
    }

    ListView<Row> list() {
        return list;
    }

    boolean isOpen() {
        return layer.isVisible();
    }

    void toggle() {
        if (isOpen()) {
            close();
        } else {
            open();
        }
    }

    private void open() {
        returnFocus = layer.getScene().getFocusOwner();
        field.clear();
        // The commands' states may have changed since the palette was last open.
        refresh();
        layer.setManaged(true);
        layer.setVisible(true);
        Motion.enter(panel, 0, -4);
        field.requestFocus();
    }

    /** Closes the palette and puts the focus back where it was. */
    void close() {
        if (!isOpen()) {
            return;
        }
        Node target = returnFocus;
        hide();
        if (target == null || target.getScene() != layer.getScene() || !target.isVisible() || target.isDisabled()) {
            target = fallbackFocus.get();
        }
        if (target != null) {
            target.requestFocus();
        }
    }

    private void hide() {
        returnFocus = null;
        layer.setVisible(false);
        layer.setManaged(false);
    }

    private void refresh() {
        Result result = search.find(field.getText());
        WheelGlide.stop(list);
        list.getItems().setAll(result.rows());
        boolean none = result.rows().isEmpty();
        message.setText(result.message());
        message.setVisible(none);
        message.setManaged(none);
        list.setVisible(!none);
        list.setManaged(!none);
        if (none) {
            field.setAccessibleHelp(result.message());
        } else {
            select(0);
        }
    }

    private void keyPressed(KeyEvent event) {
        switch (event.getCode()) {
            case ESCAPE -> close();
            case ENTER -> run(list.getSelectionModel().getSelectedItem());
            case DOWN -> move(1);
            case UP -> move(-1);
            case PAGE_DOWN -> select(Math.min(list.getItems().size() - 1, selected() + VISIBLE_ROWS));
            case PAGE_UP -> select(Math.max(0, selected() - VISIBLE_ROWS));
            case TAB -> {
                if (layer.getScene().getFocusOwner() == field && !list.getItems().isEmpty()) {
                    list.requestFocus();
                } else {
                    field.requestFocus();
                    field.end();
                }
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    private int selected() {
        return list.getSelectionModel().getSelectedIndex();
    }

    private void move(int step) {
        int count = list.getItems().size();
        if (count > 0) {
            select(Math.floorMod(selected() + step, count));
        }
    }

    private void select(int index) {
        if (index < 0 || index >= list.getItems().size()) {
            return;
        }
        list.getSelectionModel().clearAndSelect(index);
        firstRow = Math.max(index - VISIBLE_ROWS + 1, Math.min(index, firstRow));
        list.scrollTo(firstRow);
        // The focus stays in the field while the arrows move, so the field carries the row in words.
        field.setAccessibleHelp(list.getItems().get(index).spoken());
    }

    /** A row that cannot run stays, with its reason in view. */
    private void run(Row row) {
        if (row == null || !row.available()) {
            return;
        }
        close();
        row.run().run();
    }

    /** The command or code at the left; its list or reason, and its shortcut, at the right. */
    private final class RowCell extends ListCell<Row> {
        private final Label title = new Label();
        private final Label detail = new Label();
        private final Label shortcut = new Label();
        private final HBox line = new HBox(12);

        RowCell() {
            title.getStyleClass().add("command-palette-title");
            detail.getStyleClass().add("command-palette-detail");
            shortcut.getStyleClass().add("command-palette-shortcut");
            Region space = new Region();
            HBox.setHgrow(space, Priority.ALWAYS);
            shortcut.setMinWidth(Region.USE_PREF_SIZE);
            line.getChildren().setAll(title, space, detail, shortcut);
            line.setAlignment(Pos.CENTER_LEFT);
            // The row takes the list's width, so a long name is shortened instead of scrolling sideways.
            setPrefWidth(0);
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY) {
                    run(getItem());
                }
            });
        }

        @Override
        protected void updateItem(Row row, boolean empty) {
            super.updateItem(row, empty);
            boolean shown = !empty && row != null;
            pseudoClassStateChanged(UNAVAILABLE, shown && !row.available());
            setAccessibleText(shown ? row.spoken() : null);
            setGraphic(shown ? line : null);
            if (shown) {
                title.setText(row.title());
                detail.setText(row.available() ? row.detail() : row.reason());
                // The name of a command is never shortened for its reason; a code's long name is for its list.
                title.setMinWidth(row.detail().isEmpty() ? Region.USE_PREF_SIZE : 0);
                detail.setMinWidth(row.detail().isEmpty() ? 0 : Region.USE_PREF_SIZE);
                shortcut.setText(row.shortcut());
                shortcut.setVisible(!row.shortcut().isEmpty());
                shortcut.setManaged(!row.shortcut().isEmpty());
            }
        }
    }
}
