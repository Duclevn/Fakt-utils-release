package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.core.PeppolDirectoryQuery;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javafx.beans.property.StringProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.animation.FadeTransition;
import javafx.animation.PauseTransition;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.Labeled;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.util.Duration;
import javafx.util.StringConverter;

/**
 * The Peppol participant lookup panel at the right of the work area, beside the
 * invoice or the Start screen. It has its own header (title and an icon-only Close),
 * the search field with the privacy shield at its end and the Look up or Search
 * button, the Directory filters (two filter chips) while the field holds search text,
 * and the results under them. A copy button in the results shows what it copied in a
 * short note at the foot of the panel. The
 * invoice stays visible and usable while the panel is open; opening, closing or
 * switching invoices does not touch the panel.
 *
 * <p>The panel sends nothing by itself: Enter in the field, Look up or Search hands
 * the text to the submit action, which runs the one explicit, live lookup of a
 * participant ID or searches the Peppol Directory for other text. All methods run
 * on the JavaFX application thread.
 */
final class LookupPage {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private static final String FIELD_NAME = "Search Peppol lookup panel";
    static final String FIELD_HELP = "Press Enter: a participant ID is looked up live on Production and Test; "
        + "other text searches the Peppol Directory";
    /** What a search or lookup sends; keep in step with the Privacy section of END_USER_GUIDE.md. */
    static final String PRIVACY_TEXT = "A name, a VAT number or other text: that text, the country and the "
        + "Billing invoice filter are sent to the Peppol Directory (directory.peppol.eu and "
        + "test-directory.peppol.eu). A participant ID, or a result you open, is looked up live on the Production "
        + "and Test networks instead: the SML is asked through DNS for a name made from a hash of the ID, the "
        + "participant's SMP receives the ID, and checking the SMP certificates downloads revocation lists (CRLs) "
        + "over plain HTTP. Nothing else from the open invoice leaves your computer.";
    static final String PRIVACY_NAME = "Privacy: only what you type and the filters are sent";
    private static final String ALL_COUNTRIES = "";

    private final VBox page;
    private final Button closeButton = new Button("Close");
    private final TextField field = new TextField();
    private final Button lookUpButton = new Button("Look up");
    private final Button privacyButton = new Button();
    private final Tooltip privacyTooltip = new Tooltip(PRIVACY_TEXT);
    private final Tooltip lookUpTooltip = new Tooltip();
    private final ComboBox<String> countryFilter = new ComboBox<>() {
        // A filter chip is as wide as the country it shows, not as the longest name in its list.
        // The width is measured from the value's text: the shown cell takes its text only while the box
        // lays out, too late to change the width the row gave the box.
        @Override
        protected double computePrefWidth(double height) {
            if (!(lookup(".list-cell") instanceof Labeled cell) || !(lookup(".arrow-button") instanceof Region arrow)) {
                return super.computePrefWidth(height);
            }
            Text text = new Text(getConverter().toString(getValue()));
            text.setFont(cell.getFont());
            // 2px so that a rounded text width never ends in an ellipsis.
            return snappedLeftInset() + cell.snappedLeftInset() + snapSizeX(text.getLayoutBounds().getWidth()) + 2
                + cell.snappedRightInset() + snapSizeX(arrow.prefWidth(-1)) + snappedRightInset();
        }
    };
    private final CheckBox billingFilter = new CheckBox("Billing invoice");
    private final HBox filterRow;
    private final Label copiedValue = new Label();
    private final HBox copiedNote;
    private final PauseTransition copiedShown = new PauseTransition(Duration.seconds(2.5));
    private final FadeTransition copiedFade;
    // Set while the panel itself changes a filter, so that change runs no search.
    private boolean settingFilters;
    private boolean lookupRunning;
    private boolean searchRunning;

