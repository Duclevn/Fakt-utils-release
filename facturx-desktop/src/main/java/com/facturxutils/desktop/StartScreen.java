package com.facturxutils.desktop;

import java.nio.file.Path;
import java.util.List;
import java.util.function.Consumer;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.InvalidationListener;
import javafx.beans.WeakInvalidationListener;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.geometry.Rectangle2D;
import javafx.geometry.VPos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.paint.Color;

/**
 * Before an invoice is open: the commands to start with, the recent files beside them and, in one quiet line, what the
 * app does with an open invoice. One name a row; what it does is in its tooltip and its accessible help.
 */
final class StartScreen extends StackPane {
    private record Command(String name, String description, String icon, String shortcut, Runnable run) { }

    private record Feature(String name, String description) { }

    private static final List<Feature> FEATURES = List.of(
        new Feature(Messages.text("validate.action"), Messages.text("peppol.bis.xrechnung.factur.x.and.france")),
        new Feature(Messages.text("edit"), Messages.text("find.replace.collapse.and.format.the.xml")),
        new Feature(Messages.text("convert"), Messages.text("ubl.to.cii.cii.to.ubl.or")),
        new Feature(Messages.text("visualize"), Messages.text("read.any.cii.or.ubl.invoice.as")),
        new Feature(Messages.text("check.parties"), Messages.text("see.if.the.seller.and.the.buyer")),
        new Feature(Messages.text("anonymize"), Messages.text("replace.names.addresses.and.numbers.before.you")));

    private final RecentInvoices recent;
    private final Consumer<Path> openRecent;
    private final VBox files = new VBox();
    private final Button clear = new Button(Messages.text("clear"));
    private final Button openButton;
    private final BooleanBinding wide;
    private final InvalidationListener placeOverStreet;

