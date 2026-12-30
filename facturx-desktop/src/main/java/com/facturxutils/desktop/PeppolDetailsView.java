package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.DOWN_ICON;
import static com.facturxutils.desktop.DesktopUi.NEXT_ICON;
import static com.facturxutils.desktop.DesktopUi.selectableText;
import static com.facturxutils.desktop.DesktopUi.statusIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import com.facturxutils.core.PeppolBusinessEntity;
import com.facturxutils.core.PeppolBusinessName;
import com.facturxutils.core.PeppolCompatibility;
import com.facturxutils.core.PeppolDiscoveryDetails;
import com.facturxutils.core.PeppolDocumentTypeFormatter;
import com.facturxutils.core.PeppolEndpointDetails;
import com.facturxutils.core.PeppolEndpointMetadataStatus;
import com.facturxutils.core.PeppolInvoiceSupport;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolProcessEndpointSupport;
import com.facturxutils.core.PeppolService;
import com.facturxutils.core.PeppolSmpCertificate;
import com.facturxutils.core.PeppolStatus;
import java.math.BigInteger;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.beans.binding.DoubleExpression;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.geometry.Pos;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ScrollBar;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.TitledPane;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.scene.shape.SVGPath;

enum PeppolDetailsTab {
    OVERVIEW(Messages.text("overview")),
    SMP_ACCESS_POINT("SMP & AP"),
    BUSINESS_CARD(Messages.text("business.card")),
    DOCUMENT_TYPES(Messages.text("documents.tab"));

    private final String label;

    PeppolDetailsTab(String label) {
        this.label = label;
    }

    String label() {
        return label;
    }
}

/**
 * Presentational rendering for Peppol lookup details.
 *
 * <p>The desktop application retains lookup state and orchestration. This view
 * only receives the current result and creates the corresponding JavaFX nodes.
 */
final class PeppolDetailsView {
    /** The values a document type is read for (identifier, process, endpoint URL), in the value accent. */
    static final String SHEET_VALUE_STYLE = "peppol-sheet-value";
    private static final DateTimeFormatter PEPPOL_TIME_FORMAT = DateTimeFormatter
        .ofPattern("yyyy-MM-dd HH:mm")
        .withZone(ZoneId.systemDefault());
    private static final DateTimeFormatter PEPPOL_DATE_FORMAT = DateTimeFormatter
        .ofLocalizedDate(java.time.format.FormatStyle.MEDIUM).withLocale(Locale.forLanguageTag(Messages.LANGUAGE));
    private static final DateTimeFormatter PEPPOL_ISO_DATE_FORMAT = DateTimeFormatter
        .ofPattern("yyyy-MM-dd")
        .withZone(ZoneId.systemDefault());
    /** Label column of the Overview tab, in pixels at 100%. */
    private static final double WIDE_LABEL_COLUMN = 136;
    /** The width, at 100% zoom, of the process-count column in a document type row. */
    private static final double COUNT_COLUMN_WIDTH = 76;
    /** On a scroll pane whose content fits: its always-kept vertical bar stays hidden, even on hover. */
    private static final PseudoClass NO_OVERFLOW = PseudoClass.getPseudoClass("no-overflow");
    /** A label column of 0: the label sits above its value (SMP &amp; AP, Business Card, Document types). */
    private static final double DETAIL_LABEL_COLUMN = 112;
    /** Label column of the document-type sheet, whose labels are the single words Identifier, Process and Endpoint. */
    private static final double SHEET_LABEL_COLUMN = 72;

    private final PeppolService peppolService;
    private final Supplier<String> invoiceDocumentType;
    private final Supplier<String> invoiceProcess;
    private final Consumer<Node> preserveScrollPositionAfterToggle;

    PeppolDetailsView(PeppolService peppolService,
        Supplier<String> invoiceDocumentType,
        Supplier<String> invoiceProcess,
        Consumer<Node> preserveScrollPositionAfterToggle) {
        this.peppolService = peppolService;
        this.invoiceDocumentType = invoiceDocumentType;
        this.invoiceProcess = invoiceProcess;
        this.preserveScrollPositionAfterToggle = preserveScrollPositionAfterToggle;
    }

    VBox render(PeppolLookupResult result,
        PeppolDetailsTab selectedTab,
        Consumer<PeppolDetailsTab> onSelected,
        boolean scrollContent) {
        // Keep the tab strip and its content card visually separate. The spacing is
        // intentionally part of the fixed header/content structure so it remains
        // consistent while only the active content pane scrolls.
        VBox detailsBox = new VBox(10);
        detailsBox.setPadding(new Insets(2, 0, 4, 0));
        detailsBox.setMinWidth(0);
        detailsBox.setMinHeight(0);
        detailsBox.setMaxWidth(Double.MAX_VALUE);
        detailsBox.setMaxHeight(Double.MAX_VALUE);
        detailsBox.setFillWidth(true);
        Pane detailTabs = peppolDetailsTabs(result, selectedTab, tab -> {
            // Keep the tab strip and the button receiving the mouse event in the
            // scene graph. Rebuilding the complete Peppol card here replaces the
            // hovered ToggleButton and makes JavaFX alternate between Arrow/Hand.
            onSelected.accept(tab);
            replacePeppolDetailsContent(detailsBox, result, tab, scrollContent);
        });
        detailsBox.getChildren().add(detailTabs);
        replacePeppolDetailsContent(detailsBox, result, selectedTab, scrollContent);
        return detailsBox;
    }

    private void replacePeppolDetailsContent(VBox detailsBox, PeppolLookupResult result,
        PeppolDetailsTab selectedTab, boolean scrollContent) {
        Node content = peppolDetailsContent(result, selectedTab);
        if (content == null) {
            if (detailsBox.getChildren().size() > 1) {
                detailsBox.getChildren().remove(1);
            }
            return;
        }

        VBox contentSurface = new VBox(content);
        contentSurface.setMinWidth(0);
        contentSurface.setMinHeight(0);
        contentSurface.setMaxWidth(Double.MAX_VALUE);
        // Keep the ScrollPane content at its natural height. If this wrapper
        // is allowed to stretch to the viewport, a short Overview appears to
        // overflow even though its visible content is small.
        contentSurface.setMaxHeight(Region.USE_PREF_SIZE);
        contentSurface.setFillWidth(true);
        contentSurface.getStyleClass().add("peppol-detail-surface");

        Node contentHost;
        if (!scrollContent) {
            contentHost = contentSurface;
        } else {
            ScrollPane contentScroll = new ScrollPane(contentSurface);
            contentScroll.setFitToWidth(true);
            contentScroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
            // Keep a stable viewport width across tabs, and let this pane own
            // the only vertical scrolling in the Summary view. The scrollbar
            // keeps its gutter reserved at all times, but is rendered only
            // when the active content actually overflows the viewport.
            contentScroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
            contentScroll.setMinWidth(0);
            contentScroll.setMinHeight(0);
            contentScroll.setMaxWidth(Double.MAX_VALUE);
            contentScroll.setMaxHeight(Double.MAX_VALUE);
            contentScroll.getStyleClass().add("peppol-detail-scroll");
            configurePeppolDetailScroll(contentScroll, contentSurface, content);
            VBox.setVgrow(contentScroll, Priority.ALWAYS);
            contentHost = contentScroll;
        }

        if (detailsBox.getChildren().size() > 1) {
            detailsBox.getChildren().set(1, contentHost);
        } else {
            detailsBox.getChildren().add(contentHost);
        }
    }

