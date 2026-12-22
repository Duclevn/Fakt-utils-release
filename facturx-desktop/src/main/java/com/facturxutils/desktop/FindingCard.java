package com.facturxutils.desktop;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationIssueDetails;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.desktop.ValidationUiPresentation.ValidationSet;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.DoubleBinding;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;
import javafx.scene.text.Text;

import static com.facturxutils.desktop.DesktopUi.CLOSE_ICON;
import static com.facturxutils.desktop.DesktopUi.COPY_ICON;
import static com.facturxutils.desktop.DesktopUi.DOWN_ICON;
import static com.facturxutils.desktop.DesktopUi.ERROR_ICON;
import static com.facturxutils.desktop.DesktopUi.INFO_ICON;
import static com.facturxutils.desktop.DesktopUi.NEXT_ICON;
import static com.facturxutils.desktop.DesktopUi.UP_ICON;
import static com.facturxutils.desktop.DesktopUi.WARNING_ICON;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;
import static com.facturxutils.desktop.ValidationUiPresentation.cleanMessage;
import static com.facturxutils.desktop.ValidationUiPresentation.severityStyle;

/**
 * One validation finding as a card: the severity, the rule, the full message, the element it is
 * about and, behind a collapsed "Technical details", where the validator found it. The same content
 * is drawn in two places: under the finding's line in the XML editor (with the previous/next/close
 * controls) and, for a finding that has no place in the XML, expanded in place in the findings
 * table. The card is only ever a node: it is never part of the document text. All methods that
 * build nodes run on the JavaFX application thread.
 */
final class FindingCard {
    private static final int TEST_LINES = 3;
    private static final int ROW_MESSAGE_LINES = 3;

    private FindingCard() {
    }

    /**
     * What a card shows.
     *
     * @param term the business term the finding is about ("BT-27 Seller name"), or empty
     * @param index the 1-based position among the findings the table shows
     * @param total how many findings the table shows
     * @param outdated whether the XML changed after the run that produced the finding
     */
    record View(ValidationIssue issue, ValidationReport report, ValidationSet set,
                Optional<MissingElementFinder.Missing> missing, String term, int index, int total,
                boolean outdated) {
        /** What the finding is about: the element's breadcrumb, the faulty attribute and the term. */
        FindingTarget target() {
            return FindingTarget.of(issue, report);
        }
    }

    /** What the card's buttons do. */
    record Actions(Runnable previous, Runnable next, Runnable close, Runnable copy) {
    }

    /** One line of the technical grid. */
    record TechnicalRow(String key, String value, boolean mono) {
        String label() {
            return Messages.text(key);
        }
    }

    // ---- Text the card shows, kept apart from the nodes so it can be tested ----

    /** "Error · Invoice profile rules", with the out-of-date note when the XML has changed since the run. */
    static String subtitle(ValidationIssue issue, ValidationSet set, boolean outdated) {
        String text = ValidationUiPresentation.severityLabel(issue.severity()) + " · " + set.label();
        return outdated ? Messages.text("out.of.date.the.element.may.have.format", text) : text;
    }

    /**
     * The grid under "Technical details": the validator's test (not shown when it is just "false"),
     * the engine and layer, the rule artefact, the context, the source document and the validator's
     * flag or role. A row with nothing to say is left out.
     */
    static List<TechnicalRow> technicalRows(ValidationReport report, ValidationIssue issue) {
        ValidationIssueDetails details = report.detailsFor(issue);
        List<TechnicalRow> rows = new ArrayList<>();
        if (!"false".equalsIgnoreCase(details.test().strip())) {
            addRow(rows, "validator.test", details.test(), true);
        }
        addRow(rows, "layer.engine", engineLabel(issue.layer()), false);
        addRow(rows, "rule.artefact", issue.artefact(), true);
        addRow(rows, "context", issue.displayLocation(), true);
        addRow(rows, "source.document", details.sourceLocation(), true);
        addRow(rows, "validator.flag.role", roleText(details.role()), false);
        return rows;
    }

