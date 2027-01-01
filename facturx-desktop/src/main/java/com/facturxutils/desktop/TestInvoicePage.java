package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.core.FacturxException;
import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Company;
import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Line;
import com.facturxutils.core.TestInvoice.Process;
import com.facturxutils.core.TestInvoice.Totals;
import com.facturxutils.core.TestInvoice.VatTotal;
import java.math.BigDecimal;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.ReadOnlyDoubleProperty;
import javafx.css.PseudoClass;
import javafx.geometry.HPos;
import javafx.geometry.Pos;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.StringConverter;

/**
 * File &gt; New test invoice: a page in place of the work area, like the Peppol code lists. The country sets the
 * two fictional companies, the currency, the VAT rates and the formats; the format sets the processes (BT-23). The
 * form starts with two sample lines, and only Add discount and Add charge bring up their rows. Totals follow every
 * key. What the form does not offer is changed in the XML afterwards. Nothing here touches the network.
 *
 * <p>The page keeps what was typed while the app runs, so a second variant of a document is a few clicks away.
 */
final class TestInvoicePage {
    private static final PseudoClass INVALID = PseudoClass.getPseudoClass("invalid");
    private static final DateTimeFormatter NUMBER = DateTimeFormatter.ofPattern("'TEST-'yyyyMMdd-HHmmss", Locale.ROOT);
    /** Style classes that only tell {@link #arrangeFields} which names need their own treatment. */
    private static final String BESIDE_CONTROL = "test-invoice-name-beside";
    private static final String PRECEDING_NAME = "test-invoice-preceding-name";
    /** Below this width, at 100% zoom, the companies and totals go under the form. */
    private static final double TWO_COLUMNS = 960;
    /**
     * Below this width, at 100% zoom, the header fields stack in one column and the lines take two rows each.
     */
    private static final double COMPACT = 630;
    /**
     * The translated field names and the preceding invoice need more room than the English ones: below this width
     * they stand above their controls, two pairs to a row, so they cost no width.
     */
    private static final double NAMES_BESIDE = Messages.LANGUAGE.equals("en") ? COMPACT : 780;

    private final VBox page = new VBox(10);
    private final ComboBox<Country> country = combo(value -> Messages.LANGUAGE.equals("en") ? value.label() : CountryNames.name(value.code()));
    private final ComboBox<Format> format = combo(Format::label);
    private final ComboBox<Process> process = combo(value -> Messages.text("process." + value.name())
        + (value.value().isEmpty() ? "" : " · " + value.value()));
    private final RadioButton invoiceType = new RadioButton(Messages.text("invoice"));
    private final RadioButton creditNoteType = new RadioButton(Messages.text("credit.note"));
    private final TextField number = new TextField();
    private final TextField issueDate = new TextField();
    private final ReadOnlyDoubleProperty dateHeight = issueDate.heightProperty();
    private final TextField precedingNumber = new TextField("TEST-0000");
    private final TextField precedingDate = new TextField();
    private final Label countryNote = new Label();
    private final GridPane lineGrid = new GridPane();
    private final List<LineRow> lines = new ArrayList<>();
    private final List<AdjustmentRow> adjustments = new ArrayList<>();
    private final Button addLine = DesktopUi.quietTextButton(DesktopUi.PLUS_ICON, Messages.text("add.line"), Messages.text("add.line"));
    private final Button addDiscount = DesktopUi.quietTextButton(DesktopUi.PLUS_ICON, Messages.text("add.discount"), Messages.text("add.discount"));
    private final Button addCharge = DesktopUi.quietTextButton(DesktopUi.PLUS_ICON, Messages.text("add.charge"), Messages.text("add.charge"));
    private final GridPane parties = new GridPane();
    private final GridPane totals = new GridPane();
    /** The labels of the shown totals, row by row, and which of the rows are sums. */
    private final List<Label> totalNames = new ArrayList<>();
    private final List<Label> totalValues = new ArrayList<>();
    private List<String> vatRates = List.of();
    private List<Boolean> totalSums = List.of();
    private final Label problem = new Label();
    private final Button goToField = new Button(Messages.text("go.to.field"));
    private final Button create = new Button(Messages.text("create.and.open"));
    private final BooleanBinding twoColumns;
    private final BooleanBinding compact;
    /** True while the header fields have their names above them, which only translated names do. */
    private final BooleanBinding namesAbove;
    private final Label dateHint = new Label(Messages.text("date.format"));
    private final Label numberHint = new Label();
    /** True while the form itself changes several controls, so the totals are worked out once at the end. */
    private boolean updating;

