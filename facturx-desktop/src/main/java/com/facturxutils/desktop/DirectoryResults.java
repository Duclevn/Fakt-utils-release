package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.statusIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.core.PeppolDirectoryMatch;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;
import javafx.beans.binding.Bindings;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.text.Text;
import javafx.scene.text.TextFlow;

/**
 * The texts and nodes of a Peppol Directory search in the lookup panel: the note
 * that the results come from the Directory, the Production and Test tiles with
 * their result counts, and the result rows. A row opens the live lookup of its
 * participant; nothing here touches the network. All node builders run on the
 * JavaFX application thread.
 */
final class DirectoryResults {
    /** Keep in step with the Peppol lookup section of README.md and docs/guide/peppol.md. */
    static final String SOURCE_NOTE_TITLE = "From the Peppol Directory,";
    static final String SOURCE_NOTE = " which can lag behind the SMP. Open a result or search an exact "
        + "participant ID for live data.";

    private DirectoryResults() {
    }

    /** "1,234" in every locale, so the counts read the same as the rest of the English interface. */
    static String count(int value) {
        return String.format(Locale.ROOT, "%,d", value);
    }

    static String results(int value) {
        return count(value) + (value == 1 ? " result" : " results");
    }

    /** The quoted text of a search, as it is shown in titles and messages. */
    static String quoted(PeppolDirectoryQuery query) {
        return "“" + query.text() + "”";
    }

    /** The filters of a search in words, or an empty string without filters. */
    static String filters(PeppolDirectoryQuery query) {
        List<String> parts = new ArrayList<>();
        if (!query.countryCode().isEmpty()) {
            parts.add(CountryNames.label(query.countryCode()));
        }
        if (query.billingInvoicesOnly()) {
            parts.add("receives Billing invoices");
        }
        return String.join(" · ", parts);
    }

    /** The short state on an environment tile. */
    static String tileState(PeppolDirectorySearchResult result, boolean searching) {
        if (result == null) {
            return searching ? "Searching" : "Not searched";
        }
        return switch (result.status()) {
            case FOUND -> results(result.totalCount());
            case RATE_LIMITED -> "Asked to wait";
            case FAILED -> "Search failed";
        };
    }