    /**
     * The validation layer as the card says it ("Invoice rules (phive)" rather than {@code PHIVE}).
     * Presentation only: the layer itself, and the label the copied text carries, are unchanged.
     */
    static String engineLabel(ValidationLayer layer) {
        if (layer == null) {
            return "";
        }
        return switch (layer) {
            case INPUT -> Messages.text("input.checks");
            case DDD -> Messages.text("profile.detection.ddd");
            case PHIVE -> Messages.text("invoice.rules.phive");
            case KALTBLUT -> Messages.text("factur.x.container.kaltblut");
            case MUSTANG -> "Factur-X (Mustang)";
            case XML -> Messages.text("xml.structure");
            case SAVE -> Messages.text("save.operation");
            default -> layer.displayLabel();
        };
    }

    /** The validator's flag or role as the card says it: {@code ERROR} becomes "Error". */
    static String roleText(String role) {
        String text = ValidationUiPresentation.roleLabel(role).strip();
        return switch (text.toUpperCase(java.util.Locale.ROOT)) {
            case "ERROR" -> Messages.text("error");
            case "WARNING", "WARN" -> Messages.text("warning");
            case "INFO", "INFORMATION" -> Messages.text("finding.info");
            default -> text;
        };
    }

    private static void addRow(List<TechnicalRow> rows, String key, String value, boolean mono) {
        if (value != null && !value.isBlank()) {
            rows.add(new TechnicalRow(key, value.strip(), mono));
        }
    }

    /** The one muted line of the collapsed footer: artefact, engine and flag. */
    static String technicalSummary(ValidationReport report, ValidationIssue issue) {
        ValidationIssueDetails details = report.detailsFor(issue);
        List<String> parts = new ArrayList<>();
        for (String part : new String[] {
            issue.artefact(), engineLabel(issue.layer()), roleText(details.role())}) {
            if (part != null && !part.isBlank()) {
                parts.add(part.strip());
            }
        }
        return String.join(" · ", parts);
    }

    /** "Expected / allowed values" from the validator, or an empty string when it returned none. */
    static String guidance(ValidationReport report, ValidationIssue issue) {
        String text = ValidationUiPresentation.guidance(report, issue);
        return text == null ? "" : text.strip();
    }

    /** Under an XSD error: that the business rules did not run, so more findings can follow. */
    static String rulesNotRunNote(ValidationReport report, ValidationIssue issue) {
        return ValidationIssue.XSD_CODE.equals(issue.code()) ? ValidationUiPresentation.rulesNotRunNote(report) : "";
    }

    /** Why a finding has no place in the XML, as the card's note says it. */
    static String noPlaceNote(ValidationIssue issue) {
        String reason;
        if (ValidationUiPresentation.validationSet(issue) == ValidationSet.PDF_CONTAINER) {
            reason = Messages.text("this.finding.is.about.the.pdf");
        } else if (issue.location() == null || issue.location().isBlank()
            || !issue.location().strip().equals(issue.displayLocation())) {
            // No location, or only the source document's name: the label shown ("Validation rule") is
            // the app's own wording for the finding's kind, not something the validator reported.
            reason = Messages.text("the.validator.reported.no.element.for.this");
        } else if (XmlLocationFinder.isXPath(issue.location())) {
            reason = Messages.text("the.element.was.not.found.in.the");
        } else {
            reason = Messages.text("the.validator.reported.format", issue.displayLocation());
        }
        return Messages.text("no.place.in.the.xml.format", reason);
    }

    /** The element's path as a breadcrumb: {@code cac:Party › cbc:EndpointID › @schemeID}. */
    static List<String> breadcrumb(View view) {
        List<String> steps = new ArrayList<>();
        if (view.missing().isPresent()) {
            for (String step : view.missing().get().shortPath().split(" / ")) {
                if (!step.isBlank()) {
                    steps.add(step.strip());
                }
            }
            return steps;
        }
        FindingTarget target = view.target();
        steps.addAll(target.crumbs());
        if (!target.attribute().isEmpty()) {
            steps.add(target.attributeLabel());
        }
        return steps;
    }