    StartScreen(Image logo, RecentInvoices recent, Consumer<Path> openRecent, Runnable open, Runnable newTestInvoice,
                Runnable lookup, Runnable codeLists, Runnable palette) {
        this.recent = recent;
        this.openRecent = openRecent;

        List<Command> commands = List.of(
            new Command(Messages.text("open.invoice"), Messages.text("open.a.factur.x.pdf.or.a"), DesktopUi.INVOICE_ICON,
                Messages.shortcut(FacturxDesktopApp.OPEN_SHORTCUT), open),
            new Command(Messages.text("new.test.invoice.beta"), Messages.text("make.a.basic.sample.for.one.of"), DesktopUi.PLUS_ICON,
                Messages.shortcut(FacturxDesktopApp.NEW_TEST_INVOICE_SHORTCUT), newTestInvoice),
            new Command(Messages.text("peppol.lookup"), Messages.text("find.a.participant.by.id.or.company"), DesktopUi.SEARCH_ICON,
                Messages.shortcut(TopBar.LOOKUP_SHORTCUT), lookup),
            new Command(Messages.text("peppol.code.lists"), Messages.text("browse.document.types.processes.and.schemes"), DesktopUi.FORMAT_ICON,
                "", codeLists),
            new Command(Messages.text("all.commands"), Messages.text("find.and.run.any.command.by.its"), DesktopUi.MORE_ICON,
                Messages.shortcut(CommandPalette.SHORTCUT), palette));
        VBox actions = new VBox(label(Messages.text("start"), "start-section-title"));
        actions.getStyleClass().add("start-actions");
        openButton = commandButton(commands.getFirst(), true);
        actions.getChildren().add(openButton);
        for (Command command : commands.subList(1, commands.size())) {
            actions.getChildren().add(commandButton(command, false));
        }
        clear.getStyleClass().add("link-button");
        clear.setAccessibleText(Messages.text("clear.recent.files"));
        clear.setOnAction(event -> {
            recent.clear();
            openButton.requestFocus();
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox heading = new HBox(label(Messages.text("recent.files"), "start-section-title"), spacer, clear);
        heading.setAlignment(Pos.CENTER_LEFT);
        VBox history = new VBox(heading, files);
        history.getStyleClass().add("start-history");
        history.setMaxHeight(Region.USE_PREF_SIZE);
        refreshFiles();
        recent.paths().addListener((InvalidationListener) ignored -> refreshFiles());

        GridPane columns = new GridPane();
        columns.getStyleClass().add("start-columns");
        columns.add(actions, 0, 0);
        columns.add(history, 0, 1);
        GridPane.setValignment(history, VPos.TOP);
        ColumnConstraints left = new ColumnConstraints();
        ColumnConstraints right = new ColumnConstraints();
        columns.getColumnConstraints().add(left);
        left.setPercentWidth(100);

        // What an open invoice offers, as a line of words: with icons beside them they looked like the commands
        // above, which they are not.
        FlowPane features = new FlowPane();
        features.getStyleClass().add("start-features");
        for (Feature feature : FEATURES) {
            if (!features.getChildren().isEmpty()) {
                features.getChildren().add(label("·", "start-feature-separator"));
            }
            Label name = label(feature.name(), "start-feature");
            name.setAccessibleHelp(feature.description());
            name.setTooltip(new Tooltip(feature.description()));
            features.getChildren().add(name);
        }
        VBox withInvoice = new VBox(label(Messages.text("with.an.invoice.open"), "start-section-title"), features);
        withInvoice.getStyleClass().add("start-with-invoice");

        HBox header = new HBox(new VBox(label("Fakt-utils", "start-title"),
            label(Messages.text("check.edit.and.convert.e.invoices.on"), "summary-empty-copy")));
        header.setAlignment(Pos.CENTER_LEFT);
        header.getStyleClass().add("start-header");
        if (logo != null) {
            ImageView image = new ImageView(logo);
            // Without the empty margin of the icon file, so the sheet stands in line with the text under it.
            image.setViewport(new Rectangle2D(logo.getWidth() * 0.08, 0, logo.getWidth() * 0.84, logo.getHeight()));
            image.setPreserveRatio(true);
            image.fitHeightProperty().bind(DesktopUi.interfaceZoom().multiply(52));
            // Christmas puts a Santa hat on the logo, tipped over its top left corner.
            Node hat = ChristmasDecor.logoHat();
            hat.translateXProperty().bind(DesktopUi.interfaceZoom().multiply(-11));
            hat.translateYProperty().bind(DesktopUi.interfaceZoom().multiply(-14));
            hat.setRotate(-18);
            StackPane mark = new StackPane(image, hat);
            StackPane.setAlignment(hat, Pos.TOP_LEFT);
            header.getChildren().addFirst(mark);
        }
        VBox content = new VBox(header, columns, withInvoice);
        content.getStyleClass().add("start-content");
        content.setMaxHeight(Region.USE_PREF_SIZE);
        StackPane paper = new StackPane(content);
        paper.setMinHeight(Region.USE_PREF_SIZE);
        ScrollPane scroll = new ScrollPane(paper);
        scroll.setFitToWidth(true);
        scroll.setFitToHeight(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.setAccessibleText(Messages.text("start.screen"));
        scroll.getStyleClass().add("start-scroll");
        // A field: a binding that nothing holds is garbage-collected and stops following the width.
        wide = scroll.widthProperty().greaterThanOrEqualTo(DesktopUi.interfaceZoom().multiply(820));
        wide.subscribe(sideBySide -> {
            columns.getColumnConstraints().setAll(sideBySide ? List.of(left, right) : List.of(left));
            left.setPercentWidth(sideBySide ? 50 : 100);
            right.setPercentWidth(50);
            GridPane.setConstraints(history, sideBySide ? 1 : 0, sideBySide ? 0 : 1);
        });

        // Christmas stands the content in the sky above its street: from the top, and clear of the gables and the
        // strings of lights, which rise higher as the window grows wider.
        placeOverStreet = ignored -> {
            boolean street = ChristmasDecor.active().get();
            double zoom = DesktopUi.interfaceZoom().get();
            double top = Math.clamp(0.2 * getHeight() - 97 * zoom, 44 * zoom, 92 * zoom);
            StackPane.setAlignment(content, street ? Pos.TOP_CENTER : Pos.CENTER);
            paper.setPadding(street ? new Insets(top, 0, ChristmasStreet.clearance(scroll.getWidth()), 0) : Insets.EMPTY);
        };
        ChristmasDecor.active().addListener(new WeakInvalidationListener(placeOverStreet));
        DesktopUi.interfaceZoom().addListener(new WeakInvalidationListener(placeOverStreet));
        heightProperty().addListener(placeOverStreet);
        scroll.widthProperty().addListener(placeOverStreet);
        placeOverStreet.invalidated(null);

        // Warm flakes: white ones would vanish in the cream sky.
        Region snow = ChristmasDecor.snow(70, Color.web("#d9c2a2"), 2.4, 1.2, () -> List.of(content));
        getChildren().addAll(ChristmasDecor.startScene(), snow, scroll);
        getStyleClass().addAll("start-screen", "start-card");
        setMinSize(0, 0);
    }

    Button openButton() {
        return openButton;
    }

    private static Button commandButton(Command command, boolean primary) {
        Label title = label(command.name(), "start-row-title");
        HBox.setHgrow(title, Priority.ALWAYS);
        title.setMaxWidth(Double.MAX_VALUE);
        var glyph = DesktopUi.zoomedIcon(command.icon(), DesktopUi.ICON_DEFAULT, "start-command-icon");
        var icon = DesktopUi.zoomedSize(new StackPane(glyph), 16, 16);
        HBox line = new HBox(icon, title);
        line.getStyleClass().add("start-command-line");
        line.setAlignment(Pos.CENTER_LEFT);
        Button button = graphicButton(command.name(), line);
        button.getStyleClass().add(primary ? "empty-state-primary-button" : "start-secondary");
        button.setOnAction(event -> command.run().run());
        Label key = label(command.shortcut(), "start-shortcut");
        if (!command.shortcut().isEmpty()) {
            key.setMinWidth(Region.USE_PREF_SIZE);
            line.getChildren().add(key);
        }
        button.setTooltip(new Tooltip(command.description()));
        button.setAccessibleHelp((command.description() + " " + command.shortcut()).strip());
        if (primary) {
            button.getStyleClass().add("tab-empty-state-button");
            // As wide as its words: one compact command above the plain rows.
            button.setMaxWidth(Region.USE_PREF_SIZE);
            for (Label text : List.of(title, key)) {
                text.textFillProperty().bind(button.textFillProperty());
            }
            glyph.fillProperty().bind(button.textFillProperty());
        }
        return button;
    }

    private void refreshFiles() {
        files.getChildren().clear();
        boolean empty = recent.paths().isEmpty();
        clear.setVisible(!empty);
        clear.setManaged(!empty);
        if (empty) {
            files.getChildren().add(label(Messages.text("invoices.you.open.or.save.appear.here"), "start-no-files"));
        }
        for (Path path : recent.paths()) {
            String name = path.getFileName().toString();
            Label file = new Label(name);
            file.getStyleClass().add("start-row-title");
            Label folder = new Label(shortFolder(path.getParent()));
            folder.setTextOverrun(OverrunStyle.LEADING_ELLIPSIS);
            folder.getStyleClass().add("start-row-description");
            // The name comes first: the folder gets only the width that the name leaves.
            file.setMinWidth(0);
            folder.setMinWidth(0);
            folder.setPrefWidth(0);
            folder.setMaxWidth(Double.MAX_VALUE);
            HBox.setHgrow(folder, Priority.ALWAYS);
            HBox words = new HBox(file, folder);
            words.getStyleClass().add("start-file-line");
            words.setAlignment(Pos.BASELINE_LEFT);
            Button open = graphicButton(Messages.text("open.format", name), words);
            open.getStyleClass().add("start-secondary");
            open.setAccessibleHelp(path.toString());
            open.setTooltip(new Tooltip(path.toString()));
            open.disableProperty().bind(openButton.disabledProperty());
            open.setOnAction(event -> openRecent.accept(path));
            HBox.setHgrow(open, Priority.ALWAYS);
            Button remove = DesktopUi.quietIconButton(DesktopUi.CLOSE_ICON, Messages.text("remove.format", name));
            remove.setAccessibleHelp(path.toString());
            remove.setOnAction(event -> {
                int index = recent.paths().indexOf(path);
                recent.remove(path);
                if (recent.paths().isEmpty()) {
                    openButton.requestFocus();
                } else {
                    HBox next = (HBox) files.getChildren().get(Math.min(index, files.getChildren().size() - 1));
                    next.getChildren().getFirst().requestFocus();
                }
            });
            remove.getStyleClass().add("start-remove");
            HBox row = new HBox(open, remove);
            row.getStyleClass().add("start-file");
            row.setAlignment(Pos.CENTER_LEFT);
            files.getChildren().add(row);
        }
    }

    private static String shortFolder(Path folder) {
        if (folder.getNameCount() <= 2) {
            return folder.toString();
        }
        return "…" + folder.getFileSystem().getSeparator() + folder.subpath(folder.getNameCount() - 2, folder.getNameCount());
    }

    private static Button graphicButton(String name, Region graphic) {
        // A labeled control normally measures its graphic at its preferred width. Here the
        // available column width decides how many lines the name and description need.
        Button button = new Button(name, graphic) {
            @Override
            public Orientation getContentBias() {
                return Orientation.HORIZONTAL;
            }

            @Override
            protected double computePrefHeight(double width) {
                double inner = width < 0 ? -1 : Math.max(1, width - snappedLeftInset() - snappedRightInset());
                return snappedTopInset() + graphic.prefHeight(inner) + snappedBottomInset();
            }

            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                graphic.resizeRelocate(snappedLeftInset(), snappedTopInset(),
                    Math.max(0, getWidth() - snappedLeftInset() - snappedRightInset()),
                    Math.max(0, getHeight() - snappedTopInset() - snappedBottomInset()));
            }
        };
        button.setMinHeight(Region.USE_PREF_SIZE);
        button.setAccessibleText(name);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        button.setAlignment(Pos.CENTER_LEFT);
        button.getStyleClass().add("start-row");
        button.setMinWidth(0);
        button.setMaxWidth(Double.MAX_VALUE);
        graphic.setMouseTransparent(true);
        graphic.setMinWidth(0);
        return button;
    }

    private static Label label(String text, String styleClass) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.getStyleClass().add(styleClass);
        return label;
    }
}
