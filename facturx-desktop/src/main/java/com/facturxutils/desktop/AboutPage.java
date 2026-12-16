package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import java.util.List;
import java.util.function.Consumer;
import javafx.animation.PauseTransition;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.scene.layout.ColumnConstraints;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.util.Duration;

/**
 * About as a page under the top bar, in place of the old dialog. In a window of about 1100px or
 * more it is two cards side by side (the app and its libraries); narrower, the same two cards
 * are the tabs About and Libraries. Close or Esc returns to the invoice, which was only hidden.
 * Nothing here touches the network: a link opens the browser only when clicked.
 */
final class AboutPage {
    /** The width, at 100% zoom, from which the page shows two columns instead of two tabs. */
    static final double TWO_COLUMN_MIN_WIDTH = 1100;

    private final VBox page = new VBox(10);
    private final StackPane body = new StackPane();
    private final Button closeButton = new Button("Close");
    private final Node aboutCard;
    private final Node librariesCard;
    private final TabPane tabs = new TabPane();
    private final Tab aboutTab = new Tab("About");
    private final Tab librariesTab = new Tab("Libraries");
    private final GridPane columns = new GridPane();
    private boolean twoColumns;

    AboutPage(String appName, Image appIcon, String version, String runtime,
        Consumer<String> openLink, Runnable close) {
        page.getStyleClass().add("about-page");
        page.setMinSize(0, 0);

        Label title = new Label("About " + appName);
        title.getStyleClass().add("about-page-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label escHint = new Label("Esc");
        escHint.getStyleClass().add("about-text");
        closeButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.CLOSE_ICON, DesktopUi.ICON_INLINE, "about-close-glyph")), 14, 14));
        closeButton.setContentDisplay(ContentDisplay.LEFT);
        closeButton.setAccessibleText("Close About");
        closeButton.setTooltip(new Tooltip("Close About (Esc)"));
        closeButton.setOnAction(event -> close.run());
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        closeButton.getStyleClass().add("page-close-button");
        HBox header = new HBox(12, title, spacer, escHint, closeButton);
        header.setAlignment(Pos.CENTER_LEFT);

        aboutCard = card(aboutContent(appName, appIcon, version, runtime, openLink));
        librariesCard = card(librariesContent(version, appName));

        columns.setHgap(16);
        for (int index = 0; index < 2; index++) {
            ColumnConstraints share = new ColumnConstraints();
            share.setPercentWidth(50);
            share.setHgrow(Priority.ALWAYS);
            columns.getColumnConstraints().add(share);
        }
        aboutTab.setClosable(false);
        librariesTab.setClosable(false);
        tabs.getTabs().setAll(aboutTab, librariesTab);
        tabs.getStyleClass().addAll("workbench-tabs", "about-tabs");

        VBox.setVgrow(body, Priority.ALWAYS);
        page.getChildren().addAll(header, body);
        // The page shows one arrangement at a time; the cards move between them.
        page.widthProperty().addListener((obs, was, now) -> arrange());
        DesktopUi.interfaceZoom().addListener((obs, was, now) -> arrange());
        arrange();
    }

    Region node() {
        return page;
    }

    void focusClose() {
        closeButton.requestFocus();
    }

    boolean twoColumns() {
        return twoColumns;
    }

    /** The runtime line: how this build runs, and the JavaFX it carries. Read locally. */
    static String runtimeLine(boolean nativeImage, String javaVersion, String javafxVersion) {
        String javafx = javafxVersion == null || javafxVersion.isBlank() ? "" : ", JavaFX " + javafxVersion;
        if (nativeImage) {
            return "Native executable" + javafx;
        }
        String java = javaVersion == null || javaVersion.isBlank() ? "Java" : "Java " + javaVersion;
        return java + javafx;
    }

    static String currentRuntimeLine() {
        return runtimeLine(
            "runtime".equals(System.getProperty("org.graalvm.nativeimage.imagecode")),
            System.getProperty("java.version"),
            System.getProperty("javafx.runtime.version"));
    }

    private void arrange() {
        double width = page.getWidth();
        boolean wide = width >= TWO_COLUMN_MIN_WIDTH * DesktopUi.interfaceZoom().get();
        if (width <= 0) {
            // Not laid out yet: start with the narrow arrangement, which fits anywhere.
            wide = false;
        }
        if (body.getChildren().size() == 1 && wide == twoColumns) {
            return;
        }
        twoColumns = wide;
        aboutTab.setContent(null);
        librariesTab.setContent(null);
        columns.getChildren().clear();
        if (wide) {
            columns.add(aboutCard, 0, 0);
            columns.add(librariesCard, 1, 0);
            GridPane.setVgrow(aboutCard, Priority.ALWAYS);
            GridPane.setVgrow(librariesCard, Priority.ALWAYS);
            body.getChildren().setAll(columns);
        } else {
            aboutTab.setContent(aboutCard);
            librariesTab.setContent(librariesCard);
            body.getChildren().setAll(tabs);
        }
    }

    private static VBox card(Node content) {
        VBox card = new VBox(content);
        VBox.setVgrow(content, Priority.ALWAYS);
        card.getStyleClass().add("about-card");
        card.setMinSize(0, 0);
        return card;
    }

    private ScrollPane aboutContent(String appName, Image appIcon, String version, String runtime,
        Consumer<String> openLink) {
        HBox identity = new HBox(12);
        identity.setAlignment(Pos.CENTER_LEFT);
        if (appIcon != null) {
            ImageView logo = new ImageView(appIcon);
            logo.setFitWidth(40);
            logo.setFitHeight(40);
            logo.setPreserveRatio(true);
            identity.getChildren().add(logo);
        }
        Label name = new Label(appName);
        name.getStyleClass().add("about-app-name");
        identity.getChildren().add(name);

        Hyperlink author = link("Duc Le", "https://ducle.uk/", openLink);
        HBox authorLine = new HBox(4, new Label("Created by"), author);
        authorLine.setAlignment(Pos.CENTER_LEFT);
        authorLine.getStyleClass().add("about-text");

        VBox content = new VBox(16,
            new VBox(6, identity, keyValue("Version", version), keyValue("Runtime", runtime)),
            section("What this app does",
                text("A local-first desktop app for Factur-X PDFs and standalone CII or UBL XML "
                    + "invoices: open, inspect and edit them, validate them against the EN 16931, Factur-X, "
                    + "Peppol and France CTC rule sets, convert between UBL and CII, visualize the invoice, "
                    + "look up the Seller or Buyer on the Peppol network, search the Peppol Directory, and save, "
                    + "also as an anonymized copy.")),
            section("Author", authorLine),
            section("License",
                text("Fakt-utils is distributed under the Apache License, Version 2.0. "
                    + "Find LICENSE, NOTICE and THIRD-PARTY-NOTICES.txt beside Fakt-utils.exe "
                    + "or under META-INF/legal/ in the JAR.")),
            section("How it was made",
                text(appName + " was shaped by its author through an iterative, hands-on vibe-coding "
                    + "process, with AI coding assistants as development collaborators: OpenAI Codex, and "
                    + "Claude by Anthropic through Claude Code. The author decides what is built, reviews "
                    + "the results and makes every release.")),
            section("Quick start",
                text("1. Open a Factur-X PDF or standalone XML invoice.\n"
                    + "2. The Overview card sits beside the Document card, which has its own tabs: Original PDF "
                    + "(Factur-X only), XML to edit the XML, and Visualize from XML. Each generated output "
                    + "is a tab in the row above, after your file.\n"
                    + "3. Choose a rule set with the Validate arrow, or click Validate.\n"
                    + "4. Use the Peppol lookup button of the Seller or Buyer section, or the Search Peppol "
                    + "field, only when you need participant information.\n"
                    + "5. Use Convert for UBL to CII, CII to UBL, or a Factur-X PDF.\n"
                    + "6. Save changes to the source file, or save generated XML to a new file.\n"
                    + "7. Tools has the Peppol code lists and Save anonymized copy, for sharing an invoice "
                    + "without its identities."),
                text("Release notes, downloads and issue reports:"),
                link("github.com/Duclevn/Fakt-utils-release",
                    "https://github.com/Duclevn/Fakt-utils-release", openLink)),
            section("Privacy and network use",
                text("Invoice processing and validation run locally. Network access occurs only "
                    + "when you start a Peppol lookup, a Peppol Directory search or Check for updates. A lookup asks the Peppol SML, "
                    + "through DNS, for a name made from a hash of the participant ID, sends the ID to the "
                    + "participant's SMP and, to check the SMP certificates, downloads revocation lists over plain "
                    + "HTTP. A Directory search sends the text you typed and its filters to the "
                    + "Peppol Directory (directory.peppol.eu and test-directory.peppol.eu). Check for updates asks "
                    + "github.com for the number of the newest release and sends nothing else. This page makes no "
                    + "network request; a link opens your browser only when you click it.")),
            section("Built with",
                link("Kaltblut — hybrid Factur-X/ZUGFeRD extraction and validation",
                    "https://github.com/phax/kaltblut", openLink),
                link("Mustangproject — Factur-X export",
                    "https://www.mustangproject.org/", openLink),
                link("phlox — EN 16931 invoice visualization",
                    "https://github.com/phax/phlox", openLink),
                link("veraPDF — PDF/A validation",
                    "https://verapdf.org/", openLink),
                link("phax en16931-ubl2cii and en16931-cii2ubl — UBL and CII conversion",
                    "https://github.com/phax/en16931-ubl2cii", openLink),
                link("phax ph-redact — invoice anonymization stylesheets",
                    "https://github.com/phax/ph-redact", openLink),
                link("phax peppol-directory-client — Peppol Directory search",
                    "https://github.com/phax/peppol-directory-client", openLink),
                link("Helger ecosystem — DDD, phive and Peppol support",
                    "https://github.com/phax", openLink),
                link("Apache PDFBox — PDF handling and rendering",
                    "https://pdfbox.apache.org/", openLink),
                link("Saxon HE — Schematron and XSLT processing",
                    "https://www.saxonica.com/", openLink),
                link("OpenJFX and RichTextFX — desktop interface and XML editor",
                    "https://openjfx.io/", openLink),
                text("France CTC Flux 1, Flux 2, Flux 10 and CDAR validation rules are supplied "
                    + "by Helger phive-rules-france. The Peppol code lists are the OpenPeppol eDEC code "
                    + "lists v9.8.")));
        content.getStyleClass().add("about-content");
        return scroll(content);
    }

    /** The libraries bundled in this build (read from the list the build wrote), a filter, a count and Copy list. */
    private Node librariesContent(String version, String appName) {
        List<DependencyList.Entry> all = DependencyList.load();
        VBox pane = new VBox(8);
        pane.getStyleClass().add("about-content");
        Label heading = new Label("Libraries");
        heading.getStyleClass().add("about-section-title");
        if (all.isEmpty()) {
            pane.getChildren().addAll(heading, text("Dependency list not available in this build."));
            return pane;
        }
        Label count = new Label();
        count.getStyleClass().add("about-text");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button copy = new Button("Copy list");
        copy.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        copy.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.COPY_ICON, DesktopUi.ICON_INLINE, "about-copy-glyph")), 14, 14));
        copy.setContentDisplay(ContentDisplay.LEFT);
        copy.setTooltip(new Tooltip("Copy every library as group:artifact:version lines"));
        copy.setMinWidth(Region.USE_PREF_SIZE);
        PauseTransition copied = new PauseTransition(Duration.millis(1500));
        copied.setOnFinished(event -> copy.setText("Copy list"));
        copy.setOnAction(event -> {
            DesktopUi.copyToClipboard(DependencyList.copyText(all));
            copy.setText("Copied");
            copied.playFromStart();
        });
        HBox top = new HBox(10, heading, count, spacer, copy);
        top.setAlignment(Pos.CENTER_LEFT);

        Label note = text("The libraries bundled in " + appName + " " + version
            + ", listed when this version was built.");
        TextField filter = new TextField();
        filter.setPromptText("Filter libraries");
        filter.setAccessibleText("Filter libraries");
        filter.getStyleClass().add("tonal-search-field");

        ListView<DependencyList.Entry> rows = BoundedAccessibleListSkin.listView();
        rows.setCellFactory(view -> new DependencyCell());
        rows.setAccessibleText("Libraries");
        rows.setMinHeight(0);
        rows.getStyleClass().add("about-dependency-list");
        VBox.setVgrow(rows, Priority.ALWAYS);
        Runnable fill = () -> {
            List<DependencyList.Entry> shown = all.stream().filter(entry -> entry.matches(filter.getText())).toList();
            WheelGlide.stop(rows);
            rows.getItems().setAll(shown);
            count.setText(DependencyList.countText(shown.size(), all.size()));
        };
        filter.textProperty().addListener((observable, previous, text) -> fill.run());
        fill.run();
        pane.getChildren().addAll(top, note, filter, rows);
        return pane;
    }

    /** A library's name over its group, and its version at the right. Only the rows on the screen have one. */
    private static final class DependencyCell extends ListCell<DependencyList.Entry> {
        private final Label name = new Label();
        private final Label group = new Label();
        private final Label version = new Label();
        private final HBox row;

        private DependencyCell() {
            name.getStyleClass().add("about-dependency-name");
            group.getStyleClass().add("about-dependency-group");
            VBox text = new VBox(1, name, group);
            text.setMinWidth(0);
            version.getStyleClass().add("about-dependency-version");
            version.setMinWidth(Region.USE_PREF_SIZE);
            Region spacer = new Region();
            HBox.setHgrow(spacer, Priority.ALWAYS);
            row = new HBox(10, text, spacer, version);
            row.setAlignment(Pos.CENTER_LEFT);
            row.getStyleClass().add("about-dependency-row");
            setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
            // As wide as the list, never wider: a long name ends in an ellipsis instead of a scroll bar.
            setPrefWidth(0);
        }

        @Override
        protected void updateItem(DependencyList.Entry entry, boolean empty) {
            super.updateItem(entry, empty);
            if (empty || entry == null) {
                setGraphic(null);
                setAccessibleText(null);
                return;
            }
            name.setText(entry.name());
            group.setText(entry.group());
            version.setText(entry.version());
            setGraphic(row);
            setAccessibleText(entry.name() + ", " + entry.group() + ", " + entry.version());
        }
    }

    private static ScrollPane scroll(Node content) {
        ScrollPane scroll = new ScrollPane(content);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        scroll.getStyleClass().add("about-scroll");
        return scroll;
    }

    private static HBox keyValue(String key, String value) {
        Label label = new Label(key);
        label.getStyleClass().add("about-key");
        Label shown = new Label(value);
        shown.getStyleClass().add("about-text");
        shown.setWrapText(true);
        HBox row = new HBox(10, label, shown);
        row.setAlignment(Pos.BASELINE_LEFT);
        return row;
    }

    private static VBox section(String title, Node... content) {
        Label heading = new Label(title);
        heading.getStyleClass().add("about-section-title");
        VBox section = new VBox(6, heading);
        section.getChildren().addAll(content);
        return section;
    }

    private static Label text(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        label.getStyleClass().add("about-text");
        return label;
    }

    private static Hyperlink link(String text, String url, Consumer<String> openLink) {
        Hyperlink link = new Hyperlink(text);
        link.setWrapText(true);
        link.setOnAction(event -> openLink.accept(url));
        link.getStyleClass().add("about-link");
        return link;
    }
}