    /** What a screen reader says for the card. */
    static String accessibleText(View view) {
        return Messages.text("finding.accessible", ValidationUiPresentation.severityLabel(view.issue().severity()),
            view.issue().code(), view.set().label(), view.index(), view.total(), cleanMessage(view.issue()));
    }

    // ---- Nodes ----

    static SVGPath severityGlyph(Severity severity) {
        String path = switch (severity) {
            case ERROR, FATAL -> ERROR_ICON;
            case WARNING -> WARNING_ICON;
            case OK, INFO -> INFO_ICON;
        };
        return zoomedIcon(path, DesktopUi.ICON_DEFAULT, "validation-severity-icon");
    }

    private static StackPane severityIcon(Severity severity) {
        StackPane icon = zoomedSize(new StackPane(severityGlyph(severity)), 16, 16);
        icon.setMouseTransparent(true);
        icon.getStyleClass().addAll("issue-severity", severityStyle(severity));
        return icon;
    }

    /**
     * The card for the XML editor: header with the rule, the position among the findings and the
     * previous, next and close buttons; then the message, the element and the technical footer.
     */
    static VBox forXml(View view, Actions actions, BooleanProperty technicalOpen, Runnable layoutChanged) {
        VBox card = base(view);
        Label code = new Label(view.issue().code());
        code.getStyleClass().add("finding-code");
        code.setMinWidth(Region.USE_PREF_SIZE);
        Label subtitle = new Label(subtitle(view.issue(), view.set(), view.outdated()));
        subtitle.getStyleClass().add("finding-set");
        subtitle.setMinWidth(0);
        subtitle.setTextOverrun(OverrunStyle.ELLIPSIS);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button previous = navButton(UP_ICON, Messages.text("previous.finding"), Messages.text("previous.finding.shift.f8"), actions.previous());
        Label position = new Label(view.index() + " / " + view.total());
        position.getStyleClass().add("finding-position");
        position.setAccessibleText(Messages.text("finding.format", view.index(), view.total()));
        Button next = navButton(DOWN_ICON, Messages.text("next.finding"), Messages.text("next.finding.f8"), actions.next());
        Button close = navButton(CLOSE_ICON, Messages.text("close.finding"), Messages.text("close.esc"), actions.close());
        HBox header = new HBox(8, severityIcon(view.issue().severity()), code, subtitle, spacer,
            previous, position, next, close);
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("finding-header");
        card.getChildren().add(header);
        card.getChildren().add(body(view, true, layoutChanged));
        card.getChildren().add(technical(view, actions, technicalOpen, layoutChanged));
        return card;
    }

    /**
     * The card for a finding that has no place in the XML, drawn under its row in the table: the
     * row already shows the rule, so there is no header, and a note says why there is no place.
     */
    static VBox forRow(View view, Actions actions, BooleanProperty technicalOpen, Runnable layoutChanged) {
        VBox card = base(view);
        card.getStyleClass().add("finding-card-row");
        card.getChildren().add(body(view, false, layoutChanged));
        card.getChildren().add(technical(view, actions, technicalOpen, layoutChanged));
        return card;
    }

    private static VBox base(View view) {
        VBox card = new VBox();
        // Tinted by severity: light red for an error, light yellow for a warning.
        card.getStyleClass().addAll("finding-card", "finding-card-tinted",
            view.issue().warning() ? "finding-card-warning" : "finding-card-error");
        card.setAccessibleText(accessibleText(view));
        card.setFocusTraversable(false);
        return card;
    }