    TestInvoicePage(Consumer<TestInvoice> onCreate, Runnable close) {
        page.getStyleClass().addAll("about-page", "test-invoice-page");
        page.setMinSize(0, 0);

        country.getItems().setAll(Country.values());
        ToggleGroup types = new ToggleGroup();
        invoiceType.setToggleGroup(types);
        creditNoteType.setToggleGroup(types);
        invoiceType.setSelected(true);
        LocalDate today = LocalDate.now();
        issueDate.setText(today.toString());
        precedingDate.setText(today.minusDays(30).toString());
        newNumber();
        for (TextField date : List.of(issueDate, precedingDate)) {
            date.setPromptText(Messages.text("date.format"));
        }

        create.getStyleClass().add("primary-action");
        create.setMaxWidth(Double.MAX_VALUE);
        create.setAccessibleHelp(Messages.text("choose.where.to.save.the.test.invoice"));
        create.setOnAction(event -> {
            TestInvoice invoice = read();
            if (invoice != null) {
                onCreate.accept(invoice);
            }
        });
        problem.setWrapText(true);
        problem.getStyleClass().add("test-invoice-problem");
        problem.setMinHeight(Region.USE_PREF_SIZE);

        GridPane columns = new GridPane();
        columns.getStyleClass().add("test-invoice-columns");
        VBox linesSection = linesSection();
        GridPane fields = fields();
        var cells = fields.getChildren().stream().map(FieldCell::new).toList();
        Region form = card(fields, linesSection);
        compact = form.widthProperty().lessThan(DesktopUi.interfaceZoom().multiply(COMPACT));
        namesAbove = form.widthProperty().lessThan(DesktopUi.interfaceZoom().multiply(NAMES_BESIDE))
            .and(compact.not());
        compact.subscribe(small -> arrangeFields(fields, cells));
        namesAbove.subscribe(above -> arrangeFields(fields, cells));
        compact.subscribe(small -> {
            if (!lines.isEmpty()) {
                Node focus = page.getScene() == null ? null : page.getScene().getFocusOwner();
                boolean restore = DesktopUi.isInside(focus, lineGrid);
                rebuildRows();
                if (restore) {
                    focus.requestFocus();
                }
            }
        });
        Label totalsTitle = section(Messages.text("totals"));
        totalsTitle.getStyleClass().add("test-invoice-next-section");
        // The message is under the button, so the button keeps its place when a message comes and goes.
        goToField.getStyleClass().add("link-button");
        goToField.managedProperty().bind(goToField.visibleProperty());
        goToField.setOnAction(event -> page.lookupAll(".text-field:invalid").stream()
            .filter(Node::isVisible).findFirst().ifPresent(Node::requestFocus));
        Region side = card(parties, totalsTitle, totals, create, problem, goToField);
        form.setMinWidth(0);
        side.setMinWidth(0);
        GridPane.setValignment(form, VPos.TOP);
        GridPane.setValignment(side, VPos.TOP);
        columns.add(form, 0, 0);
        columns.add(side, 0, 1);
        ScrollPane scroll = new ScrollPane(columns);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("about-scroll");
        VBox.setVgrow(scroll, Priority.ALWAYS);
        ColumnConstraints left = new ColumnConstraints();
        ColumnConstraints right = new ColumnConstraints();
        right.setPercentWidth(30);
        // A field: a binding that nothing holds is garbage-collected and stops following the width.
        twoColumns = scroll.widthProperty().greaterThanOrEqualTo(DesktopUi.interfaceZoom().multiply(TWO_COLUMNS));
        twoColumns.subscribe(wide -> {
            left.setPercentWidth(wide ? 70 : 100);
            columns.getColumnConstraints().setAll(wide ? List.of(left, right) : List.of(left));
            GridPane.setConstraints(side, wide ? 1 : 0, wide ? 0 : 1);
            // Last on the form's card, or under both cards when they stand on each other: it moves nothing.
            linesSection.getChildren().remove(countryNote);
            columns.getChildren().remove(countryNote);
            if (wide) {
                linesSection.getChildren().add(countryNote);
            } else {
                columns.add(countryNote, 0, 2);
            }
        });
        Label beta = new Label(Messages.text("this.form.makes.basic.invoices.only.and"));
        beta.setWrapText(true);
        beta.setMinHeight(Region.USE_PREF_SIZE);
        beta.getStyleClass().add("about-text");
        page.getChildren().setAll(header(close), beta, scroll);

        country.valueProperty().addListener((obs, was, now) -> countryChanged(was, now));
        format.valueProperty().addListener((obs, was, now) -> formatChanged());
        types.selectedToggleProperty().addListener((obs, was, now) -> formatChanged());
        process.valueProperty().addListener((obs, was, now) -> refresh());
        for (TextField field : List.of(number, issueDate, precedingNumber, precedingDate)) {
            field.textProperty().addListener((obs, was, now) -> refresh());
        }
        country.setValue(Country.FRANCE);
    }

    Region node() {
        return page;
    }

    /** Focuses the first choice once the page is laid out (a just-added node cannot take focus yet). */
    void focusFirst() {
        Platform.runLater(country::requestFocus);
    }

    /** After a file was made, the next one gets its own number. */
    void newNumber() {
        number.setText(LocalDateTime.now().format(NUMBER));
    }

