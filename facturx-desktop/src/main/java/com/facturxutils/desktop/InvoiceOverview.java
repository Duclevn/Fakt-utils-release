package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.BUYER_ICON;
import static com.facturxutils.desktop.DesktopUi.SELLER_ICON;
import static com.facturxutils.desktop.DesktopUi.selectableText;
import static com.facturxutils.desktop.DesktopUi.valueOrDash;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.core.InvoicePartyDetails;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.PeppolEndpointCandidate;
import com.facturxutils.core.PeppolParty;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;
import java.util.function.Consumer;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.css.PseudoClass;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The Overview card, the first column of the window: five sections of one level (Invoice,
 * Amounts, Seller, Buyer, Format and profile), each a 16px icon and a bold title
 * over plain label and value rows. Seller and Buyer carry a "Peppol lookup"
 * button, which hands that party's participant ID to the lookup panel; nothing is
 * sent until the user presses it. A party with a name but no usable participant ID
 * carries "Search Directory" instead, which only puts the name in the panel's field:
 * the Peppol Directory is searched when the user presses Search there. While the panel is open for a party, that
 * party's section is washed and ringed and its button looks active.
 *
 * <p>The rows are computed by static methods, so what the card says (and when the
 * buttons are available) is tested without the JavaFX toolkit. All instance
 * methods run on the JavaFX application thread.
 */
final class InvoiceOverview {
    /** The card's width at 100% interface zoom until the window is laid out; then it follows the window. */
    static final double CARD_WIDTH = 320;
    /** The narrowest the card gets, at 100% interface zoom, in pixels. */
    static final double CARD_MIN_WIDTH = 240;
    /** The gap between the label column and the value column, also before a party's lookup button. */
    private static final double ROW_HGAP = 8;

    private static final PseudoClass LOOKUP_ACTIVE = PseudoClass.getPseudoClass("lookup-active");
    private static final String NOT_AVAILABLE = Messages.text("not.available");

    /**
     * One label and value line; {@code strong} makes the value bold, {@code mono} sets it in the
     * code face, and a non-blank {@code hint} is the label's tooltip.
     */
    record Row(String label, String value, boolean strong, boolean mono, String hint) {
        Row(String label, String value) {
            this(label, value, false, false, "");
        }

        Row(String label, String value, boolean strong, boolean mono) {
            this(label, value, strong, mono, "");
        }
    }

    /**
     * Whether a party's Peppol lookup is available and, when it is not, why. An
     * available target names the participant ID that is looked up.
     */
    record LookupTarget(boolean enabled, String identifier, String reason) {
        static LookupTarget available(String identifier) {
            return new LookupTarget(true, identifier, "");
        }

        static LookupTarget unavailable(String reason) {
            return new LookupTarget(false, "", reason);
        }
    }

    private final Consumer<PeppolEndpointCandidate> lookupRequested;
    private final Consumer<String> directorySearchRequested;
    /** The card's width in pixels: the window decides it (about 20% to 22%), within the limits above. */
    private final List<Label> captions = new ArrayList<>();
    private final List<Region> columnCells = new ArrayList<>();
    private final DoubleProperty cardWidth = new SimpleDoubleProperty(CARD_WIDTH);
    private final VBox card = new VBox();
    private final VBox sheet = new VBox();
    private final ScrollPane scroll = new ScrollPane(sheet);
    private final FocusKeeper focusKeeper = new FocusKeeper(() -> sheet);
    private final Map<PeppolParty, VBox> partySections = new EnumMap<>(PeppolParty.class);
    private final Map<PeppolParty, Button> partyButtons = new EnumMap<>(PeppolParty.class);
    private PeppolParty activeParty;

    /** {@code lookupRequested} receives the endpoint of the party whose enabled "Peppol lookup" button was pressed. */
    InvoiceOverview(Consumer<PeppolEndpointCandidate> lookupRequested) {
        this(lookupRequested, name -> { });
    }