    LookupPage(Node results, Consumer<String> submit, Runnable filtersChanged, Runnable close) {
        Label title = new Label("Peppol lookup");
        title.getStyleClass().add("lookup-page-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);

        // Only this panel's Close is the X alone: the head is narrow. ui-flows.ps1 finds it by its accessible text.
        closeButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.CLOSE_ICON, DesktopUi.ICON_BUTTON, "lookup-close-glyph")), 18, 18));
        closeButton.setAccessibleText("Close Peppol lookup");
        closeButton.setTooltip(new Tooltip("Close Peppol lookup (Esc)"));
        closeButton.setOnAction(event -> close.run());
        closeButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        closeButton.getStyleClass().add("lookup-close-button");
        FocusKeeper.tag(closeButton, "lookup-close");

        HBox titleRow = new HBox(8, title, spacer, closeButton);
        titleRow.setAlignment(Pos.CENTER_LEFT);

        field.setPromptText("Name, VAT or participant ID");
        field.setAccessibleText(FIELD_NAME);
        field.setAccessibleHelp(FIELD_HELP);
        field.setTooltip(new Tooltip("Search Peppol: a name, a VAT number or a participant ID (Ctrl+L)"));
        field.getStyleClass().add("lookup-page-field");
        field.setMaxWidth(Double.MAX_VALUE);
        field.setOnAction(event -> submit.accept(field.getText()));
        HBox.setHgrow(field, Priority.ALWAYS);
        // A text field takes its accessible name only from a label linked to it.
        Label fieldName = new Label(FIELD_NAME);
        fieldName.setLabelFor(field);
        fieldName.setVisible(false);
        fieldName.setManaged(false);

        lookUpButton.getStyleClass().add("peppol-action");
        lookUpButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.SEARCH_ICON, DesktopUi.ICON_INLINE, "lookup-button-glyph")), 14, 14));
        lookUpButton.setContentDisplay(ContentDisplay.LEFT);
        lookUpButton.setGraphicTextGap(6);
        lookUpButton.setOnAction(event -> submit.accept(field.getText()));
        lookUpButton.setTooltip(lookUpTooltip);
        // Both labels fit without moving the field: the button keeps the wider one's width.
        lookUpButton.setMinWidth(Region.USE_PREF_SIZE);
        // As tall as the field beside it.
        lookUpButton.setMaxHeight(Double.MAX_VALUE);
        field.textProperty().addListener((observable, was, text) -> updateMode());

        // The privacy note is a shield at the end of the field: its tooltip (also shown on a click or Space)
        // says what a lookup sends, and a screen reader reads the same text as the button's help.
        privacyButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.SHIELD_ICON, DesktopUi.ICON_INLINE, "lookup-privacy-glyph")), 14, 14));
        privacyButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        privacyButton.setAccessibleText(PRIVACY_NAME);
        privacyButton.setAccessibleHelp(PRIVACY_TEXT);
        privacyTooltip.setWrapText(true);
        privacyTooltip.setMaxWidth(300);
        privacyTooltip.setShowDelay(Duration.millis(250));
        privacyTooltip.setShowDuration(Duration.seconds(30));
        privacyTooltip.getStyleClass().add("lookup-privacy-tooltip");
        privacyButton.setTooltip(privacyTooltip);
        privacyButton.getStyleClass().add("lookup-privacy-button");
        privacyButton.setOnAction(event -> togglePrivacyNote());
        privacyButton.focusedProperty().addListener((observable, was, focused) -> {
            if (!focused) {
                privacyTooltip.hide();
            }
        });
        StackPane fieldBox = new StackPane(field, privacyButton);
        StackPane.setAlignment(privacyButton, Pos.CENTER_RIGHT);
        StackPane.setMargin(privacyButton, new Insets(0, 4, 0, 0));
        fieldBox.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(fieldBox, Priority.ALWAYS);

        HBox fieldRow = new HBox(8, fieldBox, lookUpButton, fieldName);
        fieldRow.setAlignment(Pos.CENTER_LEFT);

        // The Directory filters: shown only while the field holds search text, since a participant ID is
        // looked up as it is. A changed filter searches again when Directory results are shown.
        List<String> countries = new ArrayList<>();
        countries.add(ALL_COUNTRIES);
        countries.addAll(CountryNames.codesByName());
        countryFilter.getItems().setAll(countries);
        countryFilter.setValue(ALL_COUNTRIES);
        countryFilter.setConverter(new StringConverter<>() {
            @Override
            public String toString(String code) {
                return code == null || code.isEmpty() ? "All countries" : CountryNames.label(code);
            }

            @Override
            public String fromString(String text) {
                return text;
            }
        });
        countryFilter.setVisibleRowCount(12);
        countryFilter.setAccessibleText("Country");
        countryFilter.setAccessibleHelp("Searches the Peppol Directory for participants in this country only");
        countryFilter.setTooltip(new Tooltip("Only participants in this country"));
        countryFilter.getStyleClass().add("lookup-filter-country");
        countryFilter.setMinWidth(0);
        countryFilter.setMaxWidth(260);
        billingFilter.setAccessibleHelp("Only participants that list the Peppol BIS Billing 3.0 UBL invoice");
        billingFilter.setTooltip(new Tooltip(
            "Only participants that list the Peppol BIS Billing 3.0 UBL invoice in the Directory"));
        billingFilter.getStyleClass().add("lookup-filter-billing");
        billingFilter.setMinWidth(Region.USE_PREF_SIZE);
        countryFilter.valueProperty().addListener((observable, was, now) -> {
            countryFilter.requestLayout();
            if (!settingFilters) {
                filtersChanged.run();
            }
        });
        billingFilter.selectedProperty().addListener((observable, was, now) -> {
            if (!settingFilters) {
                filtersChanged.run();
            }
        });
        // Like a text field, a combo box takes its accessible name only from a label linked to it.
        Label countryName = new Label("Country");
        countryName.setLabelFor(countryFilter);
        countryName.setVisible(false);
        countryName.setManaged(false);
        filterRow = new HBox(12, countryFilter, billingFilter, countryName);
        filterRow.setAlignment(Pos.CENTER_LEFT);
        filterRow.getStyleClass().add("lookup-filter-row");

        VBox header = new VBox(8, titleRow, fieldRow, filterRow);
        header.setPadding(new Insets(12, 14, 12, 14));
        header.getStyleClass().add("lookup-page-header");

        // What a copy button in the panel copied: a short note at the foot of the panel, over the results.
        StackPane copiedGlyph = zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.DONE_ICON, DesktopUi.ICON_INLINE, "lookup-copied-glyph")), 14, 14);
        Label copiedTitle = new Label("Copied");
        copiedTitle.setMinWidth(Region.USE_PREF_SIZE);
        copiedTitle.getStyleClass().add("lookup-copied-text");
        copiedValue.setMinWidth(0);
        copiedValue.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
        copiedValue.getStyleClass().add("lookup-copied-value");
        copiedNote = new HBox(8, copiedGlyph, copiedTitle, copiedValue);
        copiedNote.setAlignment(Pos.CENTER_LEFT);
        copiedNote.getStyleClass().add("lookup-copied-note");
        copiedNote.setAccessibleRole(AccessibleRole.TEXT);
        copiedNote.setMouseTransparent(true);
        copiedNote.setManaged(false);
        copiedNote.setVisible(false);
        copiedFade = new FadeTransition(Duration.millis(200), copiedNote);
        copiedFade.setToValue(0);
        copiedFade.setOnFinished(event -> copiedNote.setVisible(false));
        copiedShown.setOnFinished(event -> copiedFade.playFromStart());

        page = new VBox(header, results) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                placeCopiedNote();
            }
        };
        page.getChildren().add(copiedNote);
        page.getProperties().put(CopyFeedback.HOST, (CopyFeedback.Host) this::showCopied);
        VBox.setVgrow(results, Priority.ALWAYS);
        page.setMinWidth(0);
        page.getStyleClass().add("lookup-page");
        DesktopUi.sheetEdge(page);
        updateMode();
    }

    /** True when the text is search text for the Directory rather than a participant ID to look up. */
    static boolean isSearchText(String text) {
        return text != null && !text.isBlank() && !PeppolDirectoryQuery.looksLikeParticipantId(text);
    }

    /**
     * The text a changed filter may search again: the shown search's own text, and only while
     * the field still holds it (as the Directory query sends it). Null otherwise: other text in
     * the field, put there or typed since, is sent only by Enter or Search.
     */
    static String filterRerunText(String shownSearchText, String fieldText) {
        if (shownSearchText == null || !isSearchText(fieldText)) {
            return null;
        }
        try {
            return shownSearchText.equals(new PeppolDirectoryQuery(fieldText).text()) ? shownSearchText : null;
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** The button says what Enter will do, and the filters show only for search text. */
    private void updateMode() {
        boolean search = isSearchText(field.getText());
        lookUpButton.setText(search ? "Search" : "Look up");
        lookUpTooltip.setText(search
            ? "Search the Production and Test Peppol Directories. Directory data can lag behind the SMP."
            : "Query the Production and Test networks. Results are never cached; every Look up queries again.");
        filterRow.setVisible(search);
        filterRow.setManaged(search);
        // Enter and the button agree: a lookup runs beside a search, and only the running kind waits.
        lookUpButton.setDisable(search ? searchRunning : lookupRunning);
    }

    /** The country filter: an ISO 3166 code, or an empty string for every country. */
    String countryCode() {
        String code = countryFilter.getValue();
        return code == null ? ALL_COUNTRIES : code;
    }

    boolean billingInvoicesOnly() {
        return billingFilter.isSelected();
    }

    /** Sets both filters without searching; the caller decides whether to search again. */
    void setFilters(String countryCode, boolean billingInvoicesOnly) {
        settingFilters = true;
        try {
            countryFilter.setValue(countryCode == null || !countryFilter.getItems().contains(countryCode)
                ? ALL_COUNTRIES : countryCode);
            billingFilter.setSelected(billingInvoicesOnly);
        } finally {
            settingFilters = false;
        }
    }

    String text() {
        return field.getText();
    }

    Node node() {
        return page;
    }

    /** Shows what a copy button in the panel copied, for a moment, at the foot of the panel. */
    void showCopied(String value) {
        copiedValue.setText(value);
        copiedNote.setAccessibleText("Copied " + value);
        copiedFade.stop();
        copiedNote.setOpacity(1);
        copiedNote.setVisible(true);
        copiedShown.playFromStart();
        page.requestLayout();
    }

    boolean copiedNoteShowing() {
        return copiedNote.isVisible();
    }

    String copiedNoteText() {
        return copiedNote.getAccessibleText();
    }

    /** The note is centred at the foot of the panel, at most as wide as the panel less its margins. */
    private void placeCopiedNote() {
        double margin = 16;
        double available = Math.max(0, page.getWidth() - 2 * margin);
        double width = Math.min(copiedNote.prefWidth(-1), available);
        double height = copiedNote.prefHeight(width);
        copiedNote.resizeRelocate(page.snapPositionX((page.getWidth() - width) / 2),
            page.snapPositionY(page.getHeight() - height - margin), width, height);
    }

    /** A click on the shield shows its note under it (and a second click hides it), for touch and keyboard. */
    private void togglePrivacyNote() {
        if (privacyTooltip.isShowing()) {
            privacyTooltip.hide();
            return;
        }
        Bounds bounds = privacyButton.localToScreen(privacyButton.getBoundsInLocal());
        if (bounds != null) {
            privacyTooltip.show(privacyButton, bounds.getMinX(), bounds.getMaxY() + 6);
        }
    }

    /** The top bar's field stays on screen beside the panel's: what is typed in one shows in the other. */
    void shareText(StringProperty text) {
        field.textProperty().bindBidirectional(text);
    }

    /** Moves the caret into the identifier field and selects what is there. */
    void focusField() {
        field.requestFocus();
        field.selectAll();
    }

    /** Puts text in the field (from the top bar, an Overview link or a result link); nothing is sent. */
    void setIdentifier(String identifier) {
        field.setText(identifier == null ? "" : identifier);
        field.requestFocus();
        field.positionCaret(field.getText().length());
    }

    /** A rejected identifier is marked on the field and read with it; null clears the mark. */
    void setProblem(String problem) {
        boolean invalid = problem != null && !problem.isBlank();
        field.setAccessibleHelp(invalid ? problem : FIELD_HELP);
        field.pseudoClassStateChanged(INVALID, invalid);
    }

    /**
     * While a lookup runs, Look up is unavailable, and Search while a search runs; the
     * submit action refuses a second one of the same kind, from Enter too.
     */
    void setRunning(boolean lookupRunning, boolean searchRunning) {
        this.lookupRunning = lookupRunning;
        this.searchRunning = searchRunning;
        updateMode();
    }
}