    private static Button navButton(String path, String name, String tooltip, Runnable action) {
        StackPane icon = zoomedSize(new StackPane(zoomedIcon(path, DesktopUi.ICON_INLINE, "quiet-icon")), 14, 14);
        icon.setMouseTransparent(true);
        Button button = new Button(name, icon);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAccessibleText(name);
        button.setTooltip(new Tooltip(tooltip));
        button.getStyleClass().addAll("quiet-icon-button", "finding-nav-button");
        button.setOnAction(event -> action.run());
        return button;
    }

    private static VBox body(View view, boolean withElement, Runnable layoutChanged) {
        VBox body = new VBox(8);
        Label message = new Label(cleanMessage(view.issue()));
        message.setWrapText(true);
        message.setMinHeight(Region.USE_PREF_SIZE);
        message.setMaxWidth(Double.MAX_VALUE);
        message.getStyleClass().add("finding-message");
        // Under a table row the card must fit in a short table: a long message gets a few lines and "Show all".
        body.getChildren().add(withElement ? message : clamped(message, ROW_MESSAGE_LINES, layoutChanged));
        if (withElement) {
            body.getChildren().add(elementLine(view));
        } else {
            Label note = new Label(noPlaceNote(view.issue()));
            note.setWrapText(true);
            note.setMinHeight(Region.USE_PREF_SIZE);
            note.getStyleClass().add("finding-note");
            body.getChildren().add(note);
        }
        String notRun = rulesNotRunNote(view.report(), view.issue());
        if (!notRun.isEmpty()) {
            Label note = new Label(notRun);
            note.setWrapText(true);
            note.setMinHeight(Region.USE_PREF_SIZE);
            note.getStyleClass().add("finding-note");
            body.getChildren().add(note);
        }
        String guidance = guidance(view.report(), view.issue());
        if (!guidance.isEmpty()) {
            Label label = new Label(Messages.text("expected.allowed.values"));
            label.getStyleClass().add("finding-label");
            label.setMinWidth(Region.USE_PREF_SIZE);
            Label value = new Label(guidance);
            value.setWrapText(true);
            value.setMinHeight(Region.USE_PREF_SIZE);
            value.getStyleClass().add("finding-guidance");
            HBox line = new HBox(8, label, value);
            line.setAlignment(Pos.BASELINE_LEFT);
            HBox.setHgrow(value, Priority.ALWAYS);
            body.getChildren().add(line);
        }
        return body;
    }

    /** "Element  BT-27 Seller name  [Missing]  cac:AccountingSupplierParty › cac:Party". */
    private static HBox elementLine(View view) {
        HBox line = new HBox(8);
        line.setAlignment(Pos.BASELINE_LEFT);
        Label label = new Label(Messages.text("element"));
        label.getStyleClass().add("finding-label");
        label.setMinWidth(Region.USE_PREF_SIZE);
        line.getChildren().add(label);
        if (!view.term().isEmpty()) {
            Label term = new Label(view.term());
            term.getStyleClass().add("finding-term");
            term.setMinWidth(Region.USE_PREF_SIZE);
            line.getChildren().add(term);
        }
        if (view.missing().isPresent()) {
            line.getChildren().add(missingTag(view.issue().warning()));
        }
        List<String> steps = breadcrumb(view);
        if (steps.isEmpty() && view.term().isEmpty()) {
            Label none = new Label(Messages.text("no.element.reported"));
            none.getStyleClass().add("finding-label");
            line.getChildren().add(none);
        } else if (!steps.isEmpty()) {
            Label crumb = new Label(String.join(FindingTarget.SEPARATOR, steps));
            crumb.getStyleClass().add("finding-crumb");
            crumb.setMinWidth(0);
            crumb.setTextOverrun(OverrunStyle.CENTER_ELLIPSIS);
            crumb.setTooltip(new Tooltip(view.issue().displayLocation()));
            HBox.setHgrow(crumb, Priority.SOMETIMES);
            line.getChildren().add(crumb);
            crumb.setAccessibleText((view.missing().isPresent() ? Messages.text("missing.element") : Messages.text("element.prefix"))
                + String.join(", ", steps));
        }
        return line;
    }