    /** The finished search, per environment, for the status bar. */
    static String outcome(PeppolDirectoryQuery query, Map<PeppolEnvironment, PeppolDirectorySearchResult> results) {
        List<String> parts = new ArrayList<>();
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            PeppolDirectorySearchResult result = results.get(environment);
            if (result == null) {
                continue;
            }
            parts.add(switch (result.status()) {
                case FOUND -> results(result.totalCount()) + " in " + environment.label();
                case RATE_LIMITED -> "asked to wait in " + environment.label();
                case FAILED -> "failed in " + environment.label();
            });
        }
        return "Peppol Directory search for " + quoted(query) + " finished: " + String.join(", ", parts)
            + " (Directory data, not checked live).";
    }

    /**
     * True when the Directory holds more results than the pages loaded and will serve the
     * next page. Pages are counted, not rows: the Directory can fold several business
     * entities of one participant into one result, so a whole page can hold fewer rows.
     */
    static boolean hasMore(PeppolDirectorySearchResult last, int pagesLoaded) {
        return last != null && last.status() == PeppolDirectoryStatus.FOUND
            && !last.matches().isEmpty()
            && pagesLoaded > 0
            && pagesLoaded <= PeppolDirectoryQuery.MAX_PAGE_INDEX
            && (long) pagesLoaded * PeppolDirectoryQuery.PAGE_SIZE < last.servableCount();
    }

    /** How many results the next page can hold, after {@code pagesLoaded} pages. */
    static int nextPageSize(PeppolDirectorySearchResult last, int pagesLoaded) {
        return Math.clamp(last.servableCount() - (long) pagesLoaded * PeppolDirectoryQuery.PAGE_SIZE,
            0, PeppolDirectoryQuery.PAGE_SIZE);
    }

    /** "in 30 seconds", "in 5 minutes", "in 2 hours" or "in a moment" for a Retry-After wait. */
    static String waitAdvice(int seconds) {
        if (seconds <= 0) {
            return "in a moment";
        }
        if (seconds < 120) {
            return "in " + seconds + (seconds == 1 ? " second" : " seconds");
        }
        long minutes = (seconds + 59L) / 60;
        if (minutes < 120) {
            return "in " + minutes + " minutes";
        }
        return "in " + (minutes + 59) / 60 + " hours";
    }

    /** A Directory participant the live lookup can look up: an ISO 6523 identifier. */
    static boolean openable(PeppolDirectoryMatch match) {
        return !match.participantId().contains("::")
            && PeppolDirectoryQuery.looksLikeParticipantId(match.participantId());
    }

    /** What a screen reader says for a result row's open button. */
    static String rowAccessibleText(PeppolDirectoryMatch match) {
        StringBuilder text = new StringBuilder(displayName(match)).append(", ").append(match.participantId());
        String country = match.countryCode();
        if (!country.isEmpty()) {
            String name = CountryNames.name(country);
            text.append(", ").append(name == null ? country : name);
        }
        text.append(", ").append(match.listsBillingInvoice() ? "lists Billing invoice" : "no Billing invoice listed");
        text.append(", ").append(documentTypes(match.documentTypeCount()));
        return text.toString();
    }

    static String displayName(PeppolDirectoryMatch match) {
        String name = match.displayName();
        return name.isBlank() ? "No name published" : name;
    }

    static String documentTypes(int count) {
        return count(count) + (count == 1 ? " document type" : " document types");
    }

    /** The pinned note over Directory results: where they come from, and how to get live data. */
    static Node sourceNote() {
        StackPane icon = zoomedSize(new StackPane(statusIcon(DesktopUi.INFO_ICON, "directory-note-icon")), 14, 14);
        icon.setMouseTransparent(true);
        Text title = new Text(SOURCE_NOTE_TITLE);
        title.getStyleClass().addAll("directory-note-text", "directory-note-title");
        Text body = new Text(SOURCE_NOTE);
        body.getStyleClass().add("directory-note-text");
        TextFlow flow = new TextFlow(title, body);
        flow.setMinWidth(0);
        HBox.setHgrow(flow, Priority.ALWAYS);
        HBox note = new HBox(6, icon, flow);
        note.setAlignment(Pos.CENTER_LEFT);
        note.setMinWidth(0);
        note.getStyleClass().add("directory-note");
        note.setAccessibleRole(AccessibleRole.TEXT);
        note.setAccessibleText(SOURCE_NOTE_TITLE + SOURCE_NOTE);
        return note;
    }

    /**
     * The Production and Test tiles, one segmented control: the environment and its result
     * count. The radio, drawn without its circle, is the focus and accessibility node; the
     * tile is the click target, as in the lookup's tiles.
     */
    static GridPane tiles(EnumMap<PeppolEnvironment, PeppolDirectorySearchResult> results,
        PeppolEnvironment selected, boolean searching, Consumer<PeppolEnvironment> onSelected) {
        GridPane grid = new GridPane();
        grid.setMinWidth(0);
        grid.setMaxWidth(Double.MAX_VALUE);
        grid.getStyleClass().addAll("peppol-environment-selector", "environment-segments");
        ToggleGroup group = new ToggleGroup();
        int column = 0;
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            ColumnConstraints share = new ColumnConstraints();
            share.setPercentWidth(100.0 / PeppolEnvironment.values().length);
            share.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().add(share);
            PeppolDirectorySearchResult result = results.get(environment);
            boolean loading = searching && result == null;

            RadioButton button = new RadioButton(environment.label());
            button.setToggleGroup(group);
            button.setSelected(environment == selected);
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.getStyleClass().add("peppol-environment-option");
            String state = tileState(result, loading);
            button.setAccessibleText(environment.label() + " Directory, " + state);
            button.setMouseTransparent(true);
            FocusKeeper.tag(button, "directory-environment:" + environment.name());
            button.setOnAction(event -> {
                if (!button.isSelected()) {
                    button.setSelected(true);
                }
                onSelected.accept(environment);
            });

            Label stateLabel = new Label(state);
            stateLabel.setMinWidth(0);
            stateLabel.getStyleClass().add("peppol-environment-state-text");
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            HBox card = new HBox(8, button, spacer);
            if (loading) {
                ProgressIndicator indicator = new ProgressIndicator();
                indicator.setMouseTransparent(true);
                indicator.setFocusTraversable(false);
                indicator.setAccessibleText("Searching the " + environment.label() + " Directory");
                card.getChildren().add(zoomedSize(new StackPane(indicator), 14, 14));
            }
            card.getChildren().add(stateLabel);
            card.setAlignment(Pos.CENTER_LEFT);
            card.setMinWidth(0);
            card.setMaxWidth(Double.MAX_VALUE);
            PeppolEnvironmentSelector.configureSegment(card, button);
            Tooltip.install(card, new Tooltip(environment.label() + " Peppol Directory: " + state));
            GridPane.setFillWidth(card, true);
            grid.add(card, column++, 0);
        }
        return grid;
    }

    /**
     * One result: the country, the published name, the participant ID, whether it lists a
     * Peppol BIS Billing invoice and how many document types it lists. The row's main
     * button opens the live lookup; the copy button beside it copies the participant ID.
     */
    static Node row(PeppolDirectoryMatch match, int index, Consumer<String> open) {
        String country = match.countryCode();
        Label chip = new Label(country.isEmpty() ? "–" : country);
        chip.setMinWidth(Region.USE_PREF_SIZE);
        chip.getStyleClass().add("directory-country-chip");

        Label name = new Label(displayName(match));
        name.setMinWidth(0);
        name.getStyleClass().add(match.displayName().isBlank()
            ? "directory-result-name-missing" : "directory-result-name");
        Label id = new Label(match.participantId());
        id.setMinWidth(0);
        id.getStyleClass().add("directory-result-id");
        Label billing = new Label(match.listsBillingInvoice() ? "Billing invoice" : "No Billing invoice listed");
        billing.setMinWidth(Region.USE_PREF_SIZE);
        billing.getStyleClass().addAll("directory-pill",
            match.listsBillingInvoice() ? "directory-pill-billing" : "directory-pill-missing");
        Label types = new Label(documentTypes(match.documentTypeCount()));
        types.setMinWidth(Region.USE_PREF_SIZE);
        types.getStyleClass().add("directory-result-types");
        types.setMinWidth(0);
        // One line: in a narrow panel the document type count gives way first, then the ID.
        HBox meta = new HBox(8, id, billing, types);
        meta.setAlignment(Pos.CENTER_LEFT);
        meta.setMinWidth(0);
        VBox text = new VBox(1, name, meta);
        text.setMinWidth(0);
        text.setFillWidth(true);
        HBox.setHgrow(text, Priority.ALWAYS);

        StackPane chevron = zoomedSize(new StackPane(zoomedIcon(DesktopUi.NEXT_ICON, DesktopUi.ICON_INLINE,
            "directory-result-chevron")), 16, 16);
        chevron.setMouseTransparent(true);
        HBox content = new HBox(10, chip, text, chevron);
        content.setAlignment(Pos.CENTER_LEFT);
        content.setMinWidth(0);
        content.setMaxWidth(Double.MAX_VALUE);

        Button openButton = new Button();
        openButton.setGraphic(content);
        openButton.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        openButton.setAlignment(Pos.CENTER_LEFT);
        openButton.setMaxWidth(Double.MAX_VALUE);
        openButton.setMinWidth(0);
        openButton.getStyleClass().add("directory-result-open");
        HBox.setHgrow(openButton, Priority.ALWAYS);
        // A button sizes its graphic to the graphic's own width: the row's content fills the button instead,
        // so the chevron sits at the right edge.
        content.prefWidthProperty().bind(Bindings.createDoubleBinding(
            () -> Math.max(0, openButton.getWidth() - openButton.snappedLeftInset() - openButton.snappedRightInset()),
            openButton.widthProperty(), openButton.paddingProperty(), openButton.borderProperty()));
        boolean openable = openable(match);
        openButton.setAccessibleText(rowAccessibleText(match));
        openButton.setAccessibleHelp(openable
            ? "Looks up this participant live on the Peppol Production and Test networks"
            : "The lookup supports ISO 6523 participant identifiers only");
        openButton.setTooltip(new Tooltip(openable
            ? "Look up " + match.participantId() + " live on Production and Test"
            : "The lookup supports ISO 6523 participant identifiers only"));
        openButton.setDisable(!openable);
        FocusKeeper.tag(openButton, "directory-result:" + index);
        openButton.setOnAction(event -> open.accept(match.participantId()));

        HBox row = new HBox(2, openButton, copyButton(match.participantId(), index));
        row.setAlignment(Pos.CENTER_LEFT);
        row.setMinWidth(0);
        row.getStyleClass().add("directory-result-row");
        return row;
    }

    private static Button copyButton(String participantId, int index) {
        Button button = CopyFeedback.button(participantId, "Copy participant ID",
            "Copy participant ID " + participantId, 24);
        FocusKeeper.tag(button, "directory-copy:" + index);
        return button;
    }
}