    /** {@code directorySearchRequested} receives the name of a party whose "Search Directory" button was pressed. */
    InvoiceOverview(Consumer<PeppolEndpointCandidate> lookupRequested, Consumer<String> directorySearchRequested) {
        this.lookupRequested = lookupRequested;
        this.directorySearchRequested = directorySearchRequested;
        Label title = new Label(Messages.text("overview"));
        title.getStyleClass().add("invoice-card-title");
        // Christmas: a holly sprig after the word.
        javafx.scene.Node holly = ChristmasDecor.titleHolly();
        title.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
        title.setGraphicTextGap(8);
        title.graphicProperty().bind(javafx.beans.binding.Bindings.when(ChristmasDecor.active())
            .then(holly).otherwise((javafx.scene.Node) null));
        VBox titleBox = new VBox(title);
        titleBox.getStyleClass().add("invoice-card-header");

        sheet.getStyleClass().add("overview-sheet");
        sheet.setFillWidth(true);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.AS_NEEDED);
        scroll.getStyleClass().add("overview-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);

        card.getChildren().setAll(titleBox, scroll);
        card.getStyleClass().addAll("invoice-card", "overview-card");
        card.setMinWidth(0);
        card.setMinHeight(0);
        card.minWidthProperty().bind(DesktopUi.interfaceZoom().multiply(CARD_MIN_WIDTH));
        card.prefWidthProperty().bind(cardWidth);
        card.maxWidthProperty().bind(cardWidth);
    }

    /** Sets the card's width in pixels (already multiplied by the interface zoom). */
    void setCardWidth(double width) {
        cardWidth.set(Math.max(0, width));
    }

    Node node() {
        return card;
    }

    /**
     * Rebuilds the sections for a summary, the format name, the endpoints found in the invoice and the
     * parties' VAT, tax registration and country.
     */
    void update(InvoiceSummary summary, String formatName, List<PeppolEndpointCandidate> endpoints,
        List<InvoicePartyDetails> parties) {
        InvoiceSummary shown = summary == null ? InvoiceSummary.empty() : summary;
        focusKeeper.beforeRebuild();
        double scrollPosition = scroll.getVvalue();
        sheet.getChildren().clear();
        captions.clear();
        columnCells.clear();
        partySections.clear();
        partyButtons.clear();

        sheet.getChildren().add(plainSection(Messages.text("invoice"), DesktopUi.INVOICE_ICON, invoiceRows(shown), true));
        sheet.getChildren().add(plainSection(Messages.text("amounts"), DesktopUi.AMOUNT_ICON, amountRows(shown), false));
        for (PeppolParty party : PeppolParty.values()) {
            PeppolEndpointCandidate endpoint = endpointOf(endpoints, party);
            sheet.getChildren().add(partySection(party, shown, endpoint, detailsOf(parties, party)));
        }
        sheet.getChildren().add(plainSection(Messages.text("format.and.profile"), DesktopUi.FORMAT_ICON,
            formatRows(shown, formatName), false));
        sizeCaptions();
        applyActiveParty();
        scroll.setVvalue(scrollPosition);
        focusKeeper.afterRebuild();
    }

    private void sizeCaptions() {
        Label sample = captions.getFirst();
        var width = javafx.beans.binding.Bindings.createDoubleBinding(() -> {
            var measure = new javafx.scene.text.Text();
            measure.setFont(sample.getFont());
            double em = sample.getFont().getSize();
            double longest = 7.5 * em;
            double word = 0;
            for (Label label : captions) {
                measure.setText(label.getText());
                longest = Math.max(longest, measure.getLayoutBounds().getWidth() + 2);
                for (String part : label.getText().split(" |(?<=-)")) {
                    measure.setText(part);
                    word = Math.max(word, measure.getLayoutBounds().getWidth() + 2);
                }
            }
            double cap = cardWidth.get() * 0.43;
            if (!Messages.LANGUAGE.equals("en")) {
                // Translated captions reach the cap, also when the lookup panel squeezes the card below the
                // width asked for: measure the card as it is and leave more of it to the values.
                cap = (card.getWidth() > 0 ? Math.min(card.getWidth(), cardWidth.get()) : cardWidth.get()) * 0.40;
            }
            return Math.ceil(Math.max(word, Math.min(longest, cap)));
        }, sample.fontProperty(), cardWidth, card.widthProperty());
        for (Region cell : columnCells) {
            cell.prefWidthProperty().bind(width);
            cell.maxWidthProperty().bind(width);
            if (cell instanceof Label) {
                cell.minWidthProperty().bind(width);
            }
        }
    }