    /**
     * {@code label} limited to {@code lines} lines, with a "Show all" button under it while it is longer
     * than that. {@code layoutChanged} runs after the button grows or shrinks the text.
     */
    static VBox clamped(Label label, int lines, Runnable layoutChanged) {
        Text probe = new Text("Ag");
        probe.fontProperty().bind(label.fontProperty());
        BooleanProperty clamp = new SimpleBooleanProperty(true);
        DoubleBinding limit = Bindings.createDoubleBinding(
            () -> lines * probe.getLayoutBounds().getHeight(), probe.layoutBoundsProperty());
        label.minHeightProperty().bind(Bindings.when(clamp).then(limit).otherwise(Region.USE_PREF_SIZE));
        label.maxHeightProperty().bind(Bindings.when(clamp).then(limit).otherwise(Double.MAX_VALUE));
        Button more = new Button(Messages.text("show.all"));
        more.getStyleClass().add("finding-tech-toggle");
        more.setMinWidth(Region.USE_PREF_SIZE);
        Runnable decide = () -> {
            double width = label.getWidth();
            boolean longer = width > 0 && textHeight(label, width) > limit.get() + 1;
            boolean shown = longer || !clamp.get();
            more.setVisible(shown);
            more.setManaged(shown);
        };
        label.widthProperty().addListener(observable -> decide.run());
        label.fontProperty().addListener(observable -> decide.run());
        more.setOnAction(event -> {
            clamp.set(!clamp.get());
            more.setText(clamp.get() ? Messages.text("show.all") : Messages.text("show.less"));
            if (layoutChanged != null) {
                layoutChanged.run();
            }
        });
        more.setVisible(false);
        more.setManaged(false);
        VBox box = new VBox(2, label, more);
        box.setAlignment(Pos.TOP_LEFT);
        return box;
    }

    /** The height {@code label}'s whole text needs at {@code width}, whatever the label is limited to. */
    private static double textHeight(Label label, double width) {
        Text text = new Text(label.getText());
        text.setFont(label.getFont());
        text.setWrappingWidth(Math.max(1, width - label.snappedLeftInset() - label.snappedRightInset()));
        return text.getLayoutBounds().getHeight();
    }

    static Label missingTag(boolean warning) {
        Label tag = new Label(Messages.text("missing"));
        tag.getStyleClass().add("finding-missing-tag");
        setMissingTagSeverity(tag, warning);
        tag.setMinWidth(Region.USE_PREF_SIZE);
        return tag;
    }

    /** The tag takes the finding's severity: a warning's missing element is not drawn as an error. */
    static void setMissingTagSeverity(Label tag, boolean warning) {
        tag.getStyleClass().remove("finding-missing-warning");
        if (warning) {
            tag.getStyleClass().add("finding-missing-warning");
        }
    }

    /**
     * The footer: "Technical details" collapsed to one muted summary line with a Copy button, or
     * expanded to a two-column grid. The expanded state is shared by every card, so it stays as the
     * user left it from one finding to the next.
     */
    private static VBox technical(View view, Actions actions, BooleanProperty open, Runnable layoutChanged) {
        List<TechnicalRow> rows = technicalRows(view.report(), view.issue());
        GridPane grid = new GridPane();
        grid.setHgap(14);
        grid.setVgap(3);
        grid.getStyleClass().add("finding-tech-grid");
        ColumnConstraints names = new ColumnConstraints();
        names.setMinWidth(Region.USE_PREF_SIZE);
        ColumnConstraints values = new ColumnConstraints();
        values.setHgrow(Priority.ALWAYS);
        values.setMinWidth(0);
        grid.getColumnConstraints().setAll(names, values);
        int row = 0;
        for (TechnicalRow entry : rows) {
            Label name = new Label(entry.label());
            name.getStyleClass().add("finding-tech-name");
            Label value = new Label(entry.value());
            value.setWrapText(true);
            value.setMinHeight(Region.USE_PREF_SIZE);
            value.setMaxWidth(Double.MAX_VALUE);
            value.getStyleClass().add(entry.mono() ? "finding-tech-mono" : "finding-tech-value");
            GridPane.setValignment(name, javafx.geometry.VPos.TOP);
            grid.add(name, 0, row);
            // The validator's test can be a long block of codes: three lines, then "Show all".
            grid.add("validator.test".equals(entry.key()) ? clamped(value, TEST_LINES, layoutChanged) : value,
                1, row);
            row++;
        }
        return disclosure(technicalSummary(view.report(), view.issue()), grid, open,
            () -> actions.copy().run(), layoutChanged);
    }