    static void configurePeppolDetailScroll(ScrollPane scroll, Region contentSurface, Node content) {
        // Several of these properties can change during one JavaFX pulse. Queue
        // at most one measurement for that pulse; otherwise a scrollbar update
        // can feed back into layout/skin changes and keep the pointer over the
        // tab strip oscillating between targets.
        final boolean[] updateQueued = {false};
        Runnable requestScrollbarUpdate = () -> {
            if (updateQueued[0]) {
                return;
            }
            updateQueued[0] = true;
            Platform.runLater(() -> {
                updateQueued[0] = false;
                updatePeppolDetailScrollbar(scroll, contentSurface, content);
            });
        };
        scroll.skinProperty().addListener((observable, oldSkin, newSkin) -> requestScrollbarUpdate.run());
        scroll.viewportBoundsProperty().addListener((observable, oldBounds, newBounds) ->
            requestScrollbarUpdate.run());
        scroll.sceneProperty().addListener((observable, oldScene, newScene) -> requestScrollbarUpdate.run());
        content.layoutBoundsProperty().addListener((observable, oldBounds, newBounds) ->
            requestScrollbarUpdate.run());
        // boundsInParent also changes when the content is translated by a
        // scroll. It is not a size signal and listening to it creates a
        // needless update loop while the user moves through the detail pane.
        requestScrollbarUpdate.run();
    }

    private static void updatePeppolDetailScrollbar(ScrollPane scroll, Region contentSurface, Node content) {
        double viewportHeight = scroll.getViewportBounds().getHeight();
        double viewportWidth = scroll.getViewportBounds().getWidth();
        Insets surfaceInsets = contentSurface.getInsets();
        double contentWidth = Math.max(0.0,
            viewportWidth - surfaceInsets.getLeft() - surfaceInsets.getRight());
        double contentHeight = content.getLayoutBounds().getHeight();
        if (content instanceof Region region && contentWidth > 0) {
            contentHeight = region.prefHeight(contentWidth);
        }
        contentHeight += surfaceInsets.getTop() + surfaceInsets.getBottom();
        boolean overflowing = ScrollViewportMath.isOverflowing(viewportHeight, contentHeight);
        // The stylesheet shows a bar on hover; with nothing to scroll the kept gutter stays empty.
        scroll.pseudoClassStateChanged(NO_OVERFLOW, !overflowing);

        ScrollBar verticalBar = null;
        for (Node node : scroll.lookupAll(".scroll-bar")) {
            if (node instanceof ScrollBar candidate
                && candidate.getOrientation() == Orientation.VERTICAL) {
                verticalBar = candidate;
                break;
            }
        }
        if (verticalBar == null) {
            return;
        }

        // Keep the ScrollPane's vertical gutter stable with VbarPolicy.ALWAYS,
        // but mutate the skin only when the desired state actually changes.
        // In particular, avoid toggling CSS classes here: CSS reapplication can
        // invalidate layout and cause the same listeners to fire again.
        double opacity = overflowing ? 1.0 : 0.0;
        if (Double.compare(verticalBar.getOpacity(), opacity) != 0) {
            verticalBar.setOpacity(opacity);
        }
        boolean mouseTransparent = !overflowing;
        if (verticalBar.isMouseTransparent() != mouseTransparent) {
            verticalBar.setMouseTransparent(mouseTransparent);
        }
        if (!overflowing && Double.compare(scroll.getVvalue(), 0.0) != 0) {
            scroll.setVvalue(0.0);
        }
    }

    Pane peppolDetailsTabs(PeppolLookupResult result,
        PeppolDetailsTab selectedTab,
        Consumer<PeppolDetailsTab> onSelected) {
        PeppolDiscoveryDetails details = result == null ? PeppolDiscoveryDetails.empty() : result.discoveryDetails();
        // One row that never wraps: the panel is only 387 px wide, and a second line of tabs reads as
        // a different control. The tabs have room between them, and if the row is ever too narrow (a
        // large zoom) use shorter labels before allowing an ellipsis.
        TabStrip tabs = new TabStrip(10);
        // The row takes the panel's width, so it knows whether the counts fit; the tabs stay at its left.
        tabs.setMaxWidth(Double.MAX_VALUE);
        tabs.setAlignment(Pos.CENTER_LEFT);
        tabs.setMinWidth(0);
        tabs.getStyleClass().add("peppol-detail-tabs");
        ToggleGroup group = new ToggleGroup();
        for (PeppolDetailsTab tab : PeppolDetailsTab.values()) {
            String label = peppolDetailsTabLabel(tab, details);
            String count = peppolDetailsTabCount(tab, details);
            ToggleButton button = new ToggleButton(tab.label());
            if (!count.isEmpty()) {
                Label badge = new Label(count);
                badge.getStyleClass().add("peppol-detail-tab-count");
                badge.setMouseTransparent(true);
                button.setGraphic(badge);
                button.setContentDisplay(ContentDisplay.RIGHT);
                button.setGraphicTextGap(3);
                tabs.counted.add(new Counted(button, badge));
            }
            button.setToggleGroup(group);
            button.setSelected(tab == selectedTab);
            button.setMinWidth(0);
            button.setMaxWidth(Region.USE_PREF_SIZE);
            // The name repeats the visible label, count included.
            button.setAccessibleText(Messages.text("tab.name", label));
            button.setTooltip(new Tooltip(label));
            button.setUserData(tab);
            button.getStyleClass().add("peppol-detail-tab");
            button.setOnAction(event -> {
                // A ToggleButton in a group can be toggled off when clicked
                // again. Keep one active tab visible while updating only the
                // detail content below the stable tab strip.
                if (!button.isSelected()) {
                    button.setSelected(true);
                }
                onSelected.accept(tab);
            });
            tabs.getChildren().add(button);
        }
        return tabs;
    }

    /**
     * One row of tabs. The counts after the names show only while the whole row fits with them; in
     * a narrower panel they give way first, so the names stay whole. The accessible name of each tab
     * keeps its count either way.
     */
    record Counted(ToggleButton button, Label badge) {
    }

    static final class TabStrip extends HBox {
        final List<Counted> counted = new ArrayList<>();
        private boolean countsShown = true;
        private boolean compact;
        private final javafx.scene.text.Text measure = new javafx.scene.text.Text();

        TabStrip(double spacing) {
            super(spacing);
        }

        boolean countsShown() {
            return countsShown;
        }