    private HBox header(Runnable close) {
        Label title = new Label(Messages.text("new.test.invoice.beta"));
        title.getStyleClass().add("about-page-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label escHint = new Label(Messages.shortcut("@esc@"));
        escHint.getStyleClass().add("about-text");
        escHint.setMinWidth(Region.USE_PREF_SIZE);
        Button closeButton = new Button(Messages.text("close"));
        closeButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.CLOSE_ICON, DesktopUi.ICON_INLINE, "about-close-glyph")), 14, 14));
        closeButton.setContentDisplay(ContentDisplay.LEFT);
        closeButton.setAccessibleText(Messages.text("close.new.test.invoice"));
        closeButton.setTooltip(new Tooltip(Messages.text("close.new.test.invoice.esc")));
        closeButton.setOnAction(event -> close.run());
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        closeButton.getStyleClass().add("page-close-button");
        HBox header = new HBox(12, title, spacer, escHint, closeButton);
        header.setAlignment(Pos.CENTER_LEFT);
        return header;
    }

    private GridPane fields() {
        GridPane grid = new GridPane();
        grid.getStyleClass().add("test-invoice-fields");
        grid.addRow(0, name(Messages.text("country"), country), country, name(Messages.text("format"), format), format);
        grid.add(name(Messages.text("process.bt.23"), process), 0, 1);
        grid.add(process, 1, 1, 3, 1);
        HBox type = new HBox(18, invoiceType, creditNoteType);
        type.setAlignment(Pos.CENTER_LEFT);
        Label typeName = new Label(Messages.text("type"));
        typeName.getStyleClass().add("overview-label");
        // The invoice a credit note is about stands at the right of the Type row, in room that is always there:
        // choosing Credit note shows it without moving anything.
        Label precedingName = name(Messages.text("preceding.invoice"), precedingNumber);
        // Keep room for the format picker even with a long label such as the German one.
        precedingName.setWrapText(true);
        precedingName.getStyleClass().add(PRECEDING_NAME);
        precedingName.setStyle("-fx-max-width: 10em;");
        precedingName.setMinHeight(Region.USE_PREF_SIZE);
        Label precedingDateName = rowName(precedingDate);
        precedingDateName.setText(Messages.text("its.date"));
        precedingNumber.setMinWidth(0);
        precedingDate.getStyleClass().add("test-invoice-date");
        precedingDate.setTooltip(new Tooltip(Messages.text("date.of.the.preceding.invoice")));
        HBox.setHgrow(precedingNumber, Priority.ALWAYS);
        HBox preceding = new HBox(6, precedingNumber, precedingDate, precedingDateName);
        grid.add(typeName, 0, 2);
        grid.add(type, 1, 2);
        grid.add(precedingName, 2, 2);
        grid.add(preceding, 3, 2);
        for (Node node : List.of(precedingName, preceding)) {
            node.visibleProperty().bind(creditNoteType.selectedProperty());
        }
        numberHint.getStyleClass().add("test-invoice-problem");
        numberHint.visibleProperty().bind(numberHint.textProperty().isNotEmpty());
        numberHint.managedProperty().bind(numberHint.visibleProperty());
        dateHint.getStyleClass().add("overview-label");
        for (Label hint : List.of(numberHint, dateHint)) {
            hint.setMinHeight(Region.USE_PREF_SIZE);
            hint.setWrapText(true);
        }
        grid.addRow(3, name(Messages.text("invoice.number"), number), new VBox(3, number, numberHint),
            name(Messages.text("issue.date"), issueDate), new VBox(3, issueDate, dateHint));
        for (Node child : grid.getChildren()) {
            if (GridPane.getRowIndex(child) == 3) {
                GridPane.setValignment(child, VPos.TOP);
                if (child instanceof Label label) {
                    label.getStyleClass().add(BESIDE_CONTROL);
                    label.minHeightProperty().bind(dateHeight);
                    label.setAlignment(Pos.CENTER_LEFT);
                }
            }
        }
        return grid;
    }

    /** Restore the original grid positions when a stacked form widens again. */
    private record FieldCell(Node node, int column, int row, Integer span) {
        FieldCell(Node node) {
            this(node, GridPane.getColumnIndex(node), GridPane.getRowIndex(node), GridPane.getColumnSpan(node));
        }
    }

    /**
     * One of three arrangements of the header fields: name and control beside each other in two pairs to a row;
     * the same pairs with each name above its control; or everything in one column.
     */
    private void arrangeFields(GridPane grid, List<FieldCell> cells) {
        boolean small = compact.get();
        boolean above = namesAbove.get();
        ColumnConstraints control = new ColumnConstraints();
        control.setHgrow(Priority.ALWAYS);
        control.setMinWidth(0);
        if (small) {
            grid.getColumnConstraints().setAll(control);
        } else if (above) {
            control.setPercentWidth(50);
            ColumnConstraints second = new ColumnConstraints();
            second.setPercentWidth(50);
            grid.getColumnConstraints().setAll(control, second);
        } else {
            ColumnConstraints name = new ColumnConstraints();
            name.setMinWidth(Region.USE_PREF_SIZE);
            ColumnConstraints secondName = new ColumnConstraints();
            secondName.setMinWidth(Region.USE_PREF_SIZE);
            control.setPercentWidth(Messages.LANGUAGE.equals("en") ? 33 : 30);
            ColumnConstraints second = new ColumnConstraints();
            second.setMinWidth(0);
            second.setHgrow(Priority.ALWAYS);
            grid.getColumnConstraints().setAll(name, control, secondName, second);
        }
        int row = 0;
        for (FieldCell cell : cells) {
            Node node = cell.node();
            if (above) {
                // Columns 0 and 1 are the first pair, 2 and 3 the second; the control goes under its name.
                GridPane.setConstraints(node, cell.column() / 2, cell.row() * 2 + cell.column() % 2);
                GridPane.setColumnSpan(node, cell.span() != null && cell.span() > 1 ? 2 : 1);
            } else {
                GridPane.setConstraints(node, small ? 0 : cell.column(), small ? row++ : cell.row());
                GridPane.setColumnSpan(node, small ? Integer.valueOf(1) : cell.span());
            }
            node.managedProperty().unbind();
            // In one column the hidden preceding invoice closes its gap; beside or under the Type row it keeps
            // its place, so choosing Credit note moves nothing.
            if (small) {
                node.managedProperty().bind(node.visibleProperty());
            } else {
                node.setManaged(true);
            }
            if (node instanceof Label label) {
                if (label.getStyleClass().contains(BESIDE_CONTROL)) {
                    label.minHeightProperty().unbind();
                    if (above) {
                        label.setMinHeight(Region.USE_PREF_SIZE);
                    } else {
                        label.minHeightProperty().bind(dateHeight);
                    }
                }
                if (label.getStyleClass().contains(PRECEDING_NAME)) {
                    // Beside its control the name must leave room for the format picker.
                    label.setStyle(above ? "" : "-fx-max-width: 10em;");
                }
            }
        }
    }

    private VBox linesSection() {
        lineGrid.getStyleClass().add("test-invoice-lines");
        addLine.setOnAction(event -> {
            Country chosen = country.getValue();
            BigDecimal rate = chosen.vatRates().stream()
                .filter(known -> lines.stream().noneMatch(line -> known.equals(line.rate.getValue())))
                .findFirst().orElse(chosen.vatRates().getFirst());
            LineRow row = new LineRow(new Line(Messages.text("item", lines.size() + 1), BigDecimal.ONE, new BigDecimal("100.00"), rate));
            lines.add(row);
            rebuildRows();
            row.description.requestFocus();
        });
        addDiscount.setOnAction(event -> addAdjustment(false));
        addCharge.setOnAction(event -> addAdjustment(true));
        var add = new javafx.scene.layout.FlowPane(4, 4, addLine, addDiscount, addCharge);
        add.setAlignment(Pos.CENTER_LEFT);
        countryNote.setWrapText(true);
        countryNote.setMinHeight(Region.USE_PREF_SIZE);
        countryNote.getStyleClass().add("about-text");
        countryNote.managedProperty().bind(countryNote.visibleProperty());
        countryNote.visibleProperty().bind(countryNote.textProperty().isNotEmpty());
        VBox section = new VBox(8, section(Messages.text("lines")), lineGrid, add);
        section.setMinWidth(0);
        return section;
    }

    private void addAdjustment(boolean charge) {
        AdjustmentRow row = new AdjustmentRow(charge);
        adjustments.add(row);
        rebuildRows();
        row.amount.requestFocus();
        row.amount.selectAll();
    }

    private void countryChanged(Country was, Country now) {
        updating = true;
        format.getItems().setAll(now.formats());
        format.setValue(now.formats().getFirst());
        countryNote.setText(Messages.LANGUAGE.equals("en") || now.note().isEmpty() ? now.note()
            : Messages.text("domestic", "AEAT"));
        List<Line> samples = now.sampleLines();
        if (lines.isEmpty()) {
            samples.forEach(line -> lines.add(new LineRow(line)));
        }
        // The standard rate stays the standard rate, zero stays zero, any other becomes the sample's lower rate.
        Function<BigDecimal, BigDecimal> translate = rate -> was == null || rate == null ? rate
            : rate.equals(was.vatRates().getFirst()) ? now.vatRates().getFirst()
            : rate.signum() == 0 ? now.vatRates().getLast()
            : samples.getLast().vatRate();
        for (LineRow row : lines) {
            setRates(row.rate, now, translate.apply(row.rate.getValue()));
        }
        for (AdjustmentRow row : adjustments) {
            row.invoiceRate = translate.apply(row.invoiceRate);
        }
        showParties(now);
        updating = false;
        formatChanged();
        rebuildRows();
    }

    private void formatChanged() {
        if (updating || format.getValue() == null) {
            return;
        }
        updating = true;
        List<Process> offered = TestInvoice.processes(country.getValue(), format.getValue(), creditNoteType.isSelected());
        Process chosen = process.getValue();
        process.getItems().setAll(offered);
        process.setValue(chosen != null && offered.contains(chosen) ? chosen : offered.getFirst());
        // One choice is no choice, but it still says what the XML will hold.
        process.setDisable(offered.size() == 1);
        updating = false;
        refresh();
    }

    private static void setRates(ComboBox<BigDecimal> box, Country country, BigDecimal value) {
        box.getItems().setAll(country.vatRates());
        box.setValue(value);
    }

    private static HBox compactHeading(String text, Button remove) {
        Label label = new Label(text);
        label.getStyleClass().add("overview-label");
        label.setMaxWidth(Double.MAX_VALUE);
        HBox.setHgrow(label, Priority.ALWAYS);
        HBox heading = new HBox(6, label, remove);
        heading.setAlignment(Pos.CENTER_LEFT);
        return heading;
    }

    private static VBox labelled(String text, Node field) {
        Label label = new Label(text);
        label.getStyleClass().add("overview-label");
        VBox box = new VBox(3, label, field);
        box.setMinWidth(0);
        return box;
    }

    /** Reflow existing controls without discarding the values or row relationships. */
    private void rebuildRows() {
        updating = true;
        lineGrid.getChildren().clear();
        String currency = country.getValue().currency();
        boolean small = compact.get();
        lineGrid.getColumnConstraints().clear();
        for (int column = 0; column < (small ? 2 : 6); column++) {
            ColumnConstraints constraints = new ColumnConstraints();
            if (small) {
                constraints.setPercentWidth(50);
            } else {
                constraints.setMinWidth(column == 0 ? 0 : Region.USE_PREF_SIZE);
                constraints.setHgrow(column == 0 ? Priority.ALWAYS : Priority.NEVER);
            }
            lineGrid.getColumnConstraints().add(constraints);
        }
        String price = Messages.text("net.price.format", currency);
        if (!small) {
            int column = 0;
            for (String title : List.of(Messages.text("description"), Messages.text("quantity"), price, Messages.text("vat"), Messages.text("amount"))) {
                Label heading = new Label(title);
                heading.getStyleClass().add("overview-label");
                GridPane.setHalignment(heading, column == 0 || column == 3 ? HPos.LEFT : HPos.RIGHT);
                lineGrid.add(heading, column++, 0);
            }
        }
        int row = small ? 0 : 1;
        for (int index = 0; index < lines.size(); index++) {
            LineRow line = lines.get(index);
            line.named(Messages.text("line", index + 1));
            line.remove.setVisible(lines.size() > 1);
            Node[] cells = line.nodes();
            if (small) {
                lineGrid.add(compactHeading(Messages.text("field.description.format", Messages.text("line", index + 1)), line.remove), 0, row++, 2, 1);
                lineGrid.add(cells[0], 0, row++, 2, 1);
                lineGrid.addRow(row++, labelled(Messages.text("quantity"), cells[1]), labelled(price, cells[2]));
                lineGrid.addRow(row++, labelled(Messages.text("vat"), cells[3]), labelled(Messages.text("amount"), cells[4]));
            } else {
                lineGrid.addRow(row++, cells);
            }
        }
        for (int index = 0; index < adjustments.size(); index++) {
            AdjustmentRow adjustment = adjustments.get(index);
            adjustment.targetsChanged();
            adjustment.named(Messages.text(adjustment.charge ? "freight.charge" : "discount", index + 1));
            if (small) {
                lineGrid.add(adjustment.what, 0, row++, 2, 1);
                lineGrid.addRow(row++, labelled(price, adjustment.amount), labelled(Messages.text("vat"), adjustment.rate));
                lineGrid.add(compactHeading(Messages.text("amount"), adjustment.remove), 0, row);
                lineGrid.add(adjustment.shown, 1, row++);
                continue;
            }
            lineGrid.add(adjustment.what, 0, row, 2, 1);
            lineGrid.add(adjustment.amount, 2, row);
            lineGrid.add(adjustment.rate, 3, row);
            lineGrid.add(adjustment.shown, 4, row);
            lineGrid.add(adjustment.remove, 5, row++);
        }
        addLine.setDisable(lines.size() >= TestInvoice.MAX_LINES);
        addDiscount.setDisable(adjustments.size() >= TestInvoice.MAX_ADJUSTMENTS);
        addCharge.setDisable(adjustments.size() >= TestInvoice.MAX_ADJUSTMENTS);
        updating = false;
        refresh();
    }

    /** Works out the amounts again and marks what cannot be used. */
    private void refresh() {
        if (updating || process.getValue() == null) {
            return;
        }
        List<Line> readLines = new ArrayList<>();
        List<Adjustment> readAdjustments = new ArrayList<>();
        String message = readRows(readLines, readAdjustments);
        boolean complete = message == null;
        Totals sums = complete ? Totals.of(readLines, readAdjustments, process.getValue().alreadyPaid()) : null;
        showTotals(sums);
        Format chosen = format.getValue();
        boolean fatturaPa = chosen == Format.FATTURAPA;
        // KSeF takes fewer years than the other formats.
        String[] years = chosen == Format.KSEF ? new String[] {"2017", "2048"} : new String[] {"2000", "2099"};
        boolean numberValid = TestInvoice.isValidNumber(chosen, number.getText());
        boolean precedingValid = !creditNoteType.isSelected() || TestInvoice.isValidNumber(chosen, precedingNumber.getText());
        boolean precedingDateValid = !creditNoteType.isSelected() || date(precedingDate) != null;
        mark(number, numberValid);
        boolean dateValid = date(issueDate) != null;
        mark(issueDate, dateValid);
        numberHint.setText(numberValid ? "" : Messages.text(fatturaPa ? "number.hint.fatturapa" : "1.35.letters.digits.or"));
        number.setAccessibleHelp(numberHint.getText());
        dateHint.setText(dateValid ? Messages.text("date.format") : Messages.text("date.hint", (Object[]) years));
        if (dateValid != dateHint.getStyleClass().contains("overview-label")) {
            dateHint.getStyleClass().setAll("label", dateValid ? "overview-label" : "test-invoice-problem");
        }
        issueDate.setAccessibleHelp(dateHint.getText());
        mark(precedingNumber, precedingValid);
        mark(precedingDate, precedingDateValid);
        if (!numberValid) {
            message = Messages.text(fatturaPa ? "invoice.number.fatturapa" : "invoice.number.1.to.35.letters.digits");
        } else if (!dateValid) {
            message = Messages.text("issue.date.use.yyyy.mm.dd.from", (Object[]) years);
        } else if (!precedingValid) {
            message = Messages.text(fatturaPa ? "preceding.invoice.fatturapa" : "preceding.invoice.1.to.35.letters.digits");
        } else if (!precedingDateValid) {
            message = Messages.text("preceding.invoice.date.use.yyyy.mm.dd", (Object[]) years);
        } else if (complete) {
            try {
                build(readLines, readAdjustments);
            } catch (FacturxException refused) {
                message = switch (refused.getCode()) {
                    case TEST_DISCOUNT -> discountProblem(sums);
                    case TEST_LATIN_DESCRIPTION -> Messages.text("core.TEST_LATIN_DESCRIPTION");
                    default -> Messages.detailedError(refused);
                };
            }
        }
        problem.setText(message == null ? "" : message);
        problem.setVisible(message != null);
        problem.setManaged(message != null);
        goToField.setVisible(message != null && (!complete || !numberValid || !dateValid || !precedingValid || !precedingDateValid));
        create.setDisable(message != null);
    }

    /** Which of the two discount rules refused the invoice, in the UI language. */
    private static String discountProblem(Totals sums) {
        if (sums.lineAmounts().stream().anyMatch(amount -> amount.signum() < 0)) {
            return Messages.text("test.invoice.discount.line");
        }
        return Messages.text("test.invoice.discount.rate", sums.vat().stream()
            .filter(vat -> vat.taxable().signum() < 0).findFirst().orElseThrow().rate().toPlainString());
    }

    /** Reads every row it can; null, or what is wrong with the first one that cannot be used. */
    private String readRows(List<Line> readLines, List<Adjustment> readAdjustments) {
        String message = null;
        for (LineRow row : lines) {
            try {
                Line line = row.read();
                readLines.add(line);
                row.shown.setText(money(line.amount()));
            } catch (FacturxException invalid) {
                row.shown.setText("—");
                message = message == null ? row.problem() : message;
            }
        }
        for (AdjustmentRow row : adjustments) {
            try {
                Adjustment adjustment = row.read();
                readAdjustments.add(adjustment);
                row.shown.setText((row.charge ? "" : "−") + money(adjustment.amount()));
            } catch (FacturxException invalid) {
                row.shown.setText("—");
                message = message == null ? Messages.text("test.invoice.adjustment.range") : message;
            }
        }
        return message;
    }

    private TestInvoice read() {
        List<Line> readLines = new ArrayList<>();
        List<Adjustment> readAdjustments = new ArrayList<>();
        try {
            return readRows(readLines, readAdjustments) == null ? build(readLines, readAdjustments) : null;
        } catch (FacturxException refused) {
            return null;
        }
    }

    private TestInvoice build(List<Line> readLines, List<Adjustment> readAdjustments) {
        return new TestInvoice(country.getValue(), format.getValue(), process.getValue(), creditNoteType.isSelected(),
            number.getText(), date(issueDate), precedingNumber.getText(), date(precedingDate), readLines,
            readAdjustments);
    }

    private LocalDate date(TextField field) {
        try {
            LocalDate date = LocalDate.parse(field.getText().strip());
            return TestInvoice.isValidDate(format.getValue(), date) ? date : null;
        } catch (DateTimeParseException invalid) {
            return null;
        }
    }

    private void showParties(Country chosen) {
        parties.getChildren().clear();
        parties.getStyleClass().setAll("test-invoice-facts");
        int row = 0;
        row = showParty(Messages.text("seller"), chosen, chosen.seller(), row);
        showParty(Messages.text("buyer"), chosen, chosen.buyer(), row);
    }

    private int showParty(String title, Country chosen, Company company, int row) {
        Label heading = section(title);
        parties.add(heading, 0, row++, 2, 1);
        if (row > 1) {
            heading.getStyleClass().add("test-invoice-next-section");
        }
        String[][] facts = {{Messages.text("name"), company.name()}, {Messages.text("address"), company.address(chosen)},
            {Messages.text("vat.id"), company.vatId()}, {Messages.text("peppol.id"), company.participantId()}};
        for (String[] fact : facts) {
            fact(parties, row++, fact[0], fact[1], HPos.LEFT, "overview-value");
        }
        return row;
    }

    /** One row of the totals: its name, its value, and whether it is a sum in bold. */
    private record TotalRow(String name, String value, boolean sum) {
    }

    /**
     * Shows the totals; null while an amount cannot be read. The rows stay and only their texts change, so nothing
     * under them moves while the user types; the grid is built again only when a VAT rate or the payment adds or
     * removes a row.
     */
    private void showTotals(Totals sums) {
        if (sums == null) {
            totalValues.forEach(value -> value.setText("—"));
            for (int index = 0; index < vatRates.size(); index++) {
                totalNames.get(index + 1).setText(Messages.text("vat.total", vatRates.get(index), "—"));
            }
            return;
        }
        String currency = " " + country.getValue().currency();
        List<TotalRow> rows = new ArrayList<>();
        rows.add(new TotalRow(Messages.text("net"), money(sums.net()), false));
        vatRates = sums.vat().stream().map(vat -> vat.rate().toPlainString()).toList();
        for (VatTotal vat : sums.vat()) {
            rows.add(new TotalRow(Messages.text("vat.total", vat.rate().toPlainString(), money(vat.taxable())), money(vat.tax()), false));
        }
        rows.add(new TotalRow(Messages.text("total"), money(sums.total()) + currency, true));
        if (process.getValue().alreadyPaid()) {
            rows.add(new TotalRow(Messages.text("paid"), "−" + money(sums.paid()), false));
            rows.add(new TotalRow(Messages.text("amount.due"), money(sums.due()) + currency, true));
        }
        if (!rows.stream().map(TotalRow::sum).toList().equals(totalSums)) {
            totalSums = rows.stream().map(TotalRow::sum).toList();
            totals.getChildren().clear();
            totals.getStyleClass().setAll("test-invoice-facts");
            totalNames.clear();
            totalValues.clear();
            for (TotalRow row : rows) {
                int index = totalNames.size();
                fact(totals, index, row.name(), row.value(), HPos.RIGHT, row.sum() ? "test-invoice-total" : "overview-value");
                totalNames.add((Label) totals.getChildren().get(2 * index));
                totalValues.add((Label) totals.getChildren().get(2 * index + 1));
            }
            return;
        }
        for (int index = 0; index < rows.size(); index++) {
            totalNames.get(index).setText(rows.get(index).name());
            totalValues.get(index).setText(rows.get(index).value());
        }
    }

    private static void fact(GridPane grid, int row, String name, String value, HPos alignment, String styleClass) {
        Label label = new Label(name);
        label.getStyleClass().add("overview-label");
        label.setMinWidth(Region.USE_PREF_SIZE);
        Label text = new Label(value);
        text.setWrapText(true);
        text.setMinHeight(Region.USE_PREF_SIZE);
        text.getStyleClass().add(styleClass);
        GridPane.setHalignment(text, alignment);
        GridPane.setValignment(label, VPos.TOP);
        GridPane.setHgrow(text, Priority.ALWAYS);
        grid.addRow(row, label, text);
    }

    private static String money(BigDecimal amount) {
        DecimalFormat pattern = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.ROOT));
        pattern.setNegativePrefix("−");
        return pattern.format(amount);
    }

    private static void mark(Node field, boolean valid) {
        field.pseudoClassStateChanged(INVALID, !valid);
    }

    /** A decimal with a point, as the XML writes it; null for anything else. */
    private static BigDecimal decimal(TextField field) {
        String text = field.getText().strip();
        return text.matches("[0-9]{1,6}([.][0-9]{1,6})?") ? new BigDecimal(text) : null;
    }

    private static VBox card(Node... content) {
        VBox card = new VBox(10, content);
        card.getStyleClass().addAll("about-card", "test-invoice-card");
        return card;
    }

    private static Label section(String title) {
        Label label = new Label(title);
        label.getStyleClass().add("about-section-title");
        return label;
    }

    /** A visible name; a combo box and a text field take their accessible name only from a linked label. */
    private static Label name(String text, Node control) {
        Label label = new Label(text);
        label.getStyleClass().add("overview-label");
        label.setLabelFor(control);
        return label;
    }

    private static <T> ComboBox<T> combo(Function<T, String> words) {
        ComboBox<T> box = new ComboBox<>();
        box.setConverter(new StringConverter<>() {
            @Override
            public String toString(T value) {
                return value == null ? "" : words.apply(value);
            }

            @Override
            public T fromString(String text) {
                throw new UnsupportedOperationException();
            }
        });
        box.setMinWidth(0);
        box.setMaxWidth(Double.MAX_VALUE);
        box.setVisibleRowCount(11);
        return box;
    }

    /** A hidden label that names a control of a row, such as "Line 2 quantity". */
    private static Label rowName(Node control) {
        Label name = new Label();
        name.setLabelFor(control);
        name.setVisible(false);
        name.setManaged(false);
        return name;
    }

    private abstract class Row {
        final ComboBox<BigDecimal> rate = combo(value -> value.toPlainString() + " %");
        final Label rateName = rowName(rate);
        final Label shown = new Label();
        final Button remove = DesktopUi.quietIconButton(DesktopUi.CLOSE_ICON, Messages.text("remove.action"));

        Row() {
            rate.getStyleClass().add("test-invoice-rate");
            rate.valueProperty().addListener((obs, was, now) -> refresh());
            shown.getStyleClass().add("test-invoice-amount");
            GridPane.setHalignment(shown, HPos.RIGHT);
        }

        TextField number(String text, String styleClass) {
            TextField field = new TextField(text);
            field.getStyleClass().addAll("test-invoice-number", styleClass);
            field.textProperty().addListener((obs, was, now) -> refresh());
            return field;
        }

        void nameRemove(String row) {
            remove.setAccessibleText(Messages.text("remove.row", row));
            remove.getTooltip().setText(Messages.text("remove.row", row));
            rateName.setText(Messages.text("vat.rate.format", row));
        }
    }

    private final class LineRow extends Row {
        final TextField description;
        final TextField quantity;
        final TextField price;
        final Label descriptionName;
        final Label quantityName;
        final Label priceName;

        LineRow(Line line) {
            description = new TextField(line.description());
            description.textProperty().addListener((obs, was, now) -> refresh());
            quantity = number(line.quantity().toPlainString(), "test-invoice-quantity");
            price = number(line.netPrice().toPlainString(), "test-invoice-price");
            descriptionName = rowName(description);
            quantityName = rowName(quantity);
            priceName = rowName(price);
            setRates(rate, country.getValue(), line.vatRate());
            rate.valueProperty().addListener((obs, was, now) -> adjustments.stream()
                .filter(adjustment -> adjustment.line == this).forEach(AdjustmentRow::showRate));
            remove.setOnAction(event -> {
                int index = lines.indexOf(this);
                lines.remove(index);
                adjustments.removeIf(adjustment -> adjustment.line == this);
                rebuildRows();
                lines.get(Math.min(index, lines.size() - 1)).description.requestFocus();
            });
        }

        void named(String name) {
            descriptionName.setText(Messages.text("field.description.format", name));
            quantityName.setText(Messages.text("field.quantity.format", name));
            priceName.setText(Messages.text("row.net.price", name));
            nameRemove(name);
        }

        Node[] nodes() {
            return new Node[] {new StackPane(description, descriptionName), new StackPane(quantity, quantityName),
                new StackPane(price, priceName), new StackPane(rate, rateName), shown, remove};
        }

        /** What is wrong with the first unusable field, in the order the invoice checks them. */
        String problem() {
            if (description.getPseudoClassStates().contains(INVALID)) {
                return Messages.text("test.invoice.description.range");
            }
            return Messages.text(quantity.getPseudoClassStates().contains(INVALID)
                ? "test.invoice.quantity.range" : "test.invoice.price.range");
        }

        Line read() {
            BigDecimal one = BigDecimal.ONE;
            String text = description.getText();
            // Each field is tried alone, so every wrong one is marked, not only the first.
            mark(description, valid(() -> new Line(text, one, one, one)));
            mark(quantity, valid(() -> new Line("x", decimal(quantity), one, one)));
            mark(price, valid(() -> new Line("x", one, decimal(price), one)));
            return new Line(text, decimal(quantity), decimal(price), rate.getValue());
        }
    }

    private static boolean valid(Runnable reading) {
        try {
            reading.run();
            return true;
        } catch (FacturxException invalid) {
            return false;
        }
    }

    /** A discount or freight charge on one line or on the whole invoice. */
    private final class AdjustmentRow extends Row {
        final boolean charge;
        /** The index of a line, or {@link Adjustment#WHOLE_INVOICE}. */
        final ComboBox<Integer> target = combo(index ->
            index == Adjustment.WHOLE_INVOICE ? Messages.text("on.the.whole.invoice") : Messages.text("on.line", index + 1));
        final Label targetName = rowName(target);
        final TextField amount;
        final Label amountName;
        final HBox what;
        /** Null for the whole invoice. */
        LineRow line;
        /** The rate chosen for the whole invoice; on a line the line's own rate counts and is shown. */
        BigDecimal invoiceRate;

        AdjustmentRow(boolean charge) {
            this.charge = charge;
            amount = number(charge ? "15.00" : "50.00", "test-invoice-price");
            amountName = rowName(amount);
            invoiceRate = lines.getFirst().rate.getValue();
            Label kind = new Label(charge ? Messages.text("charge.label") : Messages.text("discount.label"));
            kind.setMinWidth(Region.USE_PREF_SIZE);
            kind.getStyleClass().add("test-invoice-kind");
            HBox.setHgrow(target, Priority.ALWAYS);
            what = new HBox(8, kind, target, targetName, amountName, rateName);
            what.setAlignment(Pos.CENTER_LEFT);
            what.setMinWidth(0);
            target.valueProperty().addListener((obs, was, now) -> {
                if (!updating && now != null) {
                    line = now == Adjustment.WHOLE_INVOICE ? null : lines.get(now);
                    showRate();
                    refresh();
                }
            });
            rate.valueProperty().addListener((obs, was, now) -> {
                if (!updating && line == null && now != null) {
                    invoiceRate = now;
                }
            });
            remove.setOnAction(event -> {
                int index = adjustments.indexOf(this);
                adjustments.remove(index);
                rebuildRows();
                if (adjustments.isEmpty()) {
                    (charge ? addCharge : addDiscount).requestFocus();
                } else {
                    adjustments.get(Math.min(index, adjustments.size() - 1)).amount.requestFocus();
                }
            });
        }

        /** The lines were added to, removed from or renumbered. */
        void targetsChanged() {
            target.getItems().setAll(IntStream.range(Adjustment.WHOLE_INVOICE, lines.size()).boxed().toList());
            target.setValue(index());
            showRate();
        }

        private int index() {
            return line == null ? Adjustment.WHOLE_INVOICE : lines.indexOf(line);
        }

        void showRate() {
            boolean was = updating;
            updating = true;
            setRates(rate, country.getValue(), line == null ? invoiceRate : line.rate.getValue());
            rate.setDisable(line != null);
            updating = was;
        }

        void named(String name) {
            targetName.setText(Messages.text("applies.to.format", name));
            amountName.setText(Messages.text("field.amount.format", name));
            nameRemove(name);
        }

        Adjustment read() {
            BigDecimal value = decimal(amount);
            mark(amount, valid(() -> new Adjustment(charge, index(), value, BigDecimal.ONE)));
            return new Adjustment(charge, index(), value, line == null ? rate.getValue() : null);
        }
    }
}