    /**
     * A collapsed "Technical details" line with a muted summary, a Copy button and the given details
     * node shown only while expanded. Used by the finding card and by the "could not run" state.
     */
    static VBox disclosure(String summaryText, Node details, BooleanProperty open, Runnable copy,
                           Runnable layoutChanged) {
        VBox footer = new VBox(6);
        footer.getStyleClass().add("finding-tech");
        SVGPath arrow = zoomedIcon(NEXT_ICON, DesktopUi.ICON_INLINE, "quiet-icon");
        StackPane arrowBox = zoomedSize(new StackPane(arrow), 14, 14);
        arrowBox.setMouseTransparent(true);
        Button toggle = new Button(Messages.text("technical.details"), arrowBox);
        toggle.setContentDisplay(ContentDisplay.LEFT);
        toggle.setGraphicTextGap(4);
        toggle.getStyleClass().addAll("finding-tech-toggle");
        Label summary = new Label(summaryText);
        summary.getStyleClass().add("finding-tech-summary");
        summary.setMinWidth(0);
        summary.setTextOverrun(OverrunStyle.ELLIPSIS);
        HBox.setHgrow(summary, Priority.NEVER);
        summary.setMaxWidth(Region.USE_PREF_SIZE);
        StackPane copyIcon = zoomedSize(new StackPane(zoomedIcon(COPY_ICON, DesktopUi.ICON_INLINE, "quiet-icon")), 14, 14);
        copyIcon.setMouseTransparent(true);
        Button copyButton = new Button(Messages.text("copy.action"), copyIcon);
        copyButton.setContentDisplay(ContentDisplay.LEFT);
        copyButton.setGraphicTextGap(4);
        copyButton.setAccessibleText(Messages.text("copy.finding"));
        copyButton.setTooltip(new Tooltip(Messages.text("copy.this.finding.with.its.technical.context")));
        copyButton.getStyleClass().add("finding-tech-toggle");
        // Only the summary may shrink: the toggle and Copy keep their whole text, and Copy stays at the right.
        for (Button button : List.of(toggle, copyButton)) {
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setMaxWidth(Region.USE_PREF_SIZE);
            button.setTextOverrun(OverrunStyle.CLIP);
        }
        copyButton.setOnAction(event -> copy.run());
        Region gap = new Region();
        gap.setMinWidth(0);
        HBox.setHgrow(gap, Priority.ALWAYS);
        HBox line = new HBox(8, toggle, summary, gap, copyButton);
        line.setAlignment(Pos.CENTER_LEFT);
        footer.getChildren().addAll(line, details);
        Runnable apply = () -> {
            boolean expanded = open.get();
            arrow.setContent(expanded ? DOWN_ICON : NEXT_ICON);
            toggle.setAccessibleText(Messages.text(expanded ? "details.open" : "details.closed"));
            details.setVisible(expanded);
            details.setManaged(expanded);
            summary.setVisible(!expanded && !summaryText.isEmpty());
            summary.setManaged(!expanded);
        };
        apply.run();
        toggle.setOnAction(event -> {
            open.set(!open.get());
            apply.run();
            if (layoutChanged != null) {
                layoutChanged.run();
            }
        });
        return footer;
    }
}
