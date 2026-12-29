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
 * more the app's card stands beside the tabs Change log and Libraries; narrower, all three cards
 * are tabs. Close or Esc returns to the invoice, which was only hidden.
 * Nothing here touches the network: a link opens the browser only when clicked.
 */
final class AboutPage {
    /** The width, at 100% zoom, from which the page shows two columns instead of two tabs. */
    static final double TWO_COLUMN_MIN_WIDTH = 1100;
    private static final String HOME_PAGE = "https://fakt-utils.com/";

    private final VBox page = new VBox(10);
    private final StackPane body = new StackPane();
    private final Button closeButton = new Button(Messages.text("close"));
    private final Node aboutCard;
    private final Node changeLogCard;
    private final Node librariesCard;
    private final TabPane tabs = new TabPane();
    private final Tab aboutTab = new Tab(Messages.text("about"));
    private final Tab changeLogTab = new Tab(Messages.text("change.log"));
    private final Tab librariesTab = new Tab(Messages.text("libraries"));
    private final GridPane columns = new GridPane();
    private boolean twoColumns;

    AboutPage(String appName, Image appIcon, String version, String runtime,
        Consumer<String> openLink, Runnable close) {
        page.getStyleClass().add("about-page");
        page.setMinSize(0, 0);

        Label title = new Label(Messages.text("about.application", appName));
        title.getStyleClass().add("about-page-title");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Label escHint = new Label(Messages.shortcut("@esc@"));
        escHint.getStyleClass().add("about-text");
        closeButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.CLOSE_ICON, DesktopUi.ICON_INLINE, "about-close-glyph")), 14, 14));
        closeButton.setContentDisplay(ContentDisplay.LEFT);
        closeButton.setAccessibleText(Messages.text("close.about"));
        closeButton.setTooltip(new Tooltip(Messages.text("close.about.esc")));
        closeButton.setOnAction(event -> close.run());
        closeButton.setMinWidth(Region.USE_PREF_SIZE);
        closeButton.getStyleClass().add("page-close-button");
        HBox header = new HBox(12, title, spacer, escHint, closeButton);
        header.setAlignment(Pos.CENTER_LEFT);

        aboutCard = card(aboutContent(appName, appIcon, version, runtime, openLink));
        changeLogCard = card(changeLogContent(ChangeLog.load()));
        librariesCard = card(librariesContent(version, appName));

        columns.setHgap(16);
        for (int index = 0; index < 2; index++) {
            ColumnConstraints share = new ColumnConstraints();
            share.setPercentWidth(50);
            share.setHgrow(Priority.ALWAYS);
            columns.getColumnConstraints().add(share);
        }
        aboutTab.setClosable(false);
        changeLogTab.setClosable(false);
        librariesTab.setClosable(false);
        changeLogTab.setContent(changeLogCard);
        librariesTab.setContent(librariesCard);
        tabs.getTabs().setAll(changeLogTab, librariesTab);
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
            return Messages.text("native.executable.format", javafx);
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
        body.getChildren().clear();
        columns.getChildren().clear();
        if (wide) {
            tabs.getTabs().remove(aboutTab);
            aboutTab.setContent(null);
            columns.add(aboutCard, 0, 0);
            columns.add(tabs, 1, 0);
            GridPane.setVgrow(aboutCard, Priority.ALWAYS);
            GridPane.setVgrow(tabs, Priority.ALWAYS);
            body.getChildren().setAll(columns);
        } else {
            aboutTab.setContent(aboutCard);
            tabs.getTabs().addFirst(aboutTab);
            tabs.getSelectionModel().select(aboutTab);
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
        HBox authorLine = new HBox(4, new Label(Messages.text("created.by")), author);
        authorLine.setAlignment(Pos.CENTER_LEFT);
        authorLine.getStyleClass().add("about-text");

        VBox content = new VBox(16,
            new VBox(6, identity, keyValue(Messages.text("version"), version), keyValue(Messages.text("runtime"), runtime),
                keyValue(Messages.text("website"), link("fakt-utils.com", HOME_PAGE, openLink))),
            section(Messages.text("what.this.app.does"),
                text(Messages.text("a.local.first.desktop.app.for.factur"))),
            section(Messages.text("author"), authorLine),
            section(Messages.text("license"),
                text(Messages.text("fakt.utils.is.distributed.under.the.apache"))),
            section(Messages.text("how.it.was.made"),
                text(Messages.text("development.used.openai.codex.and.claude.code"))),
            section(Messages.text("quick.start"),
                text(Messages.text("1.open.a.factur.x.pdf.or")),
                text(Messages.text("release.notes.downloads.and.issue.reports")),
                link("github.com/Duclevn/Fakt-utils-release",
                    "https://github.com/Duclevn/Fakt-utils-release", openLink)),
            section(Messages.text("privacy.and.network.use"),
                text(Messages.text("invoice.processing.and.validation.run.locally.network"))),
            section(Messages.text("built.with"),
                link(Messages.text("kaltblut.hybrid.factur.x.zugferd.extraction.and"),
                    "https://github.com/phax/kaltblut", openLink),
                link(Messages.text("mustangproject.factur.x.export"),
                    "https://www.mustangproject.org/", openLink),
                link(Messages.text("phlox.en.16931.invoice.visualization"),
                    "https://github.com/phax/phlox", openLink),
                link(Messages.text("pdf.validation"),
                    "https://verapdf.org/", openLink),
                link(Messages.text("phax.en16931.ubl2cii.and.en16931.cii2ubl.ubl"),
                    "https://github.com/phax/en16931-ubl2cii", openLink),
                link(Messages.text("phax.ph.redact.invoice.anonymization.stylesheets"),
                    "https://github.com/phax/ph-redact", openLink),
                link(Messages.text("phax.peppol.directory.client.peppol.directory.search"),
                    "https://github.com/phax/peppol-directory-client", openLink),
                link(Messages.text("helger.ecosystem.ddd.phive.and.peppol.support"),
                    "https://github.com/phax", openLink),
                link(Messages.text("apache.pdfbox.pdf.handling.and.rendering"),
                    "https://pdfbox.apache.org/", openLink),
                link(Messages.text("saxon.he.schematron.and.xslt.processing"),
                    "https://www.saxonica.com/", openLink),
                link(Messages.text("openjfx.and.richtextfx.desktop.interface.and.xml"),
                    "https://openjfx.io/", openLink),
                text(Messages.text("france.ctc.flux.1.flux.2.flux"))));
        content.getStyleClass().add("about-content");
        return scroll(content);
    }

    /** What changed in each version, newest first. The text is English in every UI language. */
    private static ScrollPane changeLogContent(List<ChangeLog.Release> releases) {
        VBox content = new VBox(20);
        content.getStyleClass().add("about-content");
        for (ChangeLog.Release release : releases) {
            VBox changes = new VBox(10);
            for (ChangeLog.Change change : release.changes()) {
                Label title = text(change.title());
                title.getStyleClass().setAll("label", "about-change-title");
                changes.getChildren().add(new VBox(2, title, text(change.description())));
            }
            content.getChildren().add(section(release.version(), changes));
        }
        ScrollPane scroll = scroll(content);
        scroll.setAccessibleText(Messages.text("change.log"));
        return scroll;
    }

    /** The libraries bundled in this build (read from the list the build wrote), a filter, a count and Copy list. */
    private Node librariesContent(String version, String appName) {
        List<DependencyList.Entry> all = DependencyList.load();
        VBox pane = new VBox(8);
        pane.getStyleClass().add("about-content");
        Label heading = new Label(Messages.text("libraries"));
        heading.getStyleClass().add("about-section-title");
        if (all.isEmpty()) {
            pane.getChildren().addAll(heading, text(Messages.text("dependency.list.not.available.in.this.build")));
            return pane;
        }
        Label count = new Label();
        count.getStyleClass().add("about-text");
        count.setMinWidth(Region.USE_PREF_SIZE);
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        Button copy = new Button(Messages.text("copy.list"));
        copy.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        copy.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.COPY_ICON, DesktopUi.ICON_INLINE, "about-copy-glyph")), 14, 14));
        copy.setContentDisplay(ContentDisplay.LEFT);
        copy.setTooltip(new Tooltip(Messages.text("copy.every.library.as.group.artifact.version")));
        copy.setMinWidth(Region.USE_PREF_SIZE);
        PauseTransition copied = new PauseTransition(Duration.millis(1500));
        copied.setOnFinished(event -> copy.setText(Messages.text("copy.list")));
        copy.setOnAction(event -> {
            DesktopUi.copyToClipboard(DependencyList.copyText(all));
            copy.setText(Messages.text("copied"));
            copied.playFromStart();
        });
        HBox top = new HBox(10, heading, count, spacer, copy);
        top.setAlignment(Pos.CENTER_LEFT);

        Label note = text(Messages.text("the.libraries.bundled.in.format", appName, version));
        TextField filter = new TextField();
        filter.setPromptText(Messages.text("filter.libraries"));
        filter.setAccessibleText(Messages.text("filter.libraries"));
        filter.getStyleClass().add("tonal-search-field");

        ListView<DependencyList.Entry> rows = BoundedAccessibleListSkin.listView();
        rows.setCellFactory(view -> new DependencyCell());
        rows.setAccessibleText(Messages.text("libraries"));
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
        Label shown = new Label(value);
        shown.getStyleClass().add("about-text");
        shown.setWrapText(true);
        return keyValue(key, shown);
    }

    private static HBox keyValue(String key, Node value) {
        Label label = new Label(key);
        label.getStyleClass().add("about-key");
        HBox row = new HBox(10, label, value);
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