    /** Marks the party whose lookup the panel shows; null clears the mark. The nodes are not rebuilt. */
    void setActiveParty(PeppolParty party) {
        activeParty = party;
        applyActiveParty();
    }

    PeppolParty activeParty() {
        return activeParty;
    }

    private void applyActiveParty() {
        for (PeppolParty party : PeppolParty.values()) {
            boolean active = party == activeParty;
            VBox section = partySections.get(party);
            if (section != null) {
                section.pseudoClassStateChanged(LOOKUP_ACTIVE, active);
            }
            Button button = partyButtons.get(party);
            if (button != null) {
                button.pseudoClassStateChanged(LOOKUP_ACTIVE, active);
            }
        }
    }

    // --- What the card says -------------------------------------------------------------------------------

    /** Invoice number (bold), type code, issue date, line items and currency. */
    static List<Row> invoiceRows(InvoiceSummary summary) {
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Messages.text("invoice.number"), valueOrDash(summary.invoiceId())));
        String type = InvoiceTypeCodes.display(summary.typeCode());
        if (!type.isEmpty()) {
            rows.add(new Row(Messages.text("type.code"), type));
        }
        rows.add(new Row(Messages.text("issue.date"), valueOrDash(isoDate(summary.issueDate()))));
        rows.add(new Row(Messages.text("line.items"), Integer.toString(summary.lineCount())));
        rows.add(new Row(Messages.text("currency"), valueOrDash(summary.currency())));
        return List.copyOf(rows);
    }

    /** Amount due (bold), grand total and tax total, each with the currency. */
    static List<Row> amountRows(InvoiceSummary summary) {
        return List.of(
            new Row(Messages.text("amount.due"), DesktopUi.amountLabel(summary.duePayable(), summary.currency()), true, false),
            new Row(Messages.text("grand.total"), DesktopUi.amountLabel(summary.grandTotal(), summary.currency())),
            new Row(Messages.text("tax.total"), DesktopUi.amountLabel(summary.taxTotal(), summary.currency())));
    }

    /** Format, XML syntax, profile, guideline and validation entry (VESID) of the opened document. */
    static List<Row> formatRows(InvoiceSummary summary, String formatName) {
        return List.of(
            new Row(Messages.text("format"), valueOrDash(formatDisplay(formatName))),
            new Row(Messages.text("xml.syntax"), DesktopUi.syntaxLabel(summary.syntaxId())),
            new Row(Messages.text("profile"), valueOrDash(summary.profileName())),
            new Row(Messages.text("guideline"), valueOrDash(summary.guidelineId())),
            new Row("VESID", valueOrDash(summary.vesId())));
    }

    /** The core names formats in English; the card says the same in the UI language. */
    private static String formatDisplay(String name) {
        if (name == null) {
            return null;
        }
        if (name.equals("Standalone XML")) {
            return Messages.text("format.standalone.xml");
        }
        if (name.equals("Hybrid PDF invoice")) {
            return Messages.text("format.hybrid.pdf.invoice");
        }
        return name.endsWith(" hybrid PDF")
            ? Messages.text("format.hybrid.pdf", name.substring(0, name.length() - " hybrid PDF".length()))
            : name;
    }

    /**
     * Company name, VAT ID (or, without one, the tax number), country and Peppol participant ID of one
     * party. The participant ID's tooltip names its scheme and the electronic address it is made of (BT-34 or
     * BT-49). An electronic address that is not a participant ID is shown as it is, as the Endpoint ID. A
     * VAT ID, tax number or country the invoice does not give has no row.
     */
    static List<Row> partyRows(PeppolParty party, InvoiceSummary summary, PeppolEndpointCandidate endpoint,
        InvoicePartyDetails details) {
        boolean seller = party == PeppolParty.SELLER;
        InvoicePartyDetails shown = details == null ? InvoicePartyDetails.empty(party) : details;
        List<Row> rows = new ArrayList<>();
        rows.add(new Row(Messages.text("company.name"), blankToUnavailable(seller ? summary.sellerName() : summary.buyerName())));
        if (!shown.vatId().isEmpty()) {
            rows.add(new Row(Messages.text("vat.id"), shown.vatId(), false, false,
                seller ? Messages.text("seller.vat.identifier.bt.31") : Messages.text("buyer.vat.identifier.bt.48")));
        } else if (!shown.taxRegistrationId().isEmpty()) {
            rows.add(new Row(Messages.text("tax.number"), shown.taxRegistrationId(), false, false,
                seller ? Messages.text("seller.tax.registration.identifier.bt.32") : Messages.text("buyer.tax.registration.identifier")));
        }
        if (!shown.countryCode().isEmpty()) {
            rows.add(new Row(Messages.text("country"), countryDisplay(shown.countryCode()), false, false,
                seller ? Messages.text("seller.country.code.bt.40") : Messages.text("buyer.country.code.bt.55")));
        }
        String address = seller ? Messages.text("seller.electronic.address.bt.34") : Messages.text("buyer.electronic.address.bt.49");
        if (endpoint != null && endpoint.eligible()) {
            rows.add(new Row(Messages.text("participant.id"), endpoint.participantId().displayValue(), false, false,
                schemeDisplay(endpoint) + "\n" + address));
        } else if (endpoint != null && !endpoint.address().isBlank()) {
            rows.add(new Row(Messages.text("endpoint.id"), endpoint.address().strip(), false, false,
                endpoint.scheme().isBlank() ? address : "schemeID " + schemeDisplay(endpoint) + "\n" + address));
        } else {
            rows.add(new Row(Messages.text("participant.id"), NOT_AVAILABLE, false, false, address));
        }
        return List.copyOf(rows);
    }

    /** "France (FR)" for a known country code, otherwise the code as the invoice gives it. */
    static String countryDisplay(String code) {
        String name = CountryNames.name(code);
        return name == null ? code.strip() : name + " (" + code.strip().toUpperCase(java.util.Locale.ROOT) + ")";
    }

    /** Whether the electronic address the invoice gives is wrong, rather than absent or of another kind. */
    static boolean isInvoiceProblem(PeppolEndpointCandidate endpoint) {
        return endpoint != null && switch (endpoint.state()) {
            case MISSING_SCHEME, INVALID_SCHEME, INVALID_VALUE -> true;
            default -> false;
        };
    }

    /** A usable participant ID enables the party's lookup; otherwise the invoice's own message says why not. */
    static LookupTarget lookupTarget(PeppolEndpointCandidate endpoint) {
        if (endpoint == null) {
            return LookupTarget.unavailable(Messages.text("no.endpoint.id.electronic.address.is.declared"));
        }
        if (endpoint.eligible()) {
            return LookupTarget.available(endpoint.participantId().displayValue());
        }
        String reason = switch (endpoint.state()) {
            case INVALID_SCHEME -> Messages.text("endpoint.INVALID_SCHEME", endpoint.scheme());
            case MISSING -> Messages.text(endpoint.scheme().isBlank() ? "endpoint.MISSING" : "endpoint.empty");
            default -> Messages.text("endpoint." + endpoint.state().name());
        };
        return LookupTarget.unavailable(reason);
    }

    static String schemeDisplay(PeppolEndpointCandidate endpoint) {
        if (endpoint == null || endpoint.scheme().isBlank()) {
            return NOT_AVAILABLE;
        }
        return endpoint.scheme() + (endpoint.schemeName().isBlank() ? "" : " — " + endpoint.schemeName());
    }

    /** A CII date in format 102 (yyyyMMdd) reads as yyyy-MM-dd, like a UBL date; anything else is kept. */
    static String isoDate(String value) {
        if (value != null && value.strip().matches("\\d{8}")) {
            String digits = value.strip();
            return digits.substring(0, 4) + "-" + digits.substring(4, 6) + "-" + digits.substring(6);
        }
        return value;
    }

    private static String blankToUnavailable(String value) {
        return value == null || value.isBlank() ? NOT_AVAILABLE : value.trim();
    }

    private static InvoicePartyDetails detailsOf(List<InvoicePartyDetails> parties, PeppolParty party) {
        if (parties == null) {
            return InvoicePartyDetails.empty(party);
        }
        return parties.stream().filter(details -> details.party() == party).findFirst()
            .orElse(InvoicePartyDetails.empty(party));
    }

    private static PeppolEndpointCandidate endpointOf(List<PeppolEndpointCandidate> endpoints, PeppolParty party) {
        if (endpoints == null) {
            return null;
        }
        return endpoints.stream().filter(endpoint -> endpoint.party() == party).findFirst().orElse(null);
    }

    // --- Nodes ----------------------------------------------------------------------------------------------

    private VBox plainSection(String title, String icon, List<Row> rows, boolean first) {
        VBox section = new VBox(6, sectionHeader(title, icon, null), rowGrid(rows));
        section.getStyleClass().add("overview-section");
        if (first) {
            section.getStyleClass().add("overview-section-first");
        }
        return section;
    }

    /**
     * The name a party's "Search Directory" button puts in the search field: the party's
     * name when it has no usable participant ID, otherwise an empty string (the button
     * looks the participant ID up instead, or is unavailable without a name).
     */
    static String directorySearchName(PeppolParty party, InvoiceSummary summary, PeppolEndpointCandidate endpoint) {
        if (lookupTarget(endpoint).enabled() || summary == null) {
            return "";
        }
        String name = party == PeppolParty.SELLER ? summary.sellerName() : summary.buyerName();
        if (name == null) {
            return "";
        }
        String collapsed = name.strip().replaceAll("\\s+", " ");
        return collapsed.length() > com.facturxutils.core.PeppolDirectoryQuery.MAX_TEXT_LENGTH
            ? collapsed.substring(0, com.facturxutils.core.PeppolDirectoryQuery.MAX_TEXT_LENGTH).strip()
            : collapsed;
    }

    private VBox partySection(PeppolParty party, InvoiceSummary summary, PeppolEndpointCandidate endpoint,
        InvoicePartyDetails details) {
        LookupTarget target = lookupTarget(endpoint);
        String searchName = directorySearchName(party, summary, endpoint);
        if (searchName.isEmpty() || !LookupPage.isSearchText(searchName)) {
            searchName = "";
        }
        if (!searchName.isEmpty()) {
            return partySection(party, summary, endpoint, details, target, searchName);
        }
        Button lookup = new Button(Messages.text("peppol.lookup"));
        lookup.getStyleClass().add("overview-party-lookup");
        lookup.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.SEARCH_ICON, DesktopUi.ICON_DEFAULT, "peppol-lookup-glyph")), 16, 16));
        lookup.setContentDisplay(ContentDisplay.LEFT);
        lookup.setMinWidth(Region.USE_PREF_SIZE);
        lookup.setDisable(!target.enabled());
        lookup.setAccessibleText(Messages.text("lookup.party.accessible", Messages.text(party == PeppolParty.SELLER ? "seller" : "buyer")));
        lookup.setAccessibleHelp(target.enabled()
            ? Messages.text("looks.up.format", target.identifier())
            : target.reason());
        lookup.setTooltip(new Tooltip(target.enabled()
            ? Messages.text("lookup.networks", target.identifier())
            : target.reason()));
        FocusKeeper.tag(lookup, "overview-lookup:" + party.name());
        lookup.setOnAction(event -> {
            if (target.enabled()) {
                lookupRequested.accept(endpoint);
            }
        });
        partyButtons.put(party, lookup);
        return partySection(party, summary, endpoint, details, target, lookup);
    }

    /** A party without a usable participant ID but with a name: "Search Directory" puts the name in the field. */
    private VBox partySection(PeppolParty party, InvoiceSummary summary, PeppolEndpointCandidate endpoint,
        InvoicePartyDetails details, LookupTarget target, String searchName) {
        Button search = new Button(Messages.text("search.directory"));
        search.getStyleClass().add("overview-party-lookup");
        search.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.SEARCH_ICON, DesktopUi.ICON_DEFAULT, "peppol-lookup-glyph")), 16, 16));
        search.setContentDisplay(ContentDisplay.LEFT);
        search.setMinWidth(Region.USE_PREF_SIZE);
        search.setAccessibleText(Messages.text("search.peppol.directory", Messages.text(party == PeppolParty.SELLER ? "seller" : "buyer")));
        search.setAccessibleHelp(Messages.text("puts.format", searchName));
        search.setTooltip(new Tooltip(Messages.text("put.this.name.in.the.peppol.search")));
        FocusKeeper.tag(search, "overview-lookup:" + party.name());
        search.setOnAction(event -> directorySearchRequested.accept(searchName));
        partyButtons.put(party, search);
        return partySection(party, summary, endpoint, details, target, search);
    }

    private VBox partySection(PeppolParty party, InvoiceSummary summary, PeppolEndpointCandidate endpoint,
        InvoicePartyDetails details, LookupTarget target, Button lookup) {
        VBox section = new VBox(6, sectionHeader(Messages.text(party == PeppolParty.SELLER ? "seller" : "buyer"),
            party == PeppolParty.SELLER ? SELLER_ICON : BUYER_ICON, lookup),
            rowGrid(partyRows(party, summary, endpoint, details)));
        if (!target.enabled()) {
            Label reason = new Label(target.reason());
            reason.setWrapText(true);
            reason.setMinWidth(0);
            reason.getStyleClass().add("peppol-action-reason");
            if (isInvoiceProblem(endpoint)) {
                // The invoice gives an electronic address the network cannot use: a warning, not a remark.
                StackPane icon = zoomedSize(new StackPane(zoomedIcon(DesktopUi.WARNING_ICON, DesktopUi.ICON_INLINE,
                    "chip-icon-warning")), 14, 14);
                icon.setMouseTransparent(true);
                reason.setGraphic(icon);
                reason.setGraphicTextGap(6);
                reason.getStyleClass().add("peppol-action-reason-warning");
            }
            section.getChildren().add(reason);
        }
        section.getStyleClass().addAll("overview-section", "overview-party-section");
        partySections.put(party, section);
        return section;
    }

    private Pane sectionHeader(String title, String iconPath, Node trailing) {
        StackPane icon = zoomedSize(new StackPane(zoomedIcon(iconPath, DesktopUi.ICON_DEFAULT, "overview-section-icon")), 16, 16);
        icon.setMouseTransparent(true);
        Label heading = new Label(title);
        heading.setMinWidth(Region.USE_PREF_SIZE);
        heading.getStyleClass().add("overview-section-title");
        HBox titleBox = new HBox(8, icon, heading);
        titleBox.setAlignment(Pos.CENTER_LEFT);
        if (trailing == null) {
            titleBox.getStyleClass().add("overview-section-header");
            return titleBox;
        }
        // The title takes the label column's width, so the button starts on the value column.
        columnCells.add(titleBox);
        // The button's own 6px of padding sits left of the value column, so its icon starts level with the values.
        Pane header;
        if (Messages.LANGUAGE.equals("en")) {
            HBox row = new HBox(ROW_HGAP, titleBox, trailing);
            HBox.setMargin(trailing, new Insets(0, 0, 0, -6));
            row.setAlignment(Pos.CENTER_LEFT);
            header = row;
        } else {
            // A translated button may not fit beside the title: it then takes a line of its own, never
            // widening the card's content past the card.
            FlowPane flow = new FlowPane(ROW_HGAP, 2, titleBox, trailing);
            FlowPane.setMargin(trailing, new Insets(0, 0, 0, -6));
            flow.setRowValignment(VPos.CENTER);
            flow.setMinWidth(0);
            header = flow;
        }
        header.getStyleClass().add("overview-section-header");
        return header;
    }

    private GridPane rowGrid(List<Row> rows) {
        // Translated values are words; in a narrow card they take the line below their caption instead of
        // breaking. English keeps the plain grid.
        GridPane grid = Messages.LANGUAGE.equals("en") ? new GridPane() : new WordKeepingRows();
        grid.setHgap(ROW_HGAP);
        grid.setVgap(4);
        grid.setMinWidth(0);
        grid.setMaxWidth(Double.MAX_VALUE);
        // The label cells share one measured width, so values line up down the card.
        ColumnConstraints labels = new ColumnConstraints();
        ColumnConstraints values = new ColumnConstraints();
        values.setMinWidth(0);
        values.setHgrow(Priority.ALWAYS);
        grid.getColumnConstraints().setAll(labels, values);
        int index = 0;
        for (Row row : rows) {
            Label label = new Label(row.label());
            label.setWrapText(true);
            label.getStyleClass().add("overview-label");
            captions.add(label);
            columnCells.add(label);
            TextArea value = selectableText(row.value());
            value.setPrefWidth(0);
            value.getStyleClass().add("overview-value");
            if (row.strong()) {
                value.getStyleClass().add("overview-strong");
            }
            if (row.mono()) {
                value.getStyleClass().add("overview-mono");
            }
            label.setLabelFor(value);
            if (row.hint() != null && !row.hint().isBlank()) {
                label.setTooltip(new Tooltip(row.hint()));
            }
            grid.add(label, 0, index);
            grid.add(value, 1, index);
            GridPane.setHgrow(value, Priority.ALWAYS);
            // A value that wraps keeps its label on its first line.
            GridPane.setValignment(label, VPos.TOP);
            index++;
        }
        return grid;
    }

    /**
     * Caption and value rows that never break a word of a value in the middle: a row whose longest word does not
     * fit beside its caption puts the value on the line below, across both columns. Identifiers, URNs and other
     * text with digits or punctuation inside still wrap anywhere.
     */
    static final class WordKeepingRows extends GridPane {
        /** A word of letters, with its hyphen if it can wrap after one, between spaces or brackets. */
        private static final Pattern WORD = Pattern.compile(
            "(?<![^\\s\\h(\\[-])\\p{L}[\\p{L}\\p{M}'’]*+-?+(?![^\\s\\h)\\].,;\\p{L}])");

        static double longestWord(TextArea value) {
            var measure = new javafx.scene.text.Text();
            measure.setFont(value.getFont());
            double longest = 0;
            for (var match = WORD.matcher(value.getText()); match.find();) {
                measure.setText(match.group());
                longest = Math.max(longest, measure.getLayoutBounds().getWidth());
            }
            return longest;
        }

        @Override
        protected double computeMinHeight(double width) {
            arrange(width);
            return super.computeMinHeight(width);
        }

        @Override
        protected double computePrefHeight(double width) {
            arrange(width);
            return super.computePrefHeight(width);
        }

        @Override
        protected void layoutChildren() {
            arrange(getWidth());
            super.layoutChildren();
        }

        private void arrange(double width) {
            if (width <= 0) {
                return;
            }
            int row = 0;
            Label caption = null;
            for (Node child : getManagedChildren()) {
                if (child instanceof Label label) {
                    caption = label;
                } else if (child instanceof TextArea value && caption != null) {
                    double beside = width - snappedLeftInset() - snappedRightInset() - caption.prefWidth(-1) - getHgap();
                    boolean below = longestWord(value) + 2 > beside;
                    place(caption, 0, row, 1);
                    place(value, below ? 0 : 1, below ? row + 1 : row, below ? 2 : 1);
                    row += below ? 2 : 1;
                }
            }
        }

        private static void place(Node node, int column, int row, int span) {
            if (!Integer.valueOf(column).equals(GridPane.getColumnIndex(node))
                || !Integer.valueOf(row).equals(GridPane.getRowIndex(node))
                || !Integer.valueOf(span).equals(GridPane.getColumnSpan(node))) {
                GridPane.setConstraints(node, column, row);
                GridPane.setColumnSpan(node, span);
            }
        }
    }
}
