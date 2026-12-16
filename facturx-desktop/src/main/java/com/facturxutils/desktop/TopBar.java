package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.SEARCH_ICON;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.application.ColorScheme;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.CheckMenuItem;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Menu;
import javafx.scene.control.MenuBar;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.HeaderBar;
import javafx.scene.layout.HeaderDragType;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javafx.scene.paint.LinearGradient;
import javafx.stage.Stage;

/**
 * The File, Tools and About menus and Peppol search field share the window header
 * on platforms with extended window support. The document row below holds the
 * invoice name, profile and saved state. Invoice actions call back into the application
 * for its busy-state and strict-save checks.
 *
 * <p>The lookup field sends nothing by itself. Enter hands its text to the
 * submit action, which opens the lookup panel with the text in the panel's own
 * field and, for non-blank text, runs the one explicit live lookup of a participant
 * ID or the Peppol Directory search for other text. The field stays in the bar
 * while the panel is open, and the two always hold the same text. All
 * methods run on the JavaFX application thread.
 */
final class TopBar {
    static final KeyCodeCombination SAVE_AS_SHORTCUT = new KeyCodeCombination(
        KeyCode.S, KeyCombination.SHORTCUT_DOWN, KeyCombination.SHIFT_DOWN);
    static final KeyCodeCombination LOOKUP_SHORTCUT = new KeyCodeCombination(
        KeyCode.L, KeyCombination.SHORTCUT_DOWN);

    /** Window width, at 100% interface zoom, below which the lookup field collapses to a magnifier. */
    static final double COMPACT_BREAKPOINT = 760;

    private final HBox bar;
    private final Region leftSpacer = new Region();
    private final Region rightSpacer = new Region();
    /** On a Mac, File, Tools and About are in the menu bar at the top of the screen, as in every Mac app. */
    private final boolean mac;
    private HeaderBar header;
    private Stage headerStage;
    /** The bar's surface: the falling snow and the lying snow of the Christmas appearance under the controls. */
    private final StackPane root;
    /** Wide enough for the Christmas pines and bells beside the search field. */
    private final SimpleBooleanProperty roomForDecor = new SimpleBooleanProperty(true);
    private final MenuBar menuBar = new MenuBar();
    private final MenuItem openItem = new MenuItem("Open");
    private final MenuItem newTestInvoiceItem = new MenuItem("New test invoice (beta)");
    private final MenuItem saveItem = new MenuItem("Save changes");
    private final MenuItem saveAsItem = new MenuItem("Save as");
    private final MenuItem closeItem = new MenuItem("Close invoice");
    private final MenuItem lookupItem = new MenuItem("Peppol lookup");
    private final MenuItem anonymizeItem = new MenuItem("Save anonymized copy");
    private final MenuItem codeListsItem = new MenuItem("Peppol code lists");
    private final MenuItem paletteItem = new MenuItem("Command palette");
    private final TextField lookupField = new TextField();
    private final Button lookupButton = new Button("Peppol lookup");
    private final MenuButton themeButton = new MenuButton();
    /** Holds the theme button and, under High Contrast, its tooltip: a disabled control shows none of its own. */
    private final StackPane themeBox = new StackPane(themeButton);
    private final Tooltip highContrastTip = new Tooltip("High Contrast is on in Windows");
    private final StackPane lookupBox;
    private boolean compact;
    private boolean expanded;

    TopBar(ObjectProperty<DesktopTheme> theme, BooleanProperty fallingSnow, Runnable open, Runnable newTestInvoice,
        Runnable save, Runnable saveAs, Runnable closeInvoice, Runnable showLookup, Runnable anonymize,
        Runnable codeLists, Runnable commandPalette, Runnable checkForUpdates, Runnable about, Runnable exit, Consumer<String> submitLookup) {
        this(System.getProperty("os.name", "").startsWith("Mac"), theme, fallingSnow, open, newTestInvoice, save, saveAs,
            closeInvoice, showLookup, anonymize, codeLists, commandPalette, checkForUpdates, about, exit, submitLookup);
    }