        private double fullLabelWidth() {
            double width = snappedLeftInset() + snappedRightInset();
            for (Node child : getChildren()) {
                width += child.prefWidth(-1);
                if (child instanceof ToggleButton button && button.getUserData() instanceof PeppolDetailsTab tab
                    && !button.getText().equals(tab.label())) {
                    measure.setText(tab.label());
                    measure.setFont(button.getFont());
                    double full = measure.getLayoutBounds().getWidth();
                    measure.setText(button.getText());
                    width += Math.ceil(full - measure.getLayoutBounds().getWidth());
                }
            }
            if (countsShown) {
                for (Counted entry : counted) {
                    width -= entry.badge().prefWidth(-1) + entry.button().getGraphicTextGap();
                }
            }
            return width + getSpacing() * Math.max(0, getChildren().size() - 1);
        }

        @Override
        protected void layoutChildren() {
            double names = fullLabelWidth();
            boolean shorten = getWidth() < names;
            if (compact != shorten) {
                compact = shorten;
                for (Node node : getChildren()) {
                    if (node instanceof ToggleButton button && button.getUserData() instanceof PeppolDetailsTab tab) {
                        button.setText(!compact ? tab.label() : switch (tab) {
                            case BUSINESS_CARD -> Messages.text("card");
                            case DOCUMENT_TYPES -> Messages.text("documents");
                            default -> tab.label();
                        });
                    }
                }
            }
            for (Counted entry : counted) {
                names += entry.badge().prefWidth(-1) + entry.button().getGraphicTextGap();
            }
            boolean fits = getWidth() >= names;
            if (fits != countsShown) {
                countsShown = fits;
                for (Counted entry : counted) {
                    entry.button().setGraphic(fits ? entry.badge() : null);
                }
            }
            super.layoutChildren();
        }
    }
    /** The accessible label of a tab: its name, then the count in brackets when it has one. */
    private String peppolDetailsTabLabel(PeppolDetailsTab tab, PeppolDiscoveryDetails details) {
        String count = peppolDetailsTabCount(tab, details);
        return count.isEmpty() ? tab.label() : tab.label() + " (" + count + ")";
    }

    /** The count shown in the round badge after the tab's name; empty for the tabs without one. */
    private String peppolDetailsTabCount(PeppolDetailsTab tab, PeppolDiscoveryDetails details) {
        return switch (tab) {
            case OVERVIEW, SMP_ACCESS_POINT -> "";
            case BUSINESS_CARD -> Integer.toString(details.businessEntities().size());
            case DOCUMENT_TYPES -> Integer.toString(PeppolDocumentPresentation.group(details).size());
        };
    }

    private Node peppolDetailsContent(PeppolLookupResult result, PeppolDetailsTab selectedTab) {
        if (result == null) {
            VBox message = flatSheet();
            // The panel builds the tabs while this environment is still awaiting its answer.
            message.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("status"), formatPeppolRegistration(null, true)));
            return message;
        }
        PeppolDiscoveryDetails details = result.discoveryDetails();
        return switch (selectedTab) {
            case OVERVIEW -> peppolOverviewDetails(result, details);
            case SMP_ACCESS_POINT -> peppolDiscoveryDetails(details, result.checkedAt());
            case BUSINESS_CARD -> peppolBusinessCard(details.businessEntities());
            case DOCUMENT_TYPES -> peppolDocumentDetails(result);
        };
    }

    private VBox peppolOverviewDetails(PeppolLookupResult result, PeppolDiscoveryDetails details) {
        VBox sheet = flatSheet();
        sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("registration"), formatPeppolRegistration(result)));
        PeppolCompatibility compatibility = peppolService.compatibility(
            invoiceDocumentType.get(), invoiceProcess.get(), List.of(result), false);
        sheet.getChildren().add(supportLine(
            Messages.text("document.type.support"),
            formatPeppolDocumentSupport(compatibility.documentTypeStatus()), "",
            peppolInvoiceSupportStyle(compatibility.documentTypeStatus()),
            peppolInvoiceSupportIcon(compatibility.documentTypeStatus())));
        // The result stands out; the reason after it steps back.
        sheet.getChildren().add(supportLine(
            Messages.text("process.endpoint"),
            formatPeppolEndpointSupport(compatibility.processEndpointStatus()),
            CoreSentences.text(compatibility.processEndpointReason()),
            peppolEndpointSupportStyle(compatibility.processEndpointStatus()),
            peppolEndpointSupportIcon(compatibility.processEndpointStatus())));
        if (!compatibility.matchedSmpRegistration().isBlank()) {
            sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("matched.registration"),
                compatibility.matchedSmpRegistration()));
        }
        if (!compatibility.requestedProcess().isBlank()) {
            sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("requested.process"),
                compatibility.requestedProcess()));
        }
        sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("checked"),
            PEPPOL_TIME_FORMAT.format(result.checkedAt())));
        if (!result.message().isBlank()) {
            sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("result"),
                CoreSentences.text(result.message())));
        }
        sheet.getChildren().add(textLine(WIDE_LABEL_COLUMN, Messages.text("discovery"), details.available()
            ? Messages.text("sml.smp.metadata.returned")
            : Messages.text("no.sml.smp.metadata.was.returned")));
        return sheet;
    }

    /**
     * SMP &amp; AP: three flat sections, Discovery, Access Point and the
     * collapsible SMP signing certificate, separated by hairlines.
     */
    private Node peppolDiscoveryDetails(PeppolDiscoveryDetails details, Instant checkedAt) {
        if (!details.available()) {
            VBox message = flatSheet();
            message.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("discovery"),
                Messages.text("no.sml.smp.metadata.was.returned")));
            return message;
        }
        VBox discovery = flatSheet();
        discovery.getChildren().add(flatTitle(Messages.text("discovery")));
        discovery.getChildren().add(textLine(DETAIL_LABEL_COLUMN, "SML DNS", valueOrUnavailable(details.smlDnsZone())));
        PeppolInlineFlow smp = new PeppolInlineFlow();
        TextArea smpUrl = inlineValue(valueOrUnavailable(details.smpUrl()), "peppol-inline-identifier", null);
        smp.addValue(smpUrl, false);
        if (hasText(details.smpUrl())) {
            smp.addIcon(peppolCopyButton(Messages.text("smp.url"), details.smpUrl()));
        }
        discovery.getChildren().add(flatLine(smp, DETAIL_LABEL_COLUMN, "SMP", "SMP", smpUrl, null));

        VBox content = new VBox(discovery, flatDivider(), peppolAccessPointSection(details, checkedAt),
            peppolSmpPane(details));
        content.setMinWidth(0);
        content.setMaxWidth(Double.MAX_VALUE);
        content.getStyleClass().add("peppol-detail-content");
        return content;
    }

    private Node peppolDocumentDetails(PeppolLookupResult result) {
        VBox content = new VBox();
        content.getStyleClass().add("peppol-detail-content");
        content.getChildren().add(peppolDocumentList(result));
        return content;
    }

    private Node peppolDocumentList(PeppolLookupResult result) {
        PeppolDiscoveryDetails details = result.discoveryDetails();
        Instant checkedAt = result.checkedAt();
        List<PeppolDocumentPresentation.DocumentGroup> groups = PeppolDocumentPresentation.group(details);
        if (groups.isEmpty()) {
            return textLine(WIDE_LABEL_COLUMN, "", Messages.text("no.document.type.details.returned"));
        }

        // The row of the document type the open invoice is published under comes
        // first. It is the registration the invoice-support check selected, so
        // the list never applies a looser match than the Overview does.
        PeppolCompatibility compatibility = peppolService.compatibility(
            invoiceDocumentType.get(), "", List.of(result), false);
        String invoiceRegistration = compatibility.documentTypeStatus() == PeppolInvoiceSupport.SUPPORTED
            ? compatibility.matchedSmpRegistration() : "";
        groups = PeppolDocumentPresentation.thisInvoiceFirst(groups, invoiceRegistration);

        VBox documentList = new VBox();
        documentList.getStyleClass().add("peppol-document-list");
        for (int index = 0; index < groups.size(); index++) {
            PeppolDocumentPresentation.DocumentGroup group = groups.get(index);
            TitledPane pane = peppolDocumentPane(group, details, checkedAt,
                PeppolDocumentPresentation.isThisInvoice(group, invoiceRegistration));
            if (index == 0) {
                pane.getStyleClass().add("peppol-document-pane-first");
            }
            documentList.getChildren().add(pane);
        }
        return documentList;
    }

    static String documentTooltip(String friendlyName, String documentType) {
        return documentType == null || documentType.isBlank() ? friendlyName : friendlyName + "\n" + documentType;
    }

    private TitledPane peppolDocumentPane(PeppolDocumentPresentation.DocumentGroup group,
        PeppolDiscoveryDetails details, Instant checkedAt, boolean thisInvoice) {
        String friendlyName = PeppolDocumentPresentation.localizedName(PeppolDocumentTypeFormatter.format(group.documentType()));
        PeppolDocumentPresentation.NameParts name = PeppolDocumentPresentation.splitName(friendlyName);
        int processCount = group.processGroups().size();
        var lifecycle = PeppolDocumentPresentation.bestLifecycle(group.endpoints(), checkedAt);
        String status = lifecycle.label();

        // One baseline for every piece of text; the chevron and the dot sit on it.
        SVGPath chevron = zoomedIcon(NEXT_ICON, DesktopUi.ICON_INLINE, "peppol-document-chevron");
        HBox heading = flatRowHeading(chevron);

        Label main = new Label(name.main());
        main.setTextOverrun(OverrunStyle.ELLIPSIS);
        main.getStyleClass().add("peppol-document-name");
        Label remainder = null;
        if (!name.remainder().isBlank()) {
            remainder = new Label(name.remainder());
            remainder.setTextOverrun(OverrunStyle.ELLIPSIS);
            remainder.getStyleClass().add("peppol-document-remainder");
        }
        // The name is the only part of the row that gives way: the remainder first, then the main
        // name, each with an ellipsis, so the count and the dot always stay inside the row. The
        // whole name is in a tooltip, above the full identifier: two registrations can share a name.
        heading.getChildren().add(new DocumentName(main, remainder));
        Tooltip.install(heading, new Tooltip(documentTooltip(friendlyName, group.documentType())));

        if (thisInvoice) {
            Label tag = new Label(Messages.text("this.invoice"));
            tag.setMinWidth(Region.USE_PREF_SIZE);
            tag.getStyleClass().add("peppol-this-invoice");
            heading.getChildren().add(tag);
        }

        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        heading.getChildren().add(spacer);

        // At the right: the process count, right-aligned in a fixed column, then the status dot, which
        // keeps its place in every row, so the dots line up down the list whatever the names are. One
        // process is the usual case and says nothing; the count and its column show from two on.
        if (processCount > 1) {
            StackPane countColumn = new StackPane();
            countColumn.setAlignment(Pos.CENTER_RIGHT);
            DoubleExpression countWidth = DesktopUi.interfaceZoom().multiply(COUNT_COLUMN_WIDTH);
            countColumn.minWidthProperty().bind(countWidth);
            countColumn.prefWidthProperty().bind(countWidth);
            countColumn.maxWidthProperty().bind(countWidth);
            Label count = new Label(PeppolDocumentPresentation.processCountText(processCount));
            count.setMinWidth(0);
            count.getStyleClass().add("peppol-document-count");
            countColumn.getChildren().add(count);
            heading.getChildren().add(countColumn);
        }
        StackPane dotColumn = zoomedSize(new StackPane(), 8, 8);
        dotColumn.setAlignment(Pos.CENTER_RIGHT);
        if (!status.isBlank()) {
            // Colour is never the only signal: the dot has the status word as its
            // tooltip, and the row's accessible name carries it.
            Region dot = zoomedSize(new Region(), 8, 8);
            dot.getStyleClass().addAll("peppol-document-dot",
                "peppol-document-dot-" + lifecycle.style);
            Tooltip.install(dot, new Tooltip(status));
            dotColumn.getChildren().add(dot);
        }
        heading.getChildren().add(dotColumn);

        // Collapsed content still takes part in CSS and layout, and a participant
        // can publish dozens of document types, so each pane's identifiers and
        // process lines are built the first time it is expanded.
        return flatRow(heading, chevron, PeppolDocumentPresentation.rowAccessibleText(
            friendlyName, processCount, status, thisInvoice),
            () -> peppolDocumentContent(group, details, checkedAt));
    }

    /** The header of a flat collapsible row: a chevron box on one text baseline with what follows. */
    private HBox flatRowHeading(SVGPath chevron) {
        HBox heading = new HBox();
        heading.setAlignment(Pos.BASELINE_LEFT);
        heading.setMinWidth(0);
        heading.setMaxWidth(Double.MAX_VALUE);
        heading.getStyleClass().add("peppol-document-header");
        StackPane chevronBox = zoomedSize(new StackPane(chevron), 14, 14);
        chevronBox.setMouseTransparent(true);
        heading.getChildren().add(chevronBox);
        return heading;
    }

    /** A hairline-separated, collapsed-by-default row whose content is built on first expand. */
    private TitledPane flatRow(HBox heading, SVGPath chevron, String accessibleText,
        Supplier<Node> content) {
        TitledPane pane = new TitledPane();
        pane.setGraphic(heading);
        pane.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        pane.setExpanded(false);
        pane.setAnimated(false);
        pane.setMinWidth(0);
        pane.setMaxWidth(Double.MAX_VALUE);
        pane.setAccessibleText(accessibleText);
        pane.expandedProperty().addListener((observable, oldValue, expanded) -> {
            chevron.setContent(expanded ? DOWN_ICON : NEXT_ICON);
            if (expanded && pane.getContent() == null) {
                pane.setContent(content.get());
            }
            preserveScrollPositionAfterToggle.accept(pane);
        });
        pane.getStyleClass().add("peppol-document-pane");
        return pane;
    }

    /**
     * The expanded sheet: a fixed label column, the value, and a trailing slot
     * for a copy button or the endpoint status, laid out line by line by
     * {@link PeppolInlineFlow}. Each process is a block under a hairline: a
     * Process line and one Endpoint line per endpoint.
     */
    private VBox peppolDocumentContent(PeppolDocumentPresentation.DocumentGroup group,
        PeppolDiscoveryDetails details, Instant checkedAt) {
        VBox sheet = new VBox();
        sheet.setMinWidth(0);
        sheet.setMaxWidth(Double.MAX_VALUE);
        sheet.getStyleClass().add("peppol-document-sheet");

        PeppolDocumentPresentation.IdentifierParts document =
            PeppolDocumentPresentation.splitIdentifier(group.documentType());
        PeppolInlineFlow identity = new PeppolInlineFlow();
        TextArea identifier = inlineValue(valueOrUnavailable(document.value()), "peppol-inline-identifier", null);
        identifier.getStyleClass().add(SHEET_VALUE_STYLE);
        identity.addValue(identifier, false);
        if (!document.scheme().isBlank()) {
            identity.addValue(inlineValue(document.scheme(), "peppol-inline-muted", Messages.text("document.scheme")), true);
        }
        sheet.getChildren().add(sheetLine(identity, Messages.text("identifier"), Messages.text("document.identifier"), identifier,
            peppolCopyButton(Messages.text("document.identifier.copy"), group.documentType())));

        if (group.endpoints().isEmpty()) {
            Label message = new Label(endpointMetadataMessage(details.endpointMetadataStatus(group.documentType())));
            message.setWrapText(true);
            message.setMinWidth(0);
            message.getStyleClass().add("peppol-document-empty");
            sheet.getChildren().add(message);
            return sheet;
        }

        // Each process, with its endpoints, is a block under a hairline, so several processes read
        // as separate pairs.
        for (PeppolDocumentPresentation.ProcessGroup processGroup : group.processGroups()) {
            sheet.getChildren().add(sheetDivider());
            addSheetProcess(sheet, processGroup, checkedAt);
        }
        return sheet;
    }

    private void addSheetProcess(VBox sheet, PeppolDocumentPresentation.ProcessGroup processGroup,
        Instant checkedAt) {
        List<PeppolEndpointDetails> endpoints = processGroup.endpoints();
        // One endpoint: its status sits on the Process line. Several: each
        // Endpoint line carries its own.
        boolean statusOnProcess = endpoints.size() == 1;

        PeppolDocumentPresentation.IdentifierParts process =
            PeppolDocumentPresentation.splitIdentifier(processGroup.process());
        PeppolInlineFlow processLine = new PeppolInlineFlow();
        TextArea processId = inlineValue(valueOrUnavailable(process.value()), "peppol-inline-value", null);
        processId.getStyleClass().add(SHEET_VALUE_STYLE);
        processLine.addValue(processId, false);
        if (!process.scheme().isBlank()) {
            processLine.addValue(inlineValue(process.scheme(), "peppol-inline-muted", Messages.text("process.scheme")), true);
        }
        sheet.getChildren().add(sheetLine(processLine, Messages.text("process"), Messages.text("process.identifier"), processId,
            statusOnProcess ? peppolEndpointStatusBadge(
                PeppolDocumentPresentation.lifecycle(endpoints.getFirst(), checkedAt)) : null));

        for (PeppolEndpointDetails endpoint : endpoints) {
            PeppolInlineFlow endpointLine = new PeppolInlineFlow();
            boolean hasUrl = !endpoint.endpointUrl().isBlank();
            TextArea url = inlineValue(valueOrUnavailable(endpoint.endpointUrl()), "peppol-inline-identifier", null);
            url.getStyleClass().add(SHEET_VALUE_STYLE);
            endpointLine.addValue(url, false);
            if (hasUrl) {
                endpointLine.addIcon(peppolCopyButton(Messages.text("endpoint.url"), endpoint.endpointUrl()));
            }
            if (!endpoint.transportProfile().isBlank()) {
                endpointLine.addValue(inlineValue(endpoint.transportProfile(), "peppol-inline-muted",
                    Messages.text("transport.profile")), true);
            }
            if (endpoint.serviceActiveFrom() != null) {
                endpointLine.addValue(inlineValue(
                    Messages.text("active.from.format", PEPPOL_TIME_FORMAT.format(endpoint.serviceActiveFrom())),
                    "peppol-inline-muted", Messages.text("service.active.from")), true);
            }
            if (endpoint.serviceExpiresAt() != null) {
                endpointLine.addValue(inlineValue(
                    Messages.text("date.expires", PEPPOL_TIME_FORMAT.format(endpoint.serviceExpiresAt())),
                    "peppol-inline-muted", Messages.text("service.expires.at")), true);
            }
            sheet.getChildren().add(sheetLine(endpointLine, Messages.text("endpoint"), Messages.text("endpoint.url"), url,
                statusOnProcess ? null : peppolEndpointStatusBadge(
                    PeppolDocumentPresentation.lifecycle(endpoint, checkedAt))));
        }
    }

    /**
     * A document type's name in its row: the main part in bold, then the rest of the name. It may
     * be narrower than its text: the rest gives way first, then the main part, each with an
     * ellipsis. Its baseline is the main part's, so it sits on the row's text line.
     */
    static final class DocumentName extends Region {
        private static final double GAP = 8;
        private final Label main;
        private final Label remainder;

        DocumentName(Label main, Label remainder) {
            this.main = main;
            this.remainder = remainder;
            main.setMinWidth(0);
            getChildren().add(main);
            if (remainder != null) {
                remainder.setMinWidth(0);
                getChildren().add(remainder);
            }
            setMinWidth(0);
            setMaxWidth(Region.USE_PREF_SIZE);
        }

        private double gap() {
            return remainder == null ? 0 : DesktopUi.interfaceZoom().get() * GAP;
        }

        @Override
        protected double computePrefWidth(double height) {
            double width = main.prefWidth(-1);
            if (remainder != null) {
                width += gap() + remainder.prefWidth(-1);
            }
            return snappedLeftInset() + width + snappedRightInset();
        }

        @Override
        protected double computePrefHeight(double width) {
            double height = main.prefHeight(-1);
            if (remainder != null) {
                height = Math.max(height, remainder.prefHeight(-1));
            }
            return snappedTopInset() + height + snappedBottomInset();
        }

        @Override
        protected double computeMinHeight(double width) {
            return computePrefHeight(width);
        }

        @Override
        public double getBaselineOffset() {
            return snappedTopInset() + main.getBaselineOffset();
        }

        @Override
        protected void layoutChildren() {
            double x = snappedLeftInset();
            double available = Math.max(0, getWidth() - x - snappedRightInset());
            double mainWidth = Math.min(snapSizeX(main.prefWidth(-1)), available);
            main.resizeRelocate(x, snappedTopInset(), mainWidth, main.prefHeight(-1));
            if (remainder != null) {
                double rest = Math.max(0, available - mainWidth - gap());
                double remainderWidth = Math.min(snapSizeX(remainder.prefWidth(-1)), rest);
                remainder.setVisible(remainderWidth > 0);
                remainder.resizeRelocate(x + mainWidth + gap(), snappedTopInset()
                    + main.getBaselineOffset() - remainder.getBaselineOffset(), remainderWidth,
                    remainder.prefHeight(-1));
            }
        }

        /** Package-private for tests: the width each part was given. */
        double mainWidth() {
            return main.getWidth();
        }

        double remainderWidth() {
            return remainder == null || !remainder.isVisible() ? 0 : remainder.getWidth();
        }
    }

    /** Adds the label column and the trailing slot to a line of values. */
    private PeppolInlineFlow sheetLine(PeppolInlineFlow flow, String shownLabel, String accessibleLabel,
        TextArea labelled, Node trailing) {
        Label label = new Label(shownLabel);
        label.setAccessibleText(accessibleLabel);
        label.setLabelFor(labelled);
        label.setMinWidth(0);
        label.getStyleClass().add("peppol-sheet-label");
        flow.labelColumn(SHEET_LABEL_COLUMN);
        flow.label(label);
        if (trailing != null) {
            flow.trailing(trailing);
        }
        return flow;
    }

    private Region sheetDivider() {
        Region divider = new Region();
        divider.setMinHeight(1);
        divider.setPrefHeight(1);
        divider.setMaxHeight(1);
        divider.getStyleClass().add("peppol-sheet-divider");
        VBox.setMargin(divider, new Insets(5, 0, 5, 0));
        return divider;
    }

    /**
     * A selectable value in the sheet. A value with no visible label of its own
     * is named "{@code accessibleName}: value"; the others are named by the
     * line's label through {@code setLabelFor}.
     */
    private TextArea inlineValue(String value, String styleClass, String accessibleName) {
        TextArea field = selectableText(value);
        field.getStyleClass().add("peppol-inline-value");
        if (styleClass != null) {
            field.getStyleClass().add(styleClass);
        }
        if (accessibleName != null) {
            field.setAccessibleText(Messages.text("label.value", accessibleName, value));
        }
        return field;
    }

    private Button peppolCopyButton(String subject, String value) {
        // The same naming as the invoice ID's "Copy full invoice ID".
        return CopyFeedback.button(value, Messages.text("copy.format", subject), Messages.text("copy.full.format", subject), 20);
    }

    /** The Access Point section: its title with the status badge, then the details of the selected endpoint. */
    private Node peppolAccessPointSection(PeppolDiscoveryDetails details, Instant checkedAt) {
        List<PeppolEndpointDetails> candidates = details.billingEndpoints().stream()
            .filter(this::isInvoiceAccessPoint)
            .filter(candidate -> candidate.endpointUrl() != null && !candidate.endpointUrl().isBlank())
            .toList();
        PeppolEndpointDetails endpoint = PeppolDocumentPresentation.selectEndpoint(candidates, checkedAt);
        var lifecycle = PeppolDocumentPresentation.lifecycle(endpoint, checkedAt);
        String status = lifecycle.label();

        // A collapsible row like the SMP signing certificate, open by default: the title,
        // the status badge, and the certificate's expiry at the right.
        SVGPath chevron = zoomedIcon(NEXT_ICON, DesktopUi.ICON_INLINE, "peppol-document-chevron");
        HBox heading = flatRowHeading(chevron);
        Label title = new Label(Messages.text("access.point"));
        title.setMinWidth(Region.USE_PREF_SIZE);
        title.getStyleClass().add("peppol-document-name");
        heading.getChildren().add(title);
        if (endpoint != null) {
            Node badge = peppolEndpointStatusBadge(lifecycle);
            HBox.setMargin(badge, new Insets(0, 0, 0, 8));
            heading.getChildren().add(badge);
        }
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        heading.getChildren().add(spacer);
        String hint = endpoint == null || endpoint.certificateValidUntil() == null
            ? ""
            : Messages.text("valid.until.format", PEPPOL_ISO_DATE_FORMAT.format(endpoint.certificateValidUntil()));
        if (!hint.isBlank()) {
            Label validity = new Label(hint);
            validity.setMinWidth(Region.USE_PREF_SIZE);
            validity.getStyleClass().add("peppol-document-count");
            heading.getChildren().add(validity);
        }
        // The header is a graphic, which screen readers do not read inside a TitledPane,
        // so the name carries the endpoint, its status and the expiry.
        TitledPane pane = flatRow(heading, chevron,
            Messages.text("access.point.prefix", valueOrUnavailable(endpoint == null ? "" : endpoint.endpointUrl()))
                + (endpoint == null ? "" : ", " + status) + (hint.isBlank() ? "" : ", " + hint),
            () -> peppolAccessPointContent(endpoint));
        pane.setExpanded(true);
        return pane;
    }

    private Node peppolAccessPointContent(PeppolEndpointDetails endpoint) {
        VBox sheet = new VBox();
        sheet.setMinWidth(0);
        sheet.setMaxWidth(Double.MAX_VALUE);
        sheet.getStyleClass().add("peppol-document-sheet");
        if (endpoint == null) {
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("details"), Messages.text("not.available")));
            return sheet;
        }

        if (hasText(endpoint.endpointUrl())) {
            PeppolInlineFlow urlLine = new PeppolInlineFlow();
            TextArea url = inlineValue(endpoint.endpointUrl(), "peppol-inline-identifier", null);
            url.getStyleClass().add(SHEET_VALUE_STYLE);
            urlLine.addValue(url, false);
            urlLine.addIcon(peppolCopyButton(Messages.text("endpoint.url"), endpoint.endpointUrl()));
            sheet.getChildren().add(flatLine(urlLine, DETAIL_LABEL_COLUMN, "URL", "URL", url, null));
        }
        addOptionalLine(sheet, Messages.text("transport.profile"), Messages.text("transport.profile"), endpoint.transportProfile());
        addOptionalLine(sheet, Messages.text("certificate"), Messages.text("certificate"), endpoint.certificateSubject());
        addOptionalLine(sheet, Messages.text("issuer"), Messages.text("certificate.issuer"), endpoint.certificateIssuer());
        addOptionalLine(sheet, Messages.text("valid"), Messages.text("certificate.valid.from.until"),
            PeppolDocumentPresentation.periodText(endpoint.certificateValidFrom(),
                endpoint.certificateValidUntil(), PEPPOL_TIME_FORMAT));
        addOptionalLine(sheet, Messages.text("technical.contact"), Messages.text("technical.contact"), endpoint.technicalContactUrl());
        addOptionalLine(sheet, Messages.text("technical.information"), Messages.text("technical.information"),
            endpoint.technicalInformationUrl());
        addOptionalLine(sheet, Messages.text("service.description"), Messages.text("service.description"), endpoint.serviceDescription());
        addOptionalLine(sheet, Messages.text("service.period"), Messages.text("service.active.from.expires.at"),
            PeppolDocumentPresentation.periodText(endpoint.serviceActiveFrom(),
                endpoint.serviceExpiresAt(), PEPPOL_TIME_FORMAT));
        return sheet;
    }

    private void addOptionalLine(VBox sheet, String label, String accessibleLabel, String value) {
        if (hasText(value)) {
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, label, accessibleLabel, value, null));
        }
    }

    /**
     * The collapsible SMP signing certificate: a flat row like a document type,
     * with the first certificate's expiry at the right, and the certificate
     * fields as label and value lines on the Peppol wash.
     */
    private TitledPane peppolSmpPane(PeppolDiscoveryDetails details) {
        SVGPath chevron = zoomedIcon(NEXT_ICON, DesktopUi.ICON_INLINE, "peppol-document-chevron");
        HBox heading = flatRowHeading(chevron);
        Label title = new Label(Messages.text("smp.signing.certificate"));
        title.setMinWidth(Region.USE_PREF_SIZE);
        title.getStyleClass().add("peppol-document-name");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        heading.getChildren().addAll(title, spacer);
        String hint = PeppolDocumentPresentation.signingCertificateHint(
            details.smpSigningCertificates(), PEPPOL_ISO_DATE_FORMAT);
        if (!hint.isBlank()) {
            Label validity = new Label(hint);
            validity.setMinWidth(Region.USE_PREF_SIZE);
            validity.getStyleClass().add("peppol-document-count");
            heading.getChildren().add(validity);
        }
        // The header is a graphic, which screen readers do not read inside a
        // TitledPane, so the name carries the SMP and what the row holds.
        return flatRow(heading, chevron,
            Messages.text("signing.certificate.details.format", valueOrUnavailable(details.smpUrl()))
                + (hint.isBlank() ? "" : ", " + hint),
            () -> peppolSmpContent(details.smpSigningCertificates()));
    }

    private Node peppolSmpContent(List<PeppolSmpCertificate> certificates) {
        VBox sheet = new VBox();
        sheet.setMinWidth(0);
        sheet.setMaxWidth(Double.MAX_VALUE);
        sheet.getStyleClass().add("peppol-document-sheet");
        if (certificates == null || certificates.isEmpty()) {
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("certificate.details"),
                Messages.text("smp.signing.certificate.details.unavailable")));
            return sheet;
        }

        boolean multipleCertificates = certificates.size() > 1;
        for (int index = 0; index < certificates.size(); index++) {
            PeppolSmpCertificate certificate = certificates.get(index);
            if (index > 0) {
                sheet.getChildren().add(sheetDivider());
            }
            if (multipleCertificates) {
                sheet.getChildren().add(flatTitle(Messages.text("certificate.prefix", index + 1)));
            }
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("subject"), valueOrUnavailable(certificate.subject())));
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("issuer"), valueOrUnavailable(certificate.issuer())));
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("serial.number"),
                formatSmpSerial(certificate.serialNumber())));
            addOptionalLine(sheet, Messages.text("valid"), Messages.text("not.before.valid.from.not.after.valid"),
                PeppolDocumentPresentation.periodText(certificate.validFrom(), certificate.validUntil(),
                    PEPPOL_TIME_FORMAT));
            String publicKey = valueOrUnavailable(certificate.publicKeyAlgorithm());
            if (certificate.publicKeySizeBits() > 0 && certificate.publicKeyAlgorithm() != null
                && !certificate.publicKeyAlgorithm().isBlank()) {
                publicKey = Messages.text("key.bits", publicKey, String.valueOf(certificate.publicKeySizeBits()));
            }
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("public.key"), publicKey));
            sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("signature.algorithm"),
                valueOrUnavailable(certificate.signatureAlgorithm())));
        }
        return sheet;
    }

    private String formatSmpSerial(String serialNumber) {
        String value = valueOrUnavailable(serialNumber);
        if (serialNumber == null || serialNumber.isBlank()) {
            return value;
        }
        try {
            return value + " / 0x" + new BigInteger(value).toString(16);
        } catch (NumberFormatException ignored) {
            return value;
        }
    }

    private Label peppolEndpointStatusBadge(PeppolDocumentPresentation.Lifecycle lifecycle) {
        String status = lifecycle.label();
        Label badge = new Label(status);
        badge.getStyleClass().addAll("peppol-endpoint-status",
            "peppol-endpoint-status-" + lifecycle.style);
        badge.setMinWidth(Region.USE_PREF_SIZE);
        badge.setAccessibleText(Messages.text("endpoint.status.format", status));
        return badge;
    }

    /** {@code active}, {@code future}, {@code expired} or {@code inactive}: the colour family of a lifecycle status. */

    /**
     * Business Card: each entity is a block of label and value lines (the name
     * at 600), entities separated by a hairline. The tab label has the count.
     */
    private VBox peppolBusinessCard(List<PeppolBusinessEntity> entities) {
        VBox content = new VBox();
        content.setMinWidth(0);
        content.setMaxWidth(Double.MAX_VALUE);
        content.getStyleClass().add("peppol-detail-content");
        if (entities.isEmpty()) {
            VBox message = flatSheet();
            message.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("business.card.heading"),
                Messages.text("no.business.card.information.was.returned")));
            content.getChildren().add(message);
            return content;
        }
        for (int index = 0; index < entities.size(); index++) {
            PeppolBusinessEntity entity = entities.get(index);
            if (index > 0) {
                content.getChildren().add(flatDivider());
            }
            VBox sheet = flatSheet();
            for (PeppolBusinessName name : entity.names()) {
                String label = businessNameLabel(name.language());
                sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, label, label, name.value(),
                    "peppol-inline-strong"));
            }
            if (!entity.countryCode().isBlank()) {
                sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("country"),
                    countryDisplayName(entity.countryCode())));
            }
            if (entity.registrationDate() != null) {
                sheet.getChildren().add(textLine(DETAIL_LABEL_COLUMN, Messages.text("registration.date"),
                    PEPPOL_DATE_FORMAT.format(entity.registrationDate())));
            }
            content.getChildren().add(sheet);
        }
        return content;
    }

    private String businessNameLabel(String language) {
        if (language == null || language.isBlank()) {
            return Messages.text("name");
        }
        String displayLanguage = Locale.forLanguageTag(language).getDisplayLanguage(Locale.forLanguageTag(Messages.LANGUAGE));
        if (displayLanguage.isBlank()) {
            displayLanguage = language.toUpperCase(Locale.ROOT);
        }
        return Messages.text("name.language", displayLanguage);
    }

    private String countryDisplayName(String countryCode) {
        String normalized = countryCode.toUpperCase(Locale.ROOT);
        String name = Locale.of("", normalized).getDisplayCountry(Locale.forLanguageTag(Messages.LANGUAGE));
        return (name.isBlank() ? normalized : name) + " (" + normalized + ")";
    }

    private boolean isInvoiceAccessPoint(PeppolEndpointDetails endpoint) {
        String documentType = endpoint.documentType().toLowerCase(Locale.ROOT);
        return !documentType.contains("creditnote")
            && (documentType.contains("::invoice##") || documentType.contains("::crossindustryinvoice##"));
    }

    /** A white-surface sheet of label and value lines; its padding lines text up with a document-type row. */
    private VBox flatSheet() {
        VBox sheet = new VBox();
        sheet.setMinWidth(0);
        sheet.setMaxWidth(Double.MAX_VALUE);
        sheet.getStyleClass().add("peppol-flat-sheet");
        return sheet;
    }

    private Label flatTitle(String text) {
        Label title = new Label(text);
        title.setMinWidth(Region.USE_PREF_SIZE);
        title.getStyleClass().add("peppol-flat-title");
        return title;
    }

    private Region flatDivider() {
        Region divider = new Region();
        divider.setMinHeight(1);
        divider.setPrefHeight(1);
        divider.setMaxHeight(1);
        divider.getStyleClass().add("peppol-flat-divider");
        return divider;
    }

    private static boolean hasText(String value) {
        return value != null && !value.isBlank();
    }

    private PeppolInlineFlow textLine(double column, String label, String value) {
        return textLine(column, label, label, value, null);
    }

    private PeppolInlineFlow textLine(double column, String label, String accessibleLabel, String value,
        String valueStyleClass) {
        PeppolInlineFlow flow = new PeppolInlineFlow();
        TextArea field = inlineValue(value, valueStyleClass, null);
        flow.addValue(field, false);
        return flatLine(flow, column, label, accessibleLabel, field, null);
    }

    /**
     * A line whose state is carried by a drawn icon and the words together,
     * never by the text colour alone: the icon and the result, then the reason
     * in Slate regular after a " · ".
     */
    private PeppolInlineFlow supportLine(String label, String result, String reason, String styleClass,
        String iconPath) {
        PeppolInlineFlow flow = new PeppolInlineFlow();
        StackPane icon = zoomedSize(new StackPane(statusIcon(iconPath, "peppol-support-icon")), 16, 16);
        icon.getChildren().getFirst().getStyleClass().add(styleClass);
        icon.setMouseTransparent(true);
        flow.addIcon(icon);
        TextArea field = selectableText(result);
        field.getStyleClass().add(styleClass);
        flow.addValue(field, false);
        if (hasText(reason)) {
            TextArea why = inlineValue(reason, "peppol-inline-muted", null);
            // The result's name already carries the reason; the area stays selectable.
            why.setAccessibleRole(AccessibleRole.NODE);
            flow.addValue(why, true);
            field.setAccessibleText(Messages.text("label.value", label, result) + " \u2014 " + reason);
        }
        return flatLine(flow, WIDE_LABEL_COLUMN, label, label, field, null);
    }

    /** Puts the Slate label column (named {@code accessibleLabel}) in front of a line of values. */
    private PeppolInlineFlow flatLine(PeppolInlineFlow flow, double column, String shownLabel,
        String accessibleLabel, TextArea labelled, Node trailing) {
        flow.labelColumn(column);
        if (!shownLabel.isBlank()) {
            Label label = new Label(shownLabel);
            label.setAccessibleText(accessibleLabel);
            label.setLabelFor(labelled);
            label.setWrapText(true);
            label.setMinWidth(0);
            label.getStyleClass().add("peppol-sheet-label");
            flow.label(label);
        }
        if (trailing != null) {
            flow.trailing(trailing);
        }
        return flow;
    }

    private String valueOrUnavailable(String value) {
        return value == null || value.isBlank() ? Messages.text("not.available") : value;
    }

    static String endpointMetadataMessage(PeppolEndpointMetadataStatus status) {
        return switch (status == null ? PeppolEndpointMetadataStatus.UNKNOWN : status) {
            case FETCHED, MISSING -> Messages.text("no.endpoint.metadata.was.returned.for.this");
            case FAILED -> Messages.text("endpoint.metadata.lookup.failed.for.this.document");
            case TRUNCATED -> Messages.text("endpoint.metadata.was.not.fetched.because.the");
            case UNKNOWN -> Messages.text("endpoint.metadata.status.is.unknown.for.this");
        };
    }

    private String formatPeppolRegistration(PeppolLookupResult result) {
        return formatPeppolRegistration(result, false);
    }

    static String formatPeppolRegistration(PeppolLookupResult result, boolean checking) {
        if (result == null) {
            return checking ? Messages.text("checking") : Messages.text("not.checked");
        }
        String registration = formatPeppolRegistrationState(result);
        String detail = result.status() == PeppolStatus.LOOKUP_FAILED && !result.message().isBlank()
            ? " — " + CoreSentences.text(result.message())
            : "";
        return registration + detail;
    }

    /**
     * The registration state alone, without a failure reason: a short label for the
     * environment options. The full reason belongs in the result body.
     */
    static String formatPeppolRegistrationState(PeppolLookupResult result) {
        return switch (result.status()) {
            case REGISTERED -> Messages.text("registered");
            case NOT_REGISTERED -> Messages.text("not.registered");
            case LOOKUP_FAILED -> Messages.text("lookup.failed");
        };
    }

    /** Plain words: the same text is the accessible name of the environment options. */
    static String formatPeppolDocumentSupport(PeppolInvoiceSupport support) {
        return switch (support) {
            case SUPPORTED -> Messages.text("published.by.smp");
            case NOT_SUPPORTED -> Messages.text("not.published.by.smp");
            case CHECKING -> Messages.text("checking.smp.publication");
            case UNKNOWN -> Messages.text("publication.unknown");
        };
    }

    static String formatPeppolEndpointSupport(PeppolProcessEndpointSupport support) {
        return switch (support) {
            case SUPPORTED -> Messages.text("active.as4.v2.endpoint.metadata.available");
            case AVAILABLE_REQUIRES_SELECTION -> Messages.text("active.as4.v2.endpoint.metadata.available.choose");
            case NOT_SUPPORTED -> Messages.text("no.matching.active.endpoint");
            case CHECKING -> Messages.text("checking.process.and.endpoints");
            case UNKNOWN -> Messages.text("process.and.endpoint.unresolved");
        };
    }

    private static String peppolInvoiceSupportIcon(PeppolInvoiceSupport support) {
        return switch (support) {
            case SUPPORTED -> DesktopUi.CHECK_ICON;
            case NOT_SUPPORTED -> DesktopUi.WARNING_ICON;
            case CHECKING -> DesktopUi.PENDING_ICON;
            case UNKNOWN -> DesktopUi.INFO_ICON;
        };
    }

    private static String peppolEndpointSupportIcon(PeppolProcessEndpointSupport support) {
        return switch (support) {
            case SUPPORTED -> DesktopUi.CHECK_ICON;
            case NOT_SUPPORTED -> DesktopUi.WARNING_ICON;
            case CHECKING -> DesktopUi.PENDING_ICON;
            case AVAILABLE_REQUIRES_SELECTION, UNKNOWN -> DesktopUi.INFO_ICON;
        };
    }

    private String peppolInvoiceSupportStyle(PeppolInvoiceSupport support) {
        return switch (support) {
            case SUPPORTED -> "peppol-invoice-support-supported";
            case NOT_SUPPORTED -> "peppol-invoice-support-not-supported";
            case CHECKING -> "peppol-invoice-support-checking";
            case UNKNOWN -> "peppol-invoice-support-unknown";
        };
    }

    private String peppolEndpointSupportStyle(PeppolProcessEndpointSupport support) {
        return switch (support) {
            case SUPPORTED -> "peppol-invoice-support-supported";
            case AVAILABLE_REQUIRES_SELECTION -> "peppol-invoice-support-unknown";
            case NOT_SUPPORTED -> "peppol-invoice-support-not-supported";
            case CHECKING -> "peppol-invoice-support-checking";
            case UNKNOWN -> "peppol-invoice-support-unknown";
        };
    }
}