    TopBar(boolean mac, ObjectProperty<DesktopTheme> theme, BooleanProperty fallingSnow, Runnable open, Runnable newTestInvoice,
        Runnable save, Runnable saveAs, Runnable closeInvoice, Runnable showLookup, Runnable anonymize,
        Runnable codeLists, Runnable commandPalette, Runnable checkForUpdates, Runnable about, Runnable exit, Consumer<String> submitLookup) {
        this.mac = mac;
        openItem.setAccelerator(new KeyCodeCombination(KeyCode.O, KeyCombination.SHORTCUT_DOWN));
        newTestInvoiceItem.setAccelerator(FacturxDesktopApp.NEW_TEST_INVOICE_SHORTCUT);
        saveItem.setAccelerator(new KeyCodeCombination(KeyCode.S, KeyCombination.SHORTCUT_DOWN));
        saveAsItem.setAccelerator(SAVE_AS_SHORTCUT);
        lookupItem.setAccelerator(LOOKUP_SHORTCUT);
        paletteItem.setAccelerator(CommandPalette.SHORTCUT);
        openItem.setOnAction(event -> runFromMenu(open));
        newTestInvoiceItem.setOnAction(event -> runFromMenu(newTestInvoice));
        saveItem.setOnAction(event -> runFromMenu(save));
        saveAsItem.setOnAction(event -> runFromMenu(saveAs));
        closeItem.setOnAction(event -> runFromMenu(closeInvoice));
        lookupItem.setOnAction(event -> runFromMenu(showLookup));
        anonymizeItem.setOnAction(event -> runFromMenu(anonymize));
        codeListsItem.setOnAction(event -> runFromMenu(codeLists));
        paletteItem.setOnAction(event -> runFromMenu(commandPalette));
        MenuItem updatesItem = new MenuItem("Check for updates");
        updatesItem.setOnAction(event -> runFromMenu(checkForUpdates));
        MenuItem aboutItem = new MenuItem("About Fakt-utils");
        aboutItem.setOnAction(event -> runFromMenu(about));
        MenuItem exitItem = new MenuItem("Exit");
        exitItem.setOnAction(event -> runFromMenu(exit));
        // Plain text menus (File, Tools, About) with Alt+F, Alt+T and Alt+A; while one is open,
        // moving over a neighbour opens that one, which the MenuBar does by itself.
        Menu fileMenu = new Menu("_File");
        fileMenu.getItems().setAll(
            openItem, newTestInvoiceItem, saveItem, saveAsItem,
            new SeparatorMenuItem(),
            closeItem);
        // The Mac's own app menu has Quit, which asks about unsaved changes like the window's close button.
        if (!mac) {
            fileMenu.getItems().addAll(new SeparatorMenuItem(), exitItem);
        }
        Menu toolsMenu = new Menu("_Tools");
        toolsMenu.getItems().setAll(paletteItem, new SeparatorMenuItem(), lookupItem, codeListsItem,
            new SeparatorMenuItem(), anonymizeItem,
            new SeparatorMenuItem(), appearanceMenu(theme, fallingSnow));
        Menu aboutMenu = new Menu("_About");
        aboutMenu.getItems().setAll(updatesItem, aboutItem);
        menuBar.getMenus().setAll(fileMenu, toolsMenu, aboutMenu);
        menuBar.setUseSystemMenuBar(mac);
        // It stays in the bar, where JavaFX needs it, and takes no room there.
        menuBar.setManaged(!mac);
        menuBar.setMinWidth(Region.USE_PREF_SIZE);
        menuBar.setMaxWidth(Region.USE_PREF_SIZE);
        menuBar.getStyleClass().add("top-bar-menu-bar");

        lookupField.setPromptText("Search Peppol: name, VAT or participant ID…");
        lookupField.setAccessibleText("Search Peppol");
        lookupField.setAccessibleHelp(LookupPage.FIELD_HELP);
        lookupField.setTooltip(new Tooltip("Search Peppol: a name, a VAT number or a participant ID (Ctrl+L)"));
        lookupField.getStyleClass().add("top-bar-lookup-field");
        lookupField.setOnAction(event -> submitLookup.accept(lookupField.getText()));
        lookupField.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && compact && lookupField.getText().isBlank()) {
                expanded = false;
                updateLookupControls();
            }
        });
        Label magnifier = new Label();
        magnifier.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(SEARCH_ICON, DesktopUi.ICON_DEFAULT, "top-bar-lookup-glyph")), 16, 16));
        magnifier.setMouseTransparent(true);
        // A text field takes its accessible name only from a label linked to it.
        Label lookupName = new Label("Search Peppol");
        lookupName.setLabelFor(lookupField);
        lookupName.setVisible(false);
        lookupName.setManaged(false);
        lookupBox = new StackPane(lookupField, magnifier, lookupName);
        StackPane.setAlignment(magnifier, Pos.CENTER_LEFT);
        StackPane.setMargin(magnifier, new Insets(0, 0, 0, 9));
        lookupBox.getStyleClass().add("top-bar-lookup");
        lookupField.setMaxWidth(Double.MAX_VALUE);

        lookupButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(SEARCH_ICON, DesktopUi.ICON_DEFAULT, "top-bar-lookup-glyph")), 18, 18));
        lookupButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        lookupButton.setAccessibleText("Peppol lookup");
        lookupButton.setAccessibleHelp("Shows the Peppol search field");
        lookupButton.setTooltip(new Tooltip("Search Peppol (Ctrl+L)"));
        lookupButton.getStyleClass().add("top-bar-lookup-button");
        lookupButton.setOnAction(event -> focusLookup());

        // Beside the window buttons, where apps and sites usually keep it: one click shows the four themes.
        themeButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        themeButton.setPopupSide(Side.BOTTOM);
        themeButton.setMinWidth(Region.USE_PREF_SIZE);
        themeButton.getStyleClass().add("top-bar-theme-button");
        themeButton.getItems().setAll(themeItems(theme));
        themeBox.setMinWidth(Region.USE_PREF_SIZE);
        themeBox.setMaxHeight(Region.USE_PREF_SIZE);
        Runnable refreshTheme = () -> updateThemeButton(theme.get(), HighContrastMode.active().get());
        refreshTheme.run();
        theme.addListener(obs -> refreshTheme.run());
        HighContrastMode.active().addListener(obs -> refreshTheme.run());

        // The lookup field sits in the middle of the window, VS Code style (centreSearch).
        HBox.setHgrow(leftSpacer, Priority.ALWAYS);
        HBox.setHgrow(rightSpacer, Priority.ALWAYS);
        leftSpacer.setMinWidth(0);
        rightSpacer.setMinWidth(0);
        // Christmas: two frosted pines and two gold bells frame the search field. They take no input and
        // give way when the bar is narrow or the field is hidden (the lookup panel is open).
        Node trees = ChristmasDecor.barTrees();
        Node bells = ChristmasDecor.barBells();
        for (Node decor : List.of(trees, bells)) {
            decor.visibleProperty().unbind();
            decor.managedProperty().unbind();
            var shown = ChristmasDecor.active().and(roomForDecor).and(lookupBox.visibleProperty());
            decor.visibleProperty().bind(shown);
            decor.managedProperty().bind(shown);
        }
        bar = new HBox(8, menuBar, leftSpacer, trees, lookupBox, lookupButton, bells, rightSpacer, themeBox) {
            @Override
            protected void layoutChildren() {
                centreSearch();
                super.layoutChildren();
            }
        };
        bar.setAlignment(Pos.CENTER_LEFT);
        // The first menu label starts 12px in, like the file name below it and the edge of the cards; the
        // menu's own 8px of padding is taken off the left gutter.
        bar.setPadding(new Insets(4, 12, 4, 4));
        Node sleigh = ChristmasDecor.sleigh();
        Region snow = ChristmasDecor.snow(26, Color.WHITE, 1.7, 1,
            () -> List.of(menuBar, lookupBox, lookupButton, trees, bells, sleigh, themeBox));
        // The sleigh stays in the space between the search controls and the theme button.
        Pane sky = new Pane(sleigh) {
            @Override
            protected void layoutChildren() {
                Bounds art = sleigh.getLayoutBounds();
                double gap = 24 * DesktopUi.interfaceZoom().get();
                double left = (bells.isVisible() ? bar.getLayoutX() + bells.getBoundsInParent().getMaxX()
                    : bar.getLayoutX() + lookupBox.getBoundsInParent().getMaxX()) + gap;
                double right = bar.getLayoutX() + themeBox.getBoundsInParent().getMinX() - gap;
                double x = Math.max(left, Math.min(right - art.getWidth(), left + (right - left) * 0.55 - art.getWidth() / 2));
                boolean fits = lookupBox.isVisible() && right - left >= art.getWidth();
                sleigh.setVisible(fits);
                sleigh.relocate(x - art.getMinX(), (getHeight() - art.getHeight()) / 2 - art.getMinY());
            }
        };
        sky.setMouseTransparent(true);
        sky.setFocusTraversable(false);
        sky.setMinSize(0, 0);
        sky.setPrefSize(0, 0);
        ChristmasDecor.onlyWhenActive(sky);
        root = new StackPane(snow, sky, bar);
        bar.widthProperty().addListener(obs -> sky.requestLayout());
        bells.boundsInParentProperty().addListener(obs -> sky.requestLayout());
        themeBox.boundsInParentProperty().addListener(obs -> sky.requestLayout());
        lookupBox.visibleProperty().addListener(obs -> sky.requestLayout());
        root.getStyleClass().add("top-bar");
        root.widthProperty().addListener((obs, was, width) ->
            roomForDecor.set(width.doubleValue() >= 1050 * DesktopUi.interfaceZoom().get()));
        updateLookupControls();
    }

    /** A Mac keeps the menus usable while a dialog of the app is open; they do nothing until it is closed. */
    private void runFromMenu(Runnable command) {
        Scene scene = menuBar.getScene();
        if (!mac || scene == null || scene.getWindow() == null || scene.getWindow().isFocused()) {
            command.run();
        }
    }

    /**
     * Keeps the search in the middle of the window: the spacer on the side with less beside it, of the menus, the
     * theme button and the system's window buttons, starts wider by the difference. Both give way in a narrow window.
     */
    private void centreSearch() {
        double left = bar.getPadding().getLeft();
        for (Node child : bar.getChildren().subList(0, bar.getChildren().indexOf(leftSpacer))) {
            left += child.isManaged() ? child.prefWidth(-1) + bar.getSpacing() : 0;
        }
        double right = bar.getPadding().getRight() + themeBox.prefWidth(-1) + bar.getSpacing();
        if (header != null) {
            left += HeaderBar.getLeftSystemInset(headerStage).getWidth();
            right += HeaderBar.getRightSystemInset(headerStage).getWidth();
        }
        leftSpacer.setPrefWidth(Math.max(0, right - left));
        rightSpacer.setPrefWidth(Math.max(0, left - right));
    }

    /** Tools > Appearance: the theme button's choices, and Falling snow, which applies to Christmas. */
    private static Menu appearanceMenu(ObjectProperty<DesktopTheme> theme,
        BooleanProperty fallingSnow) {
        CheckMenuItem snow = new CheckMenuItem("Falling snow");
        snow.selectedProperty().bindBidirectional(fallingSnow);
        snow.disableProperty().bind(theme.isNotEqualTo(DesktopTheme.CHRISTMAS));
        Menu menu = new Menu("Appearance");
        menu.getItems().setAll(themeItems(theme));
        menu.getItems().addAll(new SeparatorMenuItem(), snow);
        return menu;
    }

    /** Both menus have their own radio items and reflect the same selected theme. */
    private static List<MenuItem> themeItems(ObjectProperty<DesktopTheme> theme) {
        ToggleGroup group = new ToggleGroup();
        List<MenuItem> items = new ArrayList<>();
        for (DesktopTheme choice : DesktopTheme.values()) {
            RadioMenuItem item = new RadioMenuItem(choice.label);
            item.setToggleGroup(group);
            item.setSelected(choice == theme.get());
            item.selectedProperty().addListener((obs, previous, selected) -> {
                if (selected) {
                    theme.set(choice);
                }
            });
            theme.addListener((obs, previous, selected) -> item.setSelected(choice == selected));
            items.add(item);
        }
        return items;
    }

    private void updateThemeButton(DesktopTheme theme, boolean highContrast) {
        String name = theme.label;
        themeButton.setGraphic(zoomedSize(new StackPane(
            zoomedIcon(theme.icon, DesktopUi.ICON_DEFAULT, "top-bar-theme-glyph")), 16, 16));
        // Windows High Contrast replaces every theme, so a choice would change nothing on screen. The button
        // rests until Windows turns High Contrast off.
        themeButton.setDisable(highContrast);
        Tooltip.uninstall(themeBox, highContrastTip);
        if (highContrast) {
            themeButton.setAccessibleText("High Contrast theme");
            themeButton.setAccessibleHelp("High Contrast is on in Windows. The " + name
                + " theme returns when you turn it off.");
            themeButton.setTooltip(null);
            Tooltip.install(themeBox, highContrastTip);
            return;
        }
        themeButton.setAccessibleText(name + " theme");
        themeButton.setAccessibleHelp("Opens the list of themes: Light, Dark, Dimmed and Christmas");
        themeButton.setTooltip(new Tooltip("Theme: " + name));
    }

    StackPane node() {
        return root;
    }

    HeaderBar windowHeader(Stage stage) {
        header = new HeaderBar();
        headerStage = stage;
        // The header has one fixed height (.window-header); the caption buttons and the content follow it.
        // Its height used to follow the content, and the buttons followed that height, so a change of
        // content or of pixel rounding in a window state (maximized or restored at 125 %) changed the bar.
        header.heightProperty().addListener((obs, previous, height) -> {
            if (height.doubleValue() > 0) {
                HeaderBar.setSystemButtonHeight(stage, height.doubleValue());
            }
        });
        header.getStyleClass().addAll("top-bar", "window-header");
        if (mac) {
            // macOS centres its window buttons in a bar of 38 or 52px, and in no other (in our 36px they sat 4px
            // too high). The larger one is for an enlarged interface.
            header.styleProperty().bind(Bindings.createStringBinding(() -> {
                int height = DesktopUi.interfaceZoom().get() > 1.25 ? 52 : 38;
                return "-fx-min-height: %1$dpx; -fx-pref-height: %1$dpx; -fx-max-height: %1$dpx;".formatted(height);
            }, DesktopUi.interfaceZoom()));
        }
        root.setMinHeight(0);
        root.prefHeightProperty().bind(header.heightProperty());
        root.setMaxHeight(Double.MAX_VALUE);
        HeaderBar.setAlignment(root, Pos.CENTER_LEFT);
        header.setCenter(root);
        HeaderBar.setDragType(root, HeaderDragType.DRAGGABLE_SUBTREE);
        for (Node control : List.of(menuBar, lookupBox, lookupButton, themeBox)) {
            HeaderBar.setDragType(control, HeaderDragType.NONE);
        }
        // The first menu label starts 12px in, as in the bar without window buttons.
        bar.setPadding(new Insets(0, 8, 0, 4));
        return header;
    }

    void matchCaptionColor(Scene scene) {
        root.backgroundProperty().addListener((obs, old, background) -> {
            if (background != null && !background.getFills().isEmpty()) {
                var fill = background.getFills().getFirst().getFill();
                Color color = fill instanceof LinearGradient gradient ? gradient.getStops().getFirst().getColor()
                    : fill instanceof Color plain ? plain : null;
                if (color != null) {
                    scene.setFill(color);
                    // JavaFX 27 draws the window buttons in the scene's colour scheme, which follows Windows, not the
                    // theme: a Light theme in Windows' dark mode would get white buttons on a light bar.
                    if (headerStage != null) {
                        HeaderBar.setSystemColorScheme(headerStage, captionScheme(color));
                    }
                }
            }
        });
    }

    /** The window buttons' colour scheme for a title bar of {@code color}: dark buttons on a light bar. */
    static ColorScheme captionScheme(Color color) {
        double luminance = 0.2126 * color.getRed() + 0.7152 * color.getGreen() + 0.0722 * color.getBlue();
        return luminance < 0.5 ? ColorScheme.DARK : ColorScheme.LIGHT;
    }

    MenuButton themeButton() {
        return themeButton;
    }

    TextField lookupField() {
        return lookupField;
    }

    /** Which File menu commands are unavailable: the same conditions as the commands they run. */
    void bindDisable(ObservableValue<Boolean> open, ObservableValue<Boolean> save,
        ObservableValue<Boolean> saveAs, ObservableValue<Boolean> close) {
        openItem.disableProperty().bind(open);
        saveItem.disableProperty().bind(save);
        saveAsItem.disableProperty().bind(saveAs);
        closeItem.disableProperty().bind(close);
    }

    /** Save anonymized copy is unavailable without an open CII or UBL invoice, or while work runs. */
    void bindAnonymizeDisable(ObservableValue<Boolean> anonymize) {
        anonymizeItem.disableProperty().bind(anonymize);
    }

    /** The lookup panel opened or closed: in a narrow window the field folds back to the magnifier. */
    void foldLookup() {
        expanded = false;
        updateLookupControls();
    }

    void setCompact(boolean compact) {
        if (this.compact != compact) {
            this.compact = compact;
            expanded = false;
            updateLookupControls();
        }
    }

    /** The compact search button shows and focuses the top-bar field. It sends nothing. */
    void focusLookup() {
        expanded = true;
        updateLookupControls();
        lookupField.requestFocus();
        lookupField.selectAll();
    }

    private void updateLookupControls() {
        boolean showField = !compact || expanded;
        boolean showButton = !showField;
        lookupBox.setVisible(showField);
        lookupBox.setManaged(showField);
        lookupButton.setVisible(showButton);
        lookupButton.setManaged(showButton);
    }
}
