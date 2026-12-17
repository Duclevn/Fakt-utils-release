package com.facturxutils.desktop;

import com.facturxutils.core.CiiToUblResult;
import com.facturxutils.core.FacturxDocument;
import com.facturxutils.core.FacturxException;
import com.facturxutils.core.FacturxService;
import com.facturxutils.core.InvoicePartyDetails;
import com.facturxutils.core.InvoiceSourceType;
import com.facturxutils.core.InvoiceSummary;
import com.facturxutils.core.OpenedXmlInvoice;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolEndpointCandidate;
import com.facturxutils.core.PeppolParty;
import com.facturxutils.core.PeppolService;
import com.facturxutils.core.SaveOptions;
import com.facturxutils.core.SaveResult;
import com.facturxutils.core.SignedPdfSaveException;
import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.UblToCiiResult;
import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationIssue;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import com.facturxutils.core.XmlInvoiceAnalysis;
import com.facturxutils.core.XmlSaveValidator;
import com.facturxutils.desktop.PdfPagePreview.PdfRenderTarget;
import com.facturxutils.desktop.PdfPagePreview.RenderedPdfPage;
import com.facturxutils.desktop.worker.InvoiceWorkerClient;
import com.facturxutils.desktop.worker.UpdateCheck;
import com.facturxutils.desktop.worker.WorkerOperation;
import com.facturxutils.desktop.worker.WorkerRequest;
import com.facturxutils.desktop.worker.WorkerResultAdapter;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.InvalidPathException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Properties;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.prefs.Preferences;
import javafx.application.Application;
import javafx.application.ConditionalFeature;
import javafx.application.Platform;
import javafx.animation.Animation;
import javafx.animation.AnimationTimer;
import javafx.animation.PauseTransition;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleDoubleProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.concurrent.Task;
import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Insets;
import javafx.geometry.Orientation;
import javafx.event.EventHandler;
import javafx.beans.value.ChangeListener;
import javafx.collections.ObservableList;
import javafx.collections.ListChangeListener;
import javafx.geometry.Pos;
import javafx.geometry.Side;
import javafx.geometry.Rectangle2D;
import javafx.scene.AccessibleRole;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.MenuButton;
import javafx.scene.control.MenuItem;
import javafx.scene.control.OverrunStyle;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.RadioMenuItem;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.SeparatorMenuItem;
import javafx.scene.control.SplitMenuButton;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.ToggleGroup;
import javafx.scene.control.Tooltip;
import javafx.scene.control.TitledPane;
import javafx.scene.input.InputEvent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyCodeCombination;
import javafx.scene.input.KeyCombination;
import javafx.scene.input.KeyEvent;
import javafx.scene.image.Image;
import javafx.scene.layout.BorderPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Screen;
import javafx.stage.Stage;
import javafx.stage.StageStyle;
import javafx.stage.WindowEvent;
import javafx.util.Duration;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.fxmisc.richtext.CodeArea;

import static com.facturxutils.desktop.DesktopUi.CONVERT_ICON;
import static com.facturxutils.desktop.DesktopUi.VALIDATE_ICON;
import static com.facturxutils.desktop.DesktopUi.assistiveTabStop;
import static com.facturxutils.desktop.DesktopUi.copyToClipboard;
import static com.facturxutils.desktop.DesktopUi.iconButton;
import static com.facturxutils.desktop.DesktopUi.isInside;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

public class FacturxDesktopApp extends Application {
    private static final String APP_NAME = "Fakt-utils";
    private static final String APP_TAGLINE = "Check, edit and convert e-invoices";
    private static final double INITIAL_WINDOW_WIDTH = 1280.0;
    private static final double INITIAL_WINDOW_HEIGHT = 820.0;
    private static final double MIN_WINDOW_WIDTH = 640.0;
    private static final double MIN_WINDOW_HEIGHT = 420.0;
    /** Matches the core's 100 MiB source limit. */
    private static final long MAX_PREVIEW_PDF_BYTES = 100L * 1024 * 1024;
    private static final long XML_EDITOR_DEBOUNCE_MILLIS = 250;
    /** How long Cancel waits for the work to unwind after the worker is stopped before abandoning it. */
    private static final Duration CANCEL_GRACE_PERIOD = Duration.seconds(3);
    private static final String XML_EDITOR_HELP =
        "Ctrl+F finds text in the XML and Ctrl+H replaces it. Ctrl+Shift+[ collapses the element at the caret and "
            + "Ctrl+Shift+] expands it. Copy in the tab row copies the whole document.";
    private static final KeyCodeCombination FIND_SHORTCUT = new KeyCodeCombination(
        KeyCode.F,
        KeyCombination.SHORTCUT_DOWN);
    private static final KeyCodeCombination REPLACE_SHORTCUT = new KeyCodeCombination(
        KeyCode.H,
        KeyCombination.SHORTCUT_DOWN);
    static final KeyCodeCombination SAVE_SHORTCUT = new KeyCodeCombination(
        KeyCode.S,
        KeyCombination.SHORTCUT_DOWN);
    static final KeyCodeCombination OPEN_SHORTCUT = new KeyCodeCombination(
        KeyCode.O,
        KeyCombination.SHORTCUT_DOWN);
    static final KeyCodeCombination NEW_TEST_INVOICE_SHORTCUT = new KeyCodeCombination(
        KeyCode.N,
        KeyCombination.SHORTCUT_DOWN);
    private static final String NO_INVOICE = "Open an invoice first";
    static final KeyCodeCombination VALIDATE_SHORTCUT = new KeyCodeCombination(KeyCode.F5);
    private static final KeyCodeCombination VALIDATE_ALTERNATE_SHORTCUT = new KeyCodeCombination(
        KeyCode.ENTER,
        KeyCombination.SHORTCUT_DOWN);
    private static final KeyCodeCombination NEXT_TAB_SHORTCUT = new KeyCodeCombination(
        KeyCode.TAB,
        KeyCombination.CONTROL_DOWN);
    private static final KeyCodeCombination PREVIOUS_TAB_SHORTCUT = new KeyCodeCombination(
        KeyCode.TAB,
        KeyCombination.CONTROL_DOWN,
        KeyCombination.SHIFT_DOWN);
    private static final KeyCodeCombination CLOSE_TAB_SHORTCUT = new KeyCodeCombination(
        KeyCode.W,
        KeyCombination.SHORTCUT_DOWN);
    private static final double BASE_FONT_SIZE = 12.0;
    private static final double APP_ZOOM_MIN = 0.8;
    private static final double APP_ZOOM_MAX = 1.6;
    private static final double APP_ZOOM_STEP = 0.1;
    private static final String APP_ZOOM_KEY = "ui-zoom";
    private static final String FALLING_SNOW_KEY = "falling-snow";
    private static final String APP_ICON_RESOURCE = "peppol-utils-logo-128.png";
    /** Runs on the JavaFX thread once the window shows. The JAR's launcher sets it on macOS. */
    static Runnable whenShown = () -> { };
    private static final String LAST_OPEN_DIRECTORY_KEY = "last-open-directory";
    private static final Preferences USER_PREFERENCES =
        Preferences.userNodeForPackage(FacturxDesktopApp.class);
    private final RecentInvoices recentInvoices = new RecentInvoices(USER_PREFERENCES);

    @FunctionalInterface
    private interface BackgroundWork<T> {
        T run() throws Exception;
    }

    private record LoadedDocument(
        FacturxDocument document,
        XmlInvoiceAnalysis analysis,
        String peppolDocumentType,
        String peppolProcess
    ) {
    }

    private record SavedDocument(
        SaveResult result,
        LoadedDocument loaded,
        String reloadWarning
    ) {
    }

    private record ValidationRequest(
        FacturxDocument document,
        byte[] xml,
        boolean hasUnsavedChanges,
        ValidationProfile profile,
        String ruleSetVersion
    ) {
    }

    private record SaveValidation(
        FacturxDocument document,
        byte[] xml,
        ValidationReport report,
        Path targetPath
    ) {
    }

    private record VisualizedDocument(
        byte[] pdfBytes,
        PDDocument pdf,
        PdfPageStack.Source pages,
        RenderedPdfPage firstPage
    ) {
    }

    private record EditorRefresh(
        XmlSyntaxHighlighter.Highlight highlighting,
        InvoiceSummary summary,
        List<PeppolEndpointCandidate> peppolEndpoints,
        List<InvoicePartyDetails> parties,
        String peppolDocumentType,
        String peppolProcess,
        boolean cdar,
        boolean cii,
        boolean ubl,
        String errorMessage
    ) {
    }

    /** The rendering of one document: bytes and view state; the parsed PDF and its image exist only while shown. */
    private static final class VisualizationSlot {
        private byte[] bytes;
        private int page;
        private PdfPageStack.Position position;
        private int pageCount;
        private double zoom = 1.0;
    }

    private final class GeneratedXmlTabState {
        private final String title;
        private final AccessibleCodeArea editor;
        private final XmlFindBar findBar;
        private final XmlSyntaxHighlighter.Edits edits = new XmlSyntaxHighlighter.Edits();
        private final LatestOnlyRefresh<XmlSyntaxHighlighter.Highlight> highlighting =
            new LatestOnlyRefresh<>(editorRefreshExecutor, Platform::runLater);
        // Typing restarts this pause; the text is read and highlighted once it ends.
        private final PauseTransition highlightPause =
            new PauseTransition(Duration.millis(XML_EDITOR_DEBOUNCE_MILLIS));
        private final UnsavedText saved;
        private final DoubleProperty xmlZoom;
        private final String syntaxToken;
        private String currentSyntax;
        private Path outputPath;
        // outputPath starts as a suggestion, so only a completed save proves the output is on disk.
        private boolean persisted;
        // The document row's tab for this output: the selectable title with its "•" mark, and the close button.
        private ToggleButton tabButton;
        private HBox tabBox;
        private VBox xmlBox;
        private DocumentMode mode = DocumentMode.XML;
        // This output's own validation, kept while another document is selected.
        private DocumentValidation validation = DocumentValidation.NONE;
        private final VisualizationSlot visualization = new VisualizationSlot();
        // What the Overview shows for this output; read from its XML off the JavaFX thread.
        private InvoiceSummary summary = InvoiceSummary.empty();
        private List<PeppolEndpointCandidate> endpoints = List.of();
        private List<InvoicePartyDetails> parties = List.of();

        private GeneratedXmlTabState(String title, String xmlText, Path outputPath, String syntaxToken) {
            this.title = title;
            this.editor = new AccessibleCodeArea(title + " XML");
            this.findBar = new XmlFindBar(editor);
            this.xmlZoom = new SimpleDoubleProperty();
            // One text size for every XML editor. The binding is weak, so a closed output can be collected.
            this.xmlZoom.bindBidirectional(xmlEditorZoom);
            this.outputPath = outputPath;
            this.syntaxToken = syntaxToken;
            this.currentSyntax = syntaxToken;
            this.saved = new UnsavedText(editor::getLength, editor::getText);
            this.saved.setSaved(xmlText);
        }

        private byte[] currentXmlBytes() {
            return editor.getText().getBytes(StandardCharsets.UTF_8);
        }

        private boolean hasUnsavedChanges() {
            return !persisted || saved.differs();
        }

        private String formatName() {
            return syntaxToken + " XML";
        }

        private void refreshState() {
            if (tabButton != null) {
                boolean unsaved = hasUnsavedChanges();
                tabButton.setText(unsaved ? title + " •" : title);
                tabButton.setAccessibleText(unsaved ? title + ", unsaved" : title);
            }
            refreshDocumentState();
        }

        private void markSaved(Path savedOutputPath, String writtenText) {
            outputPath = savedOutputPath;
            saved.setSaved(writtenText);
            persisted = true;
            refreshState();
        }

        private String documentLabel() {
            return "converted " + syntaxToken;
        }
    }

    private volatile FacturxService service;
    private final InvoiceWorkerClient workerClient = new InvoiceWorkerClient();
    private final AtomicBoolean serviceReady = new AtomicBoolean();
    private volatile Throwable serviceInitializationFailure;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final PeppolService peppolService = new PeppolService();
    private final ExecutorService peppolExecutor = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("peppol-utils-peppol-lookup-", 0).factory());
    private final ExecutorService backgroundExecutor = Executors.newThreadPerTaskExecutor(
        Thread.ofVirtual().name("peppol-utils-background-work-", 0).factory());
    /** Frees the garbage of finished heavy work in the native desktop; see the class comment. */
    private final IdleHeapRelease heapRelease = new IdleHeapRelease(
        IdleHeapRelease.inNativeImage(), () -> this.busy, FacturxDesktopApp::inForeground,
        backgroundExecutor);
    private final ScheduledExecutorService editorRefreshExecutor = Executors.newSingleThreadScheduledExecutor(
        runnable -> {
            Thread thread = new Thread(runnable, "peppol-utils-editor-refresh");
            thread.setDaemon(true);
            return thread;
        });
    private AccessibleCodeArea xmlEditor;
    private XmlFindBar xmlFindBar;
    private UnsavedText mainXmlSaved;
    // Typing restarts this pause; the XML is read and analysed once it ends.
    private final PauseTransition xmlEditPause = new PauseTransition(Duration.millis(XML_EDITOR_DEBOUNCE_MILLIS));
    // The unsaved state the commands were last refreshed for.
    private boolean commandStateUnsaved;
    private HBox invoiceRow;
    private final PeppolLookupRunner peppolLookupRunner = new PeppolLookupRunner(peppolExecutor);
    private final PeppolDirectoryRunner peppolDirectoryRunner = new PeppolDirectoryRunner(peppolExecutor);
    // Both Peppol views report compatibility with the opened invoice's document type and process.
    private final PeppolEnvironmentSelector peppolEnvironmentSelector = new PeppolEnvironmentSelector(
        peppolService,
        () -> this.invoiceDocumentType,
        () -> this.invoiceProcess);
    private final PeppolDetailsView peppolDetailsView = new PeppolDetailsView(
        peppolService,
        () -> this.invoiceDocumentType,
        () -> this.invoiceProcess,
        this::preserveScrollPositionAfterToggle);
    private final InvoiceOverview invoiceOverview = new InvoiceOverview(this::lookUpParty, this::prefillDirectorySearch);
    private final ParticipantLookupScreen participantLookupScreen = new ParticipantLookupScreen(
        peppolService,
        peppolLookupRunner,
        peppolDirectoryRunner,
        peppolEnvironmentSelector,
        peppolDetailsView,
        stopping::get,
        this::reportPeppolOutcome);
    private PdfPageStack pdfStack;
    private Label pageLabel;
    private String validationStatusMessage;
    private final Label statusLabel = new Label("Open an invoice to start.");
    private final HBox statusMessage = new HBox();
    private final Label stateLabel = new Label("Idle");
    private final Label busyLabel = new Label("Processing...");
    private final VBox busyPanel = new VBox(12);
    private final StackPane busyOverlay = new StackPane() {
        @Override
        protected void layoutChildren() {
            super.layoutChildren();
            if (getStyleClass().contains("validation-running") && getParent() == documentSlot
                && documentHolder != null && !lookupCoversDrawer()) {
                // The overlay catches input over the whole slot. Center Cancel over the document,
                // or place it below the header when the findings occupy most of the slot.
                Bounds document = sceneToLocal(documentHolder.localToScene(documentHolder.getLayoutBounds()));
                double height = busyPanel.getHeight();
                double y = document.getHeight() >= height
                    ? document.getCenterY() - height / 2 : getHeight() - height;
                busyPanel.relocate(busyPanel.getLayoutX(), snapPositionY(Math.max(0, y)));
            }
        }
    };
    private final BusyScrim busyScrim = new BusyScrim(busyOverlay);
    /** What the running work starts when it has ended well; see {@link #followWork}. */
    private Runnable followUp;
    private StackPane appRoot;
    private CommandPalette commandPalette;
    private final Button busyCancelButton = new Button("Cancel");
    private final Button openButton = new Button("Open invoice");
    private final Button saveButton = new Button("Save changes");
    private final Button saveAsButton = new Button("Save as");
    private final SplitMenuButton validateSplit = new SplitMenuButton();
    /**
     * The version of the detected rule set the user chose in the drawer, run instead of the newest
     * by the next Auto validations of this document; empty for the newest. A new document or
     * another rule set clears it.
     */
    private String chosenRuleSetVersion = "";
    /**
     * One document's validation while another document of the row is selected: what the drawer showed,
     * when it ran and the rule-set version chosen for it. Each document has its own; none is shared.
     */
    private record DocumentValidation(ValidationScreen.Snapshot snapshot, java.time.LocalTime time, String ruleSetVersion) {
        static final DocumentValidation NONE = new DocumentValidation(ValidationScreen.Snapshot.NOT_RUN, null, "");

        DocumentValidation outdated(String reason) {
            return new DocumentValidation(snapshot.outdated(reason), time, ruleSetVersion);
        }
    }
    /** The opened invoice's validation, kept while an output is selected. */
    private DocumentValidation sourceValidation = DocumentValidation.NONE;
    private final ObjectProperty<ValidationProfile> validationProfile =
        new SimpleObjectProperty<>(ValidationProfile.DEFAULT);
    private RadioMenuItem defaultRuleSetItem;
    private RadioMenuItem franceCtcRuleSetItem;
    /** As wide as Validate beside it, whose text changes with the rule set. */
    private final MenuButton convertMenu = new MenuButton("Convert") {
        @Override
        protected double computePrefWidth(double height) {
            return Math.max(super.computePrefWidth(height), validateSplit.prefWidth(height));
        }
    };
    private final MenuItem ublToCiiItem = new MenuItem("UBL to CII");
    private final MenuItem ciiToUblItem = new MenuItem("CII to UBL");
    private final MenuItem toFacturxItem = new MenuItem("To Factur-X / ZUGFeRD PDF");
    private final MenuItem toXRechnungPdfItem = new MenuItem("To ZUGFeRD XRECHNUNG PDF");
    private final Button repairPdfButton = new Button("Repair PDF container");
    private final Button visualizeEmptyStateButton = new Button("Render the invoice from its XML");
    private final Button validationEmptyStateButton = new Button("Validate your invoice");
    private final Button previousPageButton = iconButton(DesktopUi.PREVIOUS_ICON, "Previous page");
    private final Button nextPageButton = iconButton(DesktopUi.NEXT_ICON, "Next page");
    private final Button zoomOutButton = iconButton(DesktopUi.MINUS_ICON, "Zoom out");
    private final Label pdfZoomLabel = zoomStatusLabel();
    private final Button zoomInButton = iconButton(DesktopUi.PLUS_ICON, "Zoom in");
    private PdfPageStack visualizationStack;
    private Label visualizationPageLabel;
    private final Button previousVisualizationPageButton = iconButton(DesktopUi.PREVIOUS_ICON, "Previous page");
    private final Button nextVisualizationPageButton = iconButton(DesktopUi.NEXT_ICON, "Next page");
    private final Button visualizationZoomOutButton = iconButton(DesktopUi.MINUS_ICON, "Zoom out");
    private final Label visualizationZoomLabel = zoomStatusLabel();
    private final Button visualizationZoomInButton = iconButton(DesktopUi.PLUS_ICON, "Zoom in");
    private final Button saveVisualizationButton = new Button("Save PDF as");
    private final ValidationScreen validationScreen = new ValidationScreen(
        validationEmptyStateButton,
        repairPdfButton,
        this::validateEditedXml,
        this::repairPdfContainer,
        this::status);

    private Stage stage;
    /** The Document card's three tabs: the Factur-X PDF as it is, the XML, and the invoice rendered from it. */
    private enum DocumentMode { PDF, XML, RENDERED }

    // The selected document: null is the opened invoice, otherwise one of its generated outputs.
    private GeneratedXmlTabState selectedOutput;
    private DocumentMode documentMode = DocumentMode.PDF;
    // The opened invoice's own view, kept while an output is selected.
    private DocumentMode sourceDocumentMode = DocumentMode.PDF;
    private final VisualizationSlot sourceVisualization = new VisualizationSlot();
    private boolean invoicePageBuilt;
    private StackPane pageHolder;
    private StackPane documentHolder;
    private Node pdfNode;
    private VBox xmlNode;
    private Node visualizationNode;
    // The Document card, and the slot it shares with the lookup panel while that is open beside the Overview.
    private StackPane documentSlot;
    private VBox documentCard;
    private StackPane workAreaMain;
    private HBox documentSwitch;
    private ToggleButton pdfModeButton;
    private ToggleButton xmlModeButton;
    private FoldingToolbar documentHeader;
    /** The last Peppol lookup outcome shown in the status bar, and the message it replaced. */
    private String lookupStatusMessage;
    /**
     * The text of the shown search whose filters changed while it ran: searched again with them once
     * it ends, unless an explicit search replaces it first. Null when nothing waits.
     */
    private String directoryFiltersPending;
    /**
     * True from a party's "Search Directory", which puts its name in the field, until the user presses
     * Enter or Search: no filter change sends that name, even when it equals the shown search's text.
     */
    private boolean directoryPrefillUnsent;
    private String statusBeforeLookup;
    private PagingControls pdfPaging;
    private PagingControls visualizationPaging;
    private ToggleButton renderedModeButton;
    // The document row: file name, format badge, Saved or Unsaved, the outputs as tabs, Convert and Validate.
    private TwoEndsToolbar documentRow;
    private ToggleButton sourceTabButton;
    private HBox sourceTabBox;
    private HBox documentTabs;
    private final Label profileBadge = new Label();
    private boolean syncingModes;
    private final Button renderAgainButton = new Button("Render again");
    private ValidationDrawer validationDrawer;
    private FindingCardOverlay findingOverlay;
    private ValidationIssue shownFinding;
    private XmlGutterMarks xmlGutter;
    private long gutterGeneration;
    private java.time.LocalTime lastValidationTime;
    private FacturxDocument currentDocument;
    private InvoiceSummary currentSummary = InvoiceSummary.empty();
    private PDDocument currentPdf;
    /**
     * The generated visualization. Its bytes stay for Save visualization; the
     * parsed document and page image exist only while its tab is shown.
     */
    private byte[] visualizationPdfBytes;
    private final BooleanProperty visualizationAvailable = new SimpleBooleanProperty();
    private PDDocument visualizationPdf;
    private final List<GeneratedXmlTabState> generatedXmlTabs = new ArrayList<>();
    // The invoice's Peppol electronic addresses, document type and process, as read from its XML.
    private List<PeppolEndpointCandidate> invoiceEndpoints = List.of();
    private List<InvoicePartyDetails> invoiceParties = List.of();
    private String invoiceDocumentType = "";
    private String invoiceProcess = "";
    private int currentPage;
    private int pageCount;
    private int visualizationCurrentPage;
    /** Where in the pages the user was when their tab was left; null shows the current page from its top. */
    private PdfPageStack.Position pdfPosition;
    private PdfPageStack.Position visualizationPosition;
    private int visualizationPageCount;
    private double zoom = 1.0;
    private final DoubleProperty xmlEditorZoom =
        new SimpleDoubleProperty(XmlEditorZoomControls.DEFAULT_ZOOM);
    private double visualizationZoom = 1.0;
    private String automaticProfileNote = "";
    private double appZoom = 1.0;
    private Scene scene;
    private TopBar topBar;
    private final ObjectProperty<DesktopTheme> theme = new SimpleObjectProperty<>(DesktopTheme.LIGHT);
    private final BooleanProperty fallingSnow = new SimpleBooleanProperty(true);
    private StackPane workArea;
    private SplitPane workAreaSplit;
    private Node invoiceView;
    private Node startScreen;
    private Button startOpenButton;
    private LookupPage lookupPage;
    private Node lookupPageNode;
    /** Holds the lookup card in the work-area split, with the canvas gutter around it like the invoice cards. */
    private StackPane lookupColumn;
    private boolean lookupOpen;
    private AboutPage aboutPage;
    private CodeListsPage codeListsPage;
    private TestInvoicePage testInvoicePage;
    // The page shown in place of the work area (About or Peppol code lists), or null.
    private Region openPage;
    private Node aboutReturnFocus;
    /** The status line before the first page opened, and the page's own text that replaced it. */
    private StatusLine statusBeforePage;
    private String pageStatusText;

    private record StatusLine(String text, List<String> styles, List<Node> parts, String accessibleText) {
    }
    // The lookup panel's share of the work area while it is open; kept across close and reopen.
    private double lookupDividerPosition = 0.5;
    /** The divider beside the panel as the third column: the panel takes 30%. */
    private double threeColumnDividerPosition = 0.6875;
    private boolean lookupSplitThreeColumns;
    private Node lookupReturnFocus;
    private final BooleanProperty closeInvoiceDisabled = new SimpleBooleanProperty(true);
    private final BooleanProperty anonymizeDisabled = new SimpleBooleanProperty(true);
    private Task<?> currentTask;
    private boolean busyCancellable;
    private boolean cancelRequested;
    private boolean loadingXml;
    private boolean busy;
    /**
     * {@link #busy} for bindings: the File menu's Open, Save changes and Save as stay enabled
     * while work runs, so their Ctrl+O, Ctrl+S and Ctrl+Shift+S accelerators, which the menu
     * bar installs over the window's own, reach {@link #fireIfEnabled} and say why nothing
     * happens instead of doing nothing.
     */
    private final BooleanProperty busyState = new SimpleBooleanProperty(false);
    private Runnable afterWork;
    private Node focusBeforeBusy;
    private Node statusReturnFocus;
    private boolean pdfRendering;
    private boolean visualizationRendering;
    private long pdfRenderGeneration;
    private long visualizationRenderGeneration;
    private boolean currentXmlCdar;
    private boolean currentXmlCii;
    private boolean currentXmlUbl;
    private final XmlSyntaxHighlighter.Edits xmlEdits = new XmlSyntaxHighlighter.Edits();
    private long xmlEditorRevision;
    private ScheduledFuture<?> pendingXmlEditorRefresh;
    private Image appIcon;
    private final PauseTransition prepareNext = new PauseTransition(Duration.millis(90));
    private final PauseTransition prepareLookup = new PauseTransition(Duration.millis(600));
    private final PauseTransition prepareXmlRows = new PauseTransition(Duration.millis(65));
    private final PauseTransition releaseHiddenPdf = new PauseTransition(Duration.seconds(1.5));
    private final AtomicBoolean serviceInitializationStarted = new AtomicBoolean();
    private final AtomicReference<Runnable> pendingServiceAction = new AtomicReference<>();

    private static void rememberChoice(BooleanProperty choice, String key) {
        choice.addListener((observable, previous, selected) -> {
            try {
                USER_PREFERENCES.putBoolean(key, selected);
            } catch (SecurityException ignored) {
                // The choice still applies for this session.
            }
        });
    }

    @Override
    public void start(Stage primaryStage) {
        stage = primaryStage;
        boolean combinedHeader = Platform.isSupported(ConditionalFeature.EXTENDED_WINDOW);
        if (combinedHeader) {
            stage.initStyle(StageStyle.EXTENDED);
        }
        appIcon = loadImage(APP_ICON_RESOURCE);
        try {
            theme.set(DesktopTheme.read(USER_PREFERENCES));
            fallingSnow.set(USER_PREFERENCES.getBoolean(FALLING_SNOW_KEY, true));
        } catch (SecurityException ignored) {
            // Light is the default when preferences are unavailable.
        }
        XmlEditorZoomControls.remember(xmlEditorZoom, USER_PREFERENCES);
        ChristmasDecor.SNOW_WANTED.bind(fallingSnow);
        rememberChoice(fallingSnow, FALLING_SNOW_KEY);
        theme.addListener((observable, previous, selected) -> {
            try {
                selected.save(USER_PREFERENCES);
            } catch (SecurityException ignored) {
                // The choice still applies for this session.
            }
        });

        BorderPane appLayout = new BorderPane();
        Node appTopBar = topBar();
        // Christmas hangs a string of lights along the top of the status bar.
        Region lights = ChristmasDecor.statusLights();
        lights.setMaxWidth(Double.MAX_VALUE);
        StackPane.setAlignment(lights, Pos.TOP_LEFT);
        Node appStatusBar = new StackPane(statusBar(), lights);
        appLayout.setTop(combinedHeader ? topBar.windowHeader(stage) : appTopBar);
        appLayout.setCenter(workArea());
        appLayout.setBottom(appStatusBar);
        appLayout.getStyleClass().add("app-shell");

        commandPalette = new CommandPalette(
            new PaletteSearch(paletteCommands(), CodeListCatalog::load, this::showCode, text -> {
                closeAbout();
                submitLookup(text);
            }),
            () -> currentDocument == null ? startOpenButton : sourceTabButton);
        StackPane root = new StackPane(appLayout, commandPalette.node(), busyOverlay());
        root.getStyleClass().add("app-root");
        appRoot = root;
        // The scrim blocks the mouse; this keeps Tab from walking the controls
        // under it.
        root.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (CommandPalette.SHORTCUT.match(event)) {
                event.consume();
                toggleCommandPalette();
                return;
            }
            // The open palette handles its own keys.
            if (commandPalette.isOpen()) {
                return;
            }
            // On the code lists page, Ctrl+Tab moves between the lists and Ctrl+F goes to the list's
            // search: they used to switch the invoice's tabs or open its find bar behind the page.
            if (codeListsPage != null && openPage == codeListsPage.node() && !busy) {
                if (NEXT_TAB_SHORTCUT.match(event) || PREVIOUS_TAB_SHORTCUT.match(event)) {
                    event.consume();
                    codeListsPage.selectAdjacentList(NEXT_TAB_SHORTCUT.match(event) ? 1 : -1);
                    return;
                }
                if (FIND_SHORTCUT.match(event)) {
                    event.consume();
                    codeListsPage.focusSearch();
                    return;
                }
            }
            // Text controls (read-only values included) take Ctrl+Tab as "move
            // to the next control" before a scene accelerator could see it.
            if (NEXT_TAB_SHORTCUT.match(event) || PREVIOUS_TAB_SHORTCUT.match(event)) {
                event.consume();
                selectAdjacentTab(NEXT_TAB_SHORTCUT.match(event) ? 1 : -1);
                return;
            }
            if (busy && event.getCode() == KeyCode.TAB && !event.isShortcutDown()) {
                event.consume();
                if (busyCancelButton.isVisible()) {
                    busyCancelButton.requestFocus();
                }
                return;
            }
            // Esc closes About or the code lists, unless a running operation owns it (the progress
            // scrim's Cancel); in the code lists it first clears a search that has text.
            if (openPage != null && !busy && event.getCode() == KeyCode.ESCAPE && !event.isShortcutDown()) {
                event.consume();
                if (codeListsPage != null && openPage == codeListsPage.node() && codeListsPage.clearSearchOnEscape()) {
                    return;
                }
                closeAbout();
                return;
            }
            // Esc closes the lookup panel from anywhere on it, its identifier field included, from the
            // top bar's search field, and from the Overview card, where a party's "Peppol lookup" button leaves the focus.
            if (lookupOpen && !busy && event.getCode() == KeyCode.ESCAPE && !event.isShortcutDown()
                && (isInside(scene.getFocusOwner(), lookupPageNode)
                    || scene.getFocusOwner() == topBar.lookupField()
                    || isInside(scene.getFocusOwner(), invoiceOverview.node()))) {
                event.consume();
                closeLookupPage();
            }
        });

        Rectangle2D bounds = Screen.getPrimary().getVisualBounds();
        double width = initialWidth(bounds);
        double height = initialHeight(bounds);
        scene = new Scene(root, width, height);
        if (combinedHeader) {
            topBar.matchCaptionColor(scene);
        }
        var stylesheet = FacturxDesktopApp.class.getResource("peppol-utils.css");
        if (stylesheet != null) {
            scene.getStylesheets().add(stylesheet.toExternalForm());
        }
        HighContrastMode.install(scene, root, theme);
        FocusRing.install(scene);
        WheelGlide.install(scene);
        WheelGlide.installOnPopups();
        if (heapRelease.enabled()) {
            watchActivity();
        }
        TooltipPlacement.install();
        scene.widthProperty().addListener((observable, oldWidth, newWidth) -> updateTopBarLayout());
        if (appIcon != null) {
            primaryStage.getIcons().add(appIcon);
        }
        updateStageTitle();
        primaryStage.setScene(scene);
        installShortcuts(scene);
        setAppZoom(storedAppZoom(), false);
        updateColumnLayout();
        primaryStage.setMinHeight(Math.min(MIN_WINDOW_HEIGHT, bounds.getHeight()));
        primaryStage.setX(bounds.getMinX() + Math.max(0, (bounds.getWidth() - width) / 2));
        primaryStage.setY(bounds.getMinY() + Math.max(0, (bounds.getHeight() - height) / 2));
        primaryStage.setOnCloseRequest(event -> {
            if (busy && !confirmCloseWhileBusy()) {
                event.consume();
                return;
            }
            if (!confirmDiscardUnsavedDocuments("Closing " + APP_NAME)) {
                event.consume();
            }
        });
        primaryStage.show();
        WindowsWindowFrame.install(primaryStage);
        whenShown.run();
        new AnimationTimer() {
            @Override
            public void handle(long now) {
                stop();
                System.out.println("PEPPOL_UTILS_UI_READY");
            }
        }.start();
        Platform.runLater(root::requestFocus);
        keepStageInsideScreen();
        refreshCommandState();
        prepareLookup.setOnFinished(event -> prepareLookupPage());
        prepareLookup.play();
        scheduleServiceInitialization();
        openInvoiceFromCommandLine();
    }

    /** Tells the heap release what the user does in the window, its dialogs and its menus. */
    private void watchActivity() {
        EventHandler<InputEvent> input = event -> heapRelease.userActive();
        ChangeListener<Boolean> focus = (observable, was, now) -> heapRelease.windowChanged();
        ObservableList<javafx.stage.Window> windows = javafx.stage.Window.getWindows();
        Consumer<javafx.stage.Window> watch = window -> {
            window.addEventFilter(InputEvent.ANY, input);
            window.focusedProperty().addListener(focus);
        };
        windows.forEach(watch);
        windows.addListener((ListChangeListener<javafx.stage.Window>) change -> {
            while (change.next()) {
                change.getRemoved().forEach(window -> {
                    window.removeEventFilter(InputEvent.ANY, input);
                    window.focusedProperty().removeListener(focus);
                });
                change.getAddedSubList().forEach(watch);
            }
        });
    }

    /** Whether the window or one of its dialogs has the user's attention. */
    private static boolean inForeground() {
        return javafx.stage.Window.getWindows().stream().anyMatch(javafx.stage.Window::isFocused);
    }

    private void installShortcuts(Scene target) {
        // A shortcut that works on the invoice leaves About first, so the invoice is in view.
        target.getAccelerators().put(OPEN_SHORTCUT, leavingAbout(() -> fireIfEnabled(openButton)));
        target.getAccelerators().put(NEW_TEST_INVOICE_SHORTCUT, this::showTestInvoicePage);
        target.getAccelerators().put(SAVE_SHORTCUT, leavingAbout(() -> fireIfEnabled(saveButton)));
        target.getAccelerators().put(TopBar.SAVE_AS_SHORTCUT, leavingAbout(() -> fireIfEnabled(saveAsButton)));
        target.getAccelerators().put(TopBar.LOOKUP_SHORTCUT, leavingAbout(this::toggleLookupPage));
        target.getAccelerators().put(VALIDATE_SHORTCUT, leavingAbout(this::validateFromShortcut));
        target.getAccelerators().put(VALIDATE_ALTERNATE_SHORTCUT, leavingAbout(this::validateFromShortcut));
        target.getAccelerators().put(NEXT_TAB_SHORTCUT, leavingAbout(() -> selectAdjacentTab(1)));
        target.getAccelerators().put(PREVIOUS_TAB_SHORTCUT, leavingAbout(() -> selectAdjacentTab(-1)));
        target.getAccelerators().put(CLOSE_TAB_SHORTCUT, leavingAbout(this::closeSelectedTab));
        target.getAccelerators().put(FIND_SHORTCUT, leavingAbout(() -> showFindBarOfSelectedTab(false)));
        target.getAccelerators().put(REPLACE_SHORTCUT, leavingAbout(() -> showFindBarOfSelectedTab(true)));
        for (KeyCode zoomIn : List.of(KeyCode.EQUALS, KeyCode.PLUS, KeyCode.ADD)) {
            target.getAccelerators().put(new KeyCodeCombination(zoomIn, KeyCombination.SHORTCUT_DOWN),
                () -> setAppZoom(appZoom + APP_ZOOM_STEP, true));
        }
        for (KeyCode zoomOut : List.of(KeyCode.MINUS, KeyCode.SUBTRACT)) {
            target.getAccelerators().put(new KeyCodeCombination(zoomOut, KeyCombination.SHORTCUT_DOWN),
                () -> setAppZoom(appZoom - APP_ZOOM_STEP, true));
        }
        for (KeyCode reset : List.of(KeyCode.DIGIT0, KeyCode.NUMPAD0)) {
            target.getAccelerators().put(new KeyCodeCombination(reset, KeyCombination.SHORTCUT_DOWN),
                () -> setAppZoom(1.0, true));
        }
    }

    private void toggleCommandPalette() {
        if (!refusedWhileBusy()) {
            commandPalette.toggle();
        }
    }

    /**
     * Every command of the palette, in the menus' order. Each runs the same guarded action as its button or
     * menu item, and says in words why it cannot run now.
     */
    private List<PaletteSearch.Command> paletteCommands() {
        List<PaletteSearch.Command> commands = new ArrayList<>();
        Supplier<String> always = () -> null;
        Supplier<String> invoice = this::invoiceCommandReason;
        addCommand(commands, "Open invoice", "file factur-x pdf xml", OPEN_SHORTCUT,
            () -> serviceInitializationFailure == null ? null : "The invoice engine is unavailable",
            leavingAbout(() -> fireIfEnabled(openButton)));
        addCommand(commands, "New test invoice (beta)", "file create generate sample credit note xrechnung zugferd factur-x peppol",
            NEW_TEST_INVOICE_SHORTCUT, always, this::showTestInvoicePage);
        addCommand(commands, "Save changes", "file write", SAVE_SHORTCUT,
            () -> firstReason(invoiceCommandReason(), saveButton.isDisabled(), "There are no unsaved changes"),
            leavingAbout(() -> fireIfEnabled(saveButton)));
        addCommand(commands, "Save as", "file write copy", TopBar.SAVE_AS_SHORTCUT, invoice,
            leavingAbout(() -> fireIfEnabled(saveAsButton)));
        addCommand(commands, "Close invoice", "file", null,
            () -> currentDocument == null ? NO_INVOICE : null, leavingAbout(this::closeInvoice));
        addCommand(commands, "Close result tab", "converted output", CLOSE_TAB_SHORTCUT,
            () -> selectedOutput == null ? "No result tab is selected" : null, leavingAbout(this::closeSelectedTab));
        for (ValidationProfile profile : List.of(ValidationProfile.DEFAULT, ValidationProfile.FRANCE_CTC)) {
            boolean auto = profile == ValidationProfile.DEFAULT;
            String title = "Validate · " + ValidationUiPresentation.displayLabel(profile);
            // F5 runs the rule set chosen last, so it stands beside that one.
            commands.add(new PaletteSearch.Command(title, title, "check rules errors en16931 peppol bis",
                () -> selectedValidationProfile() == profile ? VALIDATE_SHORTCUT.getDisplayText() : "",
                () -> firstReason(invoiceCommandReason(), auto && currentXmlCdar,
                    "A CDAR message has only France CTC rules"),
                leavingAbout(() -> validateWith(profile))));
        }
        addCommand(commands, "Rule set", "choose validation version", null,
            () -> firstReason(invoiceCommandReason(), !validationScreen.versionListShown(),
                "Validate an invoice with several rule versions available"),
            leavingAbout(() -> {
                if (lookupCoversDrawer()) {
                    closeLookupPage(true);
                }
                validationDrawer.expand();
                Platform.runLater(validationScreen::openRulePicker);
            }));
        addCommand(commands, "Convert UBL to CII", "", null, () -> conversionReason(ublToCiiItem),
            leavingAbout(this::convertUblToCii));
        addCommand(commands, "Convert CII to UBL", "", null, () -> conversionReason(ciiToUblItem),
            leavingAbout(this::convertCiiToUbl));
        addCommand(commands, "Convert to Factur-X / ZUGFeRD PDF", "cii ubl hybrid france germany", null,
            () -> conversionReason(toFacturxItem), leavingAbout(() -> convertToPdf(false)));
        addCommand(commands, "Convert to ZUGFeRD XRECHNUNG PDF", "cii ubl hybrid germany public leitweg", null,
            () -> conversionReason(toXRechnungPdfItem), leavingAbout(() -> convertToPdf(true)));
        addCommand(commands, "Show the original PDF", "view tab page", null,
            () -> firstReason(invoiceCommandReason(), selectedOutput != null || !currentDocumentHasPdf(),
                "Only a Factur-X file has one"),
            leavingAbout(() -> showDocumentTab(DocumentMode.PDF)));
        addCommand(commands, "Show the XML", "view tab editor source", null, invoice,
            leavingAbout(() -> showDocumentTab(DocumentMode.XML)));
        addCommand(commands, "Visualize from XML", "view tab render preview pdf", null,
            () -> firstReason(invoiceCommandReason(), selectedOutput == null && currentXmlCdar,
                "Not available for a CDAR message"),
            leavingAbout(() -> showDocumentTab(DocumentMode.RENDERED)));
        addCommand(commands, "Next tab", "switch", NEXT_TAB_SHORTCUT, invoice, leavingAbout(() -> selectAdjacentTab(1)));
        addCommand(commands, "Find in XML", "search", FIND_SHORTCUT, invoice,
            leavingAbout(() -> showFindBarOfSelectedTab(false)));
        addCommand(commands, "Replace in XML", "search", REPLACE_SHORTCUT, invoice,
            leavingAbout(() -> showFindBarOfSelectedTab(true)));
        addCommand(commands, "Collapse element", "xml fold close", XmlFolding.COLLAPSE, invoice,
            leavingAbout(() -> foldSelectedXml(XmlFolding::collapseAtCaret)));
        addCommand(commands, "Expand element", "xml unfold open", XmlFolding.EXPAND, invoice,
            leavingAbout(() -> foldSelectedXml(XmlFolding::expandAtCaret)));
        addCommand(commands, "Collapse all elements", "xml fold close", null, invoice,
            leavingAbout(() -> foldSelectedXml(XmlFolding::collapseAll)));
        addCommand(commands, "Expand all elements", "xml unfold open", null, invoice,
            leavingAbout(() -> foldSelectedXml(XmlFolding::expandAll)));
        addCommand(commands, "Pretty print XML", "format indent beautify", null, invoice,
            leavingAbout(this::prettyPrintSelected));
        addCommand(commands, "Copy XML", "clipboard", null, invoice, () -> {
            copyToClipboard(new String(selectedXmlBytes(), StandardCharsets.UTF_8));
            status("XML copied to the clipboard.");
        });
        addCommand(commands, "Peppol lookup", "open panel search participant directory smp", TopBar.LOOKUP_SHORTCUT, always,
            leavingAbout(this::showLookupPage));
        addCommand(commands, "Peppol lookup: selected XML text", "search participant directory smp selection schemeid",
            null, () -> firstReason(invoiceCommandReason(), selectedXmlLookupText() == null,
                "Select an identifier or a name in the XML first"),
            () -> lookUpXmlText(selectedXmlLookupText()));
        for (PeppolParty party : PeppolParty.values()) {
            addCommand(commands, "Peppol lookup: " + party.label(), "participant smp endpoint", null,
                () -> partyLookupReason(party), leavingAbout(() -> lookUpParty(invoiceEndpoint(party))));
        }
        addCommand(commands, "Peppol code lists", "document types schemes processes", null, always,
            this::showCodeLists);
        addCommand(commands, "Save anonymized copy", "redact privacy share", null,
            () -> firstReason(invoiceCommandReason(), anonymizeDisabled.get(), "Available for a CII or UBL invoice"),
            leavingAbout(this::saveAnonymizedCopy));
        addThemeCommands(commands, theme);
        addCommand(commands, "Zoom in", "larger interface text size",
            new KeyCodeCombination(KeyCode.EQUALS, KeyCombination.SHORTCUT_DOWN), always,
            () -> setAppZoom(appZoom + APP_ZOOM_STEP, true));
        addCommand(commands, "Zoom out", "smaller interface text size",
            new KeyCodeCombination(KeyCode.MINUS, KeyCombination.SHORTCUT_DOWN), always,
            () -> setAppZoom(appZoom - APP_ZOOM_STEP, true));
        addCommand(commands, "Reset zoom", "normal interface text size 100",
            new KeyCodeCombination(KeyCode.DIGIT0, KeyCombination.SHORTCUT_DOWN), always, () -> setAppZoom(1.0, true));
        addCommand(commands, "Check for updates", "new version release download store", null, always,
            this::checkForUpdates);
        addCommand(commands, "About Fakt-utils", "version license libraries", null, always, this::showAbout);
        addCommand(commands, "Exit", "quit close", null, always, this::exitApplication);
        return commands;
    }

    private static void addCommand(List<PaletteSearch.Command> commands, String title, String keywords,
        KeyCombination shortcut, Supplier<String> unavailable, Runnable run) {
        String keys = shortcut == null ? "" : shortcut.getDisplayText();
        commands.add(new PaletteSearch.Command(title, title, keywords, () -> keys, unavailable, run));
    }

    static void addThemeCommands(List<PaletteSearch.Command> commands, ObjectProperty<DesktopTheme> theme) {
        for (DesktopTheme choice : DesktopTheme.values()) {
            addCommand(commands, "Theme: " + choice.label, "appearance colour color mode", null,
                () -> HighContrastMode.active().get() ? "High Contrast is on in Windows"
                    : theme.get() == choice ? "In use" : null,
                () -> theme.set(choice));
        }
    }

    /** {@code reason} if there is one, else {@code otherwise} when {@code blocked}, else null: the command can run. */
    private static String firstReason(String reason, boolean blocked, String otherwise) {
        return reason != null ? reason : blocked ? otherwise : null;
    }

    private String engineReason() {
        return serviceReady.get() && service != null ? null : "The invoice engine is still starting";
    }

    private String invoiceCommandReason() {
        return currentDocument == null ? NO_INVOICE : engineReason();
    }

    private boolean currentDocumentHasPdf() {
        return currentDocument != null && currentDocument.hasPdfView();
    }

    /** The Convert menu's own reason, as a sentence of its own. */
    private String conversionReason(MenuItem item) {
        String reason = invoiceCommandReason();
        if (reason == null && item.getUserData() instanceof String note) {
            reason = Character.toUpperCase(note.charAt(0)) + note.substring(1);
        }
        return reason;
    }

    private PeppolEndpointCandidate invoiceEndpoint(PeppolParty party) {
        return invoiceEndpoints.stream().filter(endpoint -> endpoint.party() == party).findFirst().orElse(null);
    }

    private String partyLookupReason(PeppolParty party) {
        PeppolEndpointCandidate endpoint = invoiceEndpoint(party);
        return firstReason(currentDocument == null ? NO_INVOICE : null, endpoint == null || !endpoint.eligible(),
            "The invoice has no Peppol ID for the " + party.label());
    }

    private void validateWith(ValidationProfile profile) {
        if (!refusedWhileBusy() && !validateSplit.isDisabled()) {
            validationProfile.set(profile);
            validateEditedXml();
        }
    }

    /** One of the Document card's tabs, out from under a lookup panel that has taken the card's place. */
    private void showDocumentTab(DocumentMode mode) {
        materializeInvoicePage();
        if (lookupOpen && lookupInInvoiceCard()) {
            closeLookupPage();
        }
        setDocumentMode(mode);
    }

    private void foldSelectedXml(Consumer<XmlFolding> action) {
        if (refusedWhileBusy() || currentDocument == null) {
            return;
        }
        showDocumentTab(DocumentMode.XML);
        AccessibleCodeArea editor = selectedOutput == null ? xmlEditor : selectedOutput.editor;
        action.accept(XmlFolding.of(editor));
        editor.requestFocus();
    }

    private void prettyPrintSelected() {
        if (refusedWhileBusy() || currentDocument == null) {
            return;
        }
        showDocumentTab(DocumentMode.XML);
        if (selectedOutput == null) {
            formatXml();
        } else {
            formatGeneratedXml(selectedOutput);
        }
    }

    /** A code found in the palette: its list on the code lists page, with its row selected. */
    private void showCode(String listId, String code) {
        if (openCodeLists()) {
            // A just-added page cannot take the focus yet.
            Platform.runLater(() -> codeListsPage.show(listId, code));
        }
    }

    private void validateFromShortcut() {
        if (!refusedWhileBusy() && !validateSplit.isDisabled()) {
            validateEditedXml();
        }
    }

    /** A shortcut's command: refused with the reason while other work runs, else run when enabled. */
    private void fireIfEnabled(Button button) {
        if (!refusedWhileBusy() && !button.isDisabled()) {
            button.fire();
        }
    }

    /** One stop of Ctrl+Tab: a document in the row, and one of the tabs of its Document card. */
    private record DocumentStop(GeneratedXmlTabState document, DocumentMode mode) {
    }

    /** Ctrl+Tab and Ctrl+Shift+Tab walk every document and every Document card tab, as the old tab strip did. */
    private void selectAdjacentTab(int delta) {
        if (busy || currentDocument == null || documentHolder == null) {
            return;
        }
        List<DocumentStop> stops = new ArrayList<>();
        List<GeneratedXmlTabState> documents = new ArrayList<>();
        documents.add(null);
        documents.addAll(generatedXmlTabs);
        boolean engineReady = serviceReady.get() && service != null;
        for (GeneratedXmlTabState document : documents) {
            if (document == null && currentDocument.hasPdfView()) {
                stops.add(new DocumentStop(null, DocumentMode.PDF));
            }
            stops.add(new DocumentStop(document, DocumentMode.XML));
            if (engineReady && (document != null || !currentXmlCdar)) {
                stops.add(new DocumentStop(document, DocumentMode.RENDERED));
            }
        }
        int selected = stops.indexOf(new DocumentStop(selectedOutput, documentMode));
        DocumentStop next = stops.get(Math.floorMod(Math.max(0, selected) + delta, stops.size()));
        selectDocument(next.document());
        setDocumentMode(next.mode());
    }

    /**
     * Ctrl+F (Ctrl+H with the Replace row) from outside an XML pane (the document row or the top bar) opens the
     * find bar of the selected XML.
     */
    private void showFindBarOfSelectedTab(boolean withReplace) {
        if (busy || currentDocument == null || documentHolder == null) {
            return;
        }
        setDocumentMode(DocumentMode.XML);
        if (selectedOutput == null) {
            if (xmlFindBar != null) {
                showFindBar(xmlFindBar, withReplace);
            }
        } else {
            showFindBar(selectedOutput.findBar, withReplace);
        }
    }

    private void watchFindSpace(XmlFindBar find, AccessibleCodeArea editor) {
        Region bar = find.node();
        Runnable makeRoom = () -> {
            if (bar.isVisible() && editor == (selectedOutput == null ? xmlEditor : selectedOutput.editor)
                && editor.getScene() != null && documentMode == DocumentMode.XML && validationDrawer != null
                && validationDrawer.isExpanded() && editor.getHeight() < bar.getHeight() + 60 * appZoom) {
                validationDrawer.collapse();
            }
        };
        bar.visibleProperty().addListener((obs, was, shown) -> {
            if (shown) {
                Platform.runLater(makeRoom);
            }
        });
        bar.heightProperty().addListener(obs -> {
            if (bar.isVisible()) {
                Platform.runLater(makeRoom);
            }
        });
        editor.heightProperty().addListener(obs -> {
            if (bar.isVisible()) {
                Platform.runLater(makeRoom);
            }
        });
    }

    private static void showFindBar(XmlFindBar bar, boolean withReplace) {
        if (withReplace) {
            bar.showReplace();
        } else {
            bar.show();
        }
    }

    /** Ctrl+W closes the selected generated or converted output; the opened invoice stays. */
    private void closeSelectedTab() {
        if (busy || selectedOutput == null) {
            return;
        }
        requestOutputClose(selectedOutput);
    }

    /**
     * Closes an output as its tab's close button does: unsaved generated XML asks first, and
     * the selection then moves to the neighbouring document instead of staying on a node that is gone.
     */
    private void requestOutputClose(GeneratedXmlTabState state) {
        if (!generatedXmlTabs.contains(state) || !confirmDiscardGeneratedXml(state)) {
            return;
        }
        state.highlightPause.stop();
        state.highlighting.cancel();
        int index = generatedXmlTabs.indexOf(state);
        generatedXmlTabs.remove(state);
        documentTabs.getChildren().remove(state.tabBox);
        if (selectedOutput == state) {
            selectDocument(index > 0 ? generatedXmlTabs.get(index - 1) : null);
        }
        syncDocumentTabs();
        sourceTabButton.requestFocus();
    }

    private double storedAppZoom() {
        try {
            return USER_PREFERENCES.getDouble(APP_ZOOM_KEY, 1.0);
        } catch (SecurityException ignored) {
            return 1.0;
        }
    }

    /**
     * Scales the whole interface by changing the root font size; every CSS
     * text size is relative to it. The top bar's collapse breakpoint is in
     * pixels, so it follows the same factor (see {@link #updateTopBarLayout()}).
     */
    private void setAppZoom(double requested, boolean announce) {
        double zoomed = Math.round(Math.max(APP_ZOOM_MIN, Math.min(APP_ZOOM_MAX, requested)) * 10.0) / 10.0;
        appZoom = zoomed;
        if (scene != null) {
            scene.getRoot().setStyle(String.format(Locale.ROOT, "-fx-font-size: %.1fpx;", BASE_FONT_SIZE * zoomed));
        }
        DesktopUi.setInterfaceZoom(zoomed);
        updateColumnLayout();
        updateTopBarLayout();
        if (announce) {
            try {
                USER_PREFERENCES.putDouble(APP_ZOOM_KEY, zoomed);
            } catch (SecurityException ignored) {
                // The zoom still applies for this session.
            }
            status("Interface zoom " + Math.round(zoomed * 100) + "%. Ctrl+= / Ctrl+- change it, Ctrl+0 resets.");
        }
    }

    /**
     * Below the breakpoint (multiplied by the zoom) the lookup field collapses to
     * a magnifier button, so the File menu, the profile chip and the state keep their room.
     */
    private void updateTopBarLayout() {
        if (topBar == null || scene == null) {
            return;
        }
        double windowWidth = scene.getWidth();
        topBar.setCompact(windowWidth > 0 && windowWidth < TopBar.COMPACT_BREAKPOINT * appZoom);
    }

    /** Spread first-use work across pulses. An explicit command can always build a view immediately. */
    private void prepareInvoiceWhileOpening() {
        if (invoicePageBuilt || prepareNext.getStatus() == Animation.Status.RUNNING) {
            return;
        }
        prepareNext.setOnFinished(event -> {
            if (stopping.get()) {
                return;
            }
            if (xmlEditor == null) {
                initializeXmlControls();
            } else if (xmlNode == null) {
                xmlNode = xmlPane();
            } else {
                materializeInvoicePage();
                return;
            }
            prepareNext.playFromStart();
        });
        prepareNext.playFromStart();
    }

    private void scheduleServiceInitialization() {
        editorRefreshExecutor.schedule(() ->
            Platform.runLater(this::initializeServiceAfterWindowShown), 220, TimeUnit.MILLISECONDS);
    }

    private void initializeServiceAfterWindowShown() {
        if (stopping.get()) {
            return;
        }
        if (!serviceInitializationStarted.compareAndSet(false, true)) {
            return;
        }
        status("Starting invoice engine…");
        stateLabel.setText("Starting");
        try {
            backgroundExecutor.execute(() -> {
                InvoiceWorkerClient.sweepStaleJobs();
                try {
                    FacturxService initialized = new FacturxService();
                    if (stopping.get()) {
                        return;
                    }
                    Platform.runLater(() -> {
                        if (stopping.get()) {
                            return;
                        }
                        service = initialized;
                        serviceInitializationFailure = null;
                        serviceReady.set(true);
                        stateLabel.setText("Ready");
                        status("Invoice engine ready.");
                        refreshCommandState();
                        Runnable pendingAction = pendingServiceAction.getAndSet(null);
                        if (pendingAction != null && !stopping.get()) {
                            pendingAction.run();
                        }
                    });
                } catch (Throwable failure) {
                    if (stopping.get()) {
                        return;
                    }
                    Platform.runLater(() -> showServiceInitializationFailure(failure));
                }
            });
        } catch (RuntimeException failure) {
            showServiceInitializationFailure(failure);
        }
    }

    private void showServiceInitializationFailure(Throwable failure) {
        if (stopping.get()) {
            return;
        }
        serviceInitializationFailure = failure;
        pendingServiceAction.set(null);
        serviceReady.set(false);
        stateLabel.setText("Unavailable");
        status("Invoice engine unavailable: " + displayMessage(failure));
        statusLabel.getStyleClass().add("status-fatal");
        refreshCommandState();
    }

    private static Image loadImage(String name) {
        var resource = FacturxDesktopApp.class.getResource(name);
        if (resource == null) {
            return null;
        }
        return new Image(resource.toExternalForm());
    }

    /** The title names the app, not the open file: the document row below already shows the file name. */
    private void updateStageTitle() {
        stage.setTitle(APP_NAME + " - " + APP_TAGLINE);
    }

    private Node topBar() {
        openButton.setOnAction(event -> openInvoice());
        saveButton.setOnAction(event -> saveSelectedDocument());
        describeShortcut(saveButton,
            "Save changes to the current file (" + SAVE_SHORTCUT.getDisplayText() + ")");
        describeShortcut(openButton, "Open a Factur-X PDF or CII/UBL XML invoice ("
            + OPEN_SHORTCUT.getDisplayText() + ")");
        topBar = new TopBar(
            theme,
            fallingSnow,
            leavingAbout(() -> fireIfEnabled(openButton)),
            this::showTestInvoicePage,
            leavingAbout(() -> fireIfEnabled(saveButton)),
            leavingAbout(() -> fireIfEnabled(saveAsButton)),
            leavingAbout(this::closeInvoice),
            leavingAbout(this::toggleLookupPage),
            leavingAbout(this::saveAnonymizedCopy),
            this::showCodeLists,
            this::toggleCommandPalette,
            this::checkForUpdates,
            this::showAbout,
            this::exitApplication,
            text -> {
                closeAbout();
                submitLookup(text);
            });
        topBar.bindDisable(
            openButton.disableProperty().and(busyState.not()),
            saveButton.disableProperty().and(busyState.not()),
            saveAsButton.disableProperty().and(busyState.not()),
            closeInvoiceDisabled);
        topBar.bindAnonymizeDisable(anonymizeDisabled);
        return topBar.node();
    }

    private void exitApplication() {
        // The close request runs the same busy and unsaved-changes confirmations as the window's own close button.
        Event.fireEvent(stage, new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST));
    }

    /**
     * The row above the three columns: the opened invoice's file icon and name, its format badge
     * (the Overview's Profile value) and Saved or Unsaved at the left, with each generated output as a
     * tab after the file (a dot while unsaved, and a close button), and Convert and Validate at the
     * right, which drop to a second row in a narrow window.
     */
    private TwoEndsToolbar documentRow() {
        stateLabel.getStyleClass().add("document-state");
        profileBadge.getStyleClass().add("document-profile-badge");
        profileBadge.setMinWidth(Region.USE_PREF_SIZE);
        refreshProfileBadge();

        sourceTabButton = new ToggleButton("Invoice");
        sourceTabButton.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(DesktopUi.INVOICE_ICON, DesktopUi.ICON_DEFAULT, "document-tab-glyph")), 16, 16));
        sourceTabButton.setContentDisplay(ContentDisplay.LEFT);
        sourceTabButton.setTextOverrun(OverrunStyle.ELLIPSIS);
        sourceTabButton.getStyleClass().add("document-tab-select");
        sourceTabButton.setSelected(true);
        sourceTabButton.setOnAction(event -> {
            closeFindingCard();
            selectDocument(null);
        });
        sourceTabBox = new HBox(sourceTabButton);
        sourceTabBox.setAlignment(Pos.CENTER_LEFT);
        sourceTabBox.getStyleClass().addAll("document-tab", "document-tab-selected");

        documentTabs = new HBox(2);
        documentTabs.setAlignment(Pos.CENTER_LEFT);
        documentTabs.setMinWidth(0);
        // A lone file tab has nothing to be told apart from, so it carries no underline: it would read as
        // an underlined file name. The underline returns once a converted output adds a second tab.
        Runnable markOnlyTab = () -> {
            sourceTabBox.getStyleClass().remove("document-tab-only");
            if (documentTabs.getChildren().isEmpty()) {
                sourceTabBox.getStyleClass().add("document-tab-only");
            }
        };
        documentTabs.getChildren().addListener((javafx.beans.InvalidationListener) observable -> markOnlyTab.run());
        markOnlyTab.run();
        HBox left = new HBox(8, sourceTabBox, documentTabs, profileBadge, stateLabel);
        left.setAlignment(Pos.CENTER_LEFT);
        left.setMinWidth(0);

        FlowPane right = new FlowPane(Orientation.HORIZONTAL, 8, 4);
        right.getChildren().setAll(convertMenu(), validateSplit());
        TwoEndsToolbar row = new TwoEndsToolbar(left, right);
        // The file icon starts 12px in, level with the cards below; the tab's own 8px is taken off the gutter.
        row.setPadding(new Insets(4, 12, 4, 4));
        row.setMinWidth(0);
        row.getStyleClass().add("document-row");
        return row;
    }

    /** The file name on the opened invoice's tab. */
    private void refreshDocumentRow() {
        if (sourceTabButton == null) {
            return;
        }
        Path source = currentDocument == null ? null : currentDocument.sourcePath();
        String name = source == null || source.getFileName() == null ? "Invoice" : source.getFileName().toString();
        updateSourceTab(name, hasUnsavedChanges());
        sourceTabButton.setTooltip(source == null ? null : new Tooltip(source.toString()));
        refreshProfileBadge();
    }

    private void updateSourceTab(String name, boolean unsaved) {
        sourceTabButton.setText(unsaved ? name + " •" : name);
        sourceTabButton.setAccessibleText(unsaved ? name + ", unsaved" : name);
        sourceTabButton.setTextOverrun(unsaved ? OverrunStyle.CENTER_ELLIPSIS : OverrunStyle.ELLIPSIS);
    }

    /** The row's tabs show what is selected: the selection is the model's, never the click's. */
    private void syncDocumentTabs() {
        if (sourceTabButton == null) {
            return;
        }
        sourceTabButton.setSelected(selectedOutput == null);
        markSelected(sourceTabBox, selectedOutput == null);
        for (GeneratedXmlTabState state : generatedXmlTabs) {
            boolean selected = state == selectedOutput;
            if (state.tabButton != null) {
                state.tabButton.setSelected(selected);
            }
            markSelected(state.tabBox, selected);
        }
    }

    private static void markSelected(Node tab, boolean selected) {
        if (tab == null) {
            return;
        }
        tab.getStyleClass().remove("document-tab-selected");
        if (selected) {
            tab.getStyleClass().add("document-tab-selected");
        }
    }

    /**
     * Selects the opened invoice ({@code null}) or one of its outputs. The Overview, the Document card
     * and the badge follow; the rendering belongs to the document, so the one on screen is parked with
     * the document being left and the other's comes back.
     */
    private void selectDocument(GeneratedXmlTabState next) {
        if (selectedOutput == next) {
            syncDocumentTabs();
            refreshDocumentState();
            return;
        }
        VisualizationSlot leaving = selectedOutput == null ? sourceVisualization : selectedOutput.visualization;
        leaving.bytes = visualizationPdfBytes;
        leaving.page = visualizationCurrentPage;
        leaving.pageCount = visualizationPageCount;
        leaving.zoom = visualizationZoom;
        releaseVisualizationPreview();
        leaving.position = visualizationPosition;
        DocumentValidation leavingValidation =
            new DocumentValidation(validationScreen.snapshot(), lastValidationTime, chosenRuleSetVersion);
        storeValidation(selectedOutput, leavingValidation);
        selectedOutput = next;
        // The drawer shows the selected document's own report: Validate, its verdict and its findings
        // always concern the document on screen.
        DocumentValidation enteringValidation = next == null ? sourceValidation : next.validation;
        lastValidationTime = enteringValidation.time();
        ValidationProfile profile = selectedValidationProfile();
        chosenRuleSetVersion = enteringValidation.snapshot().profile() == profile ? enteringValidation.ruleSetVersion() : "";
        validationScreen.restore(enteringValidation.snapshot(), profile);
        VisualizationSlot entering = next == null ? sourceVisualization : next.visualization;
        visualizationPdfBytes = entering.bytes;
        visualizationCurrentPage = entering.page;
        visualizationPosition = entering.position;
        visualizationPageCount = entering.pageCount;
        visualizationZoom = entering.zoom;
        visualizationAvailable.set(entering.bytes != null);
        if (visualizationPageLabel != null) {
            if (entering.bytes == null) {
                visualizationPageLabel.setText("No preview");
                setZoomStatus(visualizationZoomLabel, entering.zoom);
            } else {
                setPageAndZoom(visualizationPageLabel, visualizationZoomLabel, entering.page, entering.pageCount,
                    entering.zoom);
            }
        }
        documentMode = next == null ? sourceDocumentMode : next.mode;
        syncDocumentTabs();
        showSelectedOverview();
        if (documentHolder != null) {
            refreshDocumentModes();
            layoutDocumentMode();
            showDocumentMode(false);
        }
        refreshVisualizationButtons();
        refreshDocumentState();
        refreshCommandState();
    }

    /** The centre of the window: the invoice workbench or the Start screen, and the lookup panel beside them. */
    private StackPane workArea() {
        validationScreen.setOnVerdictChanged(this::verdictChanged);
        validationScreen.setOnFindingShown(this::showFindingCard);
        validationScreen.setOnFindingActivated(() -> {
            if (lookupCoversDrawer() || !validationDrawer.isExpanded()) {
                revealValidationResult(true);
            }
        });
        validationScreen.setOnFindingHidden(this::hideFindingCard);
        validationScreen.setOnFocusCard(() -> {
            if (findingOverlay != null) {
                findingOverlay.focusCard();
            }
        });
        documentRow = documentRow();
        pageHolder = new StackPane(lazyTabPlaceholder("Invoice"));
        pageHolder.setMinSize(0, 0);
        VBox.setVgrow(pageHolder, Priority.ALWAYS);
        VBox body = new VBox(pageHolder);
        body.setMinHeight(0);
        body.getStyleClass().add("invoice-view");
        validationScreen.setOnRuleSetVersionChosen(version -> {
            chosenRuleSetVersion = version;
            refreshValidateSplit();
            validateEditedXml();
        });
        validationDrawer = new ValidationDrawer(
            validationScreen::pane, validationScreen::toolbar,
            this::validateEditedXml, validationEmptyStateButton.disableProperty());
        Node invoice = body;
        invoiceView = invoice;
        startScreen = startScreen();
        workAreaMain = new StackPane(invoice, startScreen);
        workAreaSplit = new SplitPane(workAreaMain);
        workAreaSplit.getStyleClass().add("work-area-split");
        // Widening or narrowing the window moves an open panel between the third column and the Document card,
        // and the Overview takes about a fifth of the width.
        workAreaSplit.widthProperty().addListener((obs, was, now) -> {
            updateColumnLayout();
        });
        // The document row (file, state, outputs, Convert and Validate) runs the full width over the
        // columns, the lookup column included; it shows while an invoice is open.
        VBox.setVgrow(workAreaSplit, Priority.ALWAYS);
        workArea = new StackPane(new VBox(documentRow, workAreaSplit));
        workArea.getStyleClass().add("work-area");
        refreshWorkArea();
        return workArea;
    }

    /** The amber primary action: Validate with the current rule set, and the menu that changes the rule set. */
    private SplitMenuButton validateSplit() {
        // Plain text, "Validate · <rule set>"; the shortcut lives in the tooltip. The accessible name
        // stays "Validate with <rule set>".
        validateSplit.setMnemonicParsing(false);
        validateSplit.getStyleClass().add("validate-split");
        // The check mark is amber ink on the amber face; the accessible name stays the text form.
        validateSplit.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(VALIDATE_ICON, DesktopUi.ICON_DEFAULT, "validate-glyph")), 16, 16));
        validateSplit.setContentDisplay(ContentDisplay.LEFT);
        validateSplit.setOnAction(event -> validateEditedXml());
        validateSplit.setPopupSide(Side.BOTTOM);
        FocusKeeper.tag(validateSplit, "validate");

        ToggleGroup ruleSets = new ToggleGroup();
        defaultRuleSetItem = ruleSetItem(ValidationProfile.DEFAULT,
            "The latest rules for the detected syntax and profile", ruleSets);
        franceCtcRuleSetItem = ruleSetItem(ValidationProfile.FRANCE_CTC,
            "Adds the France CTC rule set in force; an older release can be chosen after the run", ruleSets);
        validateSplit.getItems().setAll(defaultRuleSetItem, franceCtcRuleSetItem);

        validationProfile.addListener((observable, previous, profile) -> {
            ValidationProfile current = profile == null ? ValidationProfile.DEFAULT : profile;
            chosenRuleSetVersion = "";
            validationScreen.profileSelected(current);
            refreshValidateSplit();
        });
        refreshValidateSplit();
        return validateSplit;
    }

    private RadioMenuItem ruleSetItem(ValidationProfile profile, String description, ToggleGroup group) {
        // The rule set name over a muted line saying what it covers. Both sit in the item's graphic so
        // the second line can be styled; the item text keeps the plain name for screen readers and is
        // hidden by the rule-set-item style.
        RadioMenuItem item = new RadioMenuItem(ValidationUiPresentation.displayLabel(profile));
        item.setToggleGroup(group);
        Label name = new Label(ValidationUiPresentation.displayLabel(profile));
        name.getStyleClass().add("rule-set-name");
        Label caption = new Label(description);
        caption.getStyleClass().add("rule-set-description");
        VBox text = new VBox(1, name, caption);
        text.setMouseTransparent(true);
        item.setGraphic(text);
        item.getStyleClass().add("rule-set-item");
        item.setSelected(profile == validationProfile.get());
        item.setOnAction(event -> {
            if (busy) {
                return;
            }
            validationProfile.set(profile);
            validateEditedXml();
        });
        return item;
    }

    /** Keeps the split button's label, accessible name, tooltip and arrow in step with the rule set and the invoice. */
    private void refreshValidateSplit() {
        if (defaultRuleSetItem == null) {
            return;
        }
        ValidationProfile profile = selectedValidationProfile();
        // The version Auto runs is named in the drawer's Rule set list, not on the button.
        String rules = ValidationUiPresentation.displayLabel(profile);
        validateSplit.setText("Validate \u00b7 " + rules);
        validateSplit.setAccessibleText("Validate with " + rules);
        defaultRuleSetItem.setSelected(profile == ValidationProfile.DEFAULT);
        franceCtcRuleSetItem.setSelected(profile == ValidationProfile.FRANCE_CTC);
        String shortcut = VALIDATE_SHORTCUT.getDisplayText() + " or "
            + VALIDATE_ALTERNATE_SHORTCUT.getDisplayText();
        boolean cdar = currentXmlCdar;
        String help = (profile == ValidationProfile.DEFAULT
                ? "Validate the current XML with the " + (chosenRuleSetVersion.isEmpty() ? "latest version"
                    : "version " + chosenRuleSetVersion) + " of the rules for its detected syntax and profile"
                : "Validate the current XML with the " + ValidationUiPresentation.displayLabel(profile) + " rules"
                    + (chosenRuleSetVersion.isEmpty() ? "" : ", release " + chosenRuleSetVersion))
            + " (" + shortcut + "). "
            + (cdar ? "A CDAR message is validated only by the France CTC rules."
                : "Choosing a rule set from the arrow validates right away; saving always checks with the Auto rules.");
        validateSplit.setAccessibleHelp(help);
        Tooltip tip = validateSplit.getTooltip();
        if (tip == null) {
            tip = new Tooltip();
            validateSplit.setTooltip(tip);
        }
        tip.setText(help);
        defaultRuleSetItem.setDisable(cdar);
        franceCtcRuleSetItem.setDisable(cdar);
        // The rule-set arrow is the part of the split button that is disabled for CDAR; Validate itself stays.
        Node arrow = validateSplit.lookup(".arrow-button");
        if (arrow != null) {
            arrow.setDisable(cdar);
        } else if (cdar) {
            Platform.runLater(() -> {
                Node late = validateSplit.lookup(".arrow-button");
                if (late != null) {
                    late.setDisable(currentXmlCdar);
                }
            });
        }
    }

    /** The Convert menu: every conversion stays listed; one that cannot run says why instead of vanishing. */
    private MenuButton convertMenu() {
        convertMenu.setMnemonicParsing(false);
        convertMenu.getStyleClass().add("convert-menu");
        convertMenu.setGraphic(zoomedSize(
            new StackPane(zoomedIcon(CONVERT_ICON, DesktopUi.ICON_DEFAULT, "convert-glyph")), 16, 16));
        convertMenu.setContentDisplay(ContentDisplay.LEFT);
        convertMenu.setAccessibleText("Convert");
        convertMenu.setTooltip(new Tooltip("Convert the current XML, including unsaved changes: "
            + "to the other syntax, which opens in its own tab, or to a Factur-X / ZUGFeRD PDF, which is saved as a file."));
        ublToCiiItem.setOnAction(event -> convertUblToCii());
        ciiToUblItem.setOnAction(event -> convertCiiToUbl());
        toFacturxItem.setOnAction(event -> convertToPdf(false));
        toXRechnungPdfItem.setOnAction(event -> convertToPdf(true));
        convertMenu.getItems().setAll(ublToCiiItem, ciiToUblItem, toFacturxItem, toXRechnungPdfItem);
        validateSplit.needsLayoutProperty().addListener((observable, was, needed) -> {
            if (needed) {
                convertMenu.requestLayout();
            }
        });
        refreshConversionNotes();
        return convertMenu;
    }

    /** Before an invoice is open: an explicit start screen instead of an empty invoice form. */
    private Node startScreen() {
        StartScreen start = new StartScreen(appIcon, recentInvoices, this::openInvoice, this::openInvoice,
            this::showTestInvoicePage, this::showLookupPage, this::showCodeLists, this::toggleCommandPalette);
        startOpenButton = start.openButton();
        startOpenButton.disableProperty().bind(openButton.disableProperty());
        return start;
    }

    /** Which centre view shows: the invoice, else Start. The lookup panel beside it is independent. */
    private void refreshWorkArea() {
        if (workArea == null) {
            return;
        }
        boolean hasDocument = currentDocument != null;
        setShown(invoiceView, hasDocument);
        setShown(documentRow, hasDocument);
        setShown(startScreen, !hasDocument);
        // Opening or closing an invoice moves an open lookup panel between the split and the Document card.
        updateColumnLayout();
    }

    private static void setShown(Node node, boolean shown) {
        if (node != null) {
            node.setVisible(shown);
            node.setManaged(shown);
        }
    }

    /** Creates local controls only. Opening the panel and submitting a query are separate actions. */
    private void prepareLookupPage() {
        if (lookupPage == null) {
            lookupPage = new LookupPage(participantLookupScreen.pane(), this::submitLookup,
                this::directoryFiltersChanged, this::closeLookupPage);
            lookupPage.shareText(topBar.lookupField().textProperty());
            participantLookupScreen.setPageLinks(
                text -> lookupPage.setIdentifier(text),
                this::submitLookup,
                query -> {
                    lookupPage.setFilters(query.countryCode(), query.billingInvoicesOnly());
                    submitLookup(query.text());
                },
                this::openDirectoryResult);
            lookupPageNode = lookupPage.node();
            // A white sheet on the ground, rounded in both of its places: the third column and the
            // Document card's slot.
            DesktopUi.roundCorners((Region) lookupPageNode, 16);
            lookupColumn = new StackPane();
            lookupColumn.minWidthProperty().bind(DesktopUi.interfaceZoom().multiply(LOOKUP_PANEL_MIN));
            // The canvas gutter left of the lookup card is the split's divider, so all of it can be dragged;
            // the Validation drawer, which ends where the invoice column ends, keeps the same gap.
            lookupColumn.setPadding(new Insets(DesktopUi.ZONE_GAP, DesktopUi.ZONE_GAP, DesktopUi.ZONE_GAP, 0));
            lookupColumn.getStyleClass().add("lookup-column");
            SplitPane.setResizableWithParent(lookupColumn, Boolean.FALSE);
            participantLookupScreen.setRunningListener(this::lookupRunningChanged);
            lookupRunningChanged();
        }
    }

    /**
     * Opens the lookup panel and puts the caret in its field. With an invoice open it is the
     * third column beside the Overview and the Document card; in a window too narrow for three
     * columns it takes the Document card's place, so the Overview stays beside the results.
     * Without an invoice it opens beside Start.
     */
    private void showLookupPage() {
        if (busy || workArea == null) {
            return;
        }
        if (!lookupOpen) {
            Node focus = scene.getFocusOwner();
            lookupReturnFocus = focus != null && !isInside(focus, topBar.node()) ? focus : null;
            prepareLookupPage();
            lookupOpen = true;
            placeLookupPage();
            Motion.enter(lookupPageNode, 12, 0);
            topBar.foldLookup();
            String close = "Esc or " + TopBar.LOOKUP_SHORTCUT.getDisplayText() + " closes it.";
            lookupStatus(lookupInInvoiceCard()
                ? "Peppol lookup is open in place of the Document card. " + close
                : "Peppol lookup is open beside the invoice. " + close);
        }
        lookupPage.focusField();
    }

    /**
     * Ctrl+L (Cmd+L) and Tools > Peppol lookup. A second press closes the panel, as Esc does, when the focus is on
     * it; with the focus elsewhere in the window, the top bar's search field included, the press brings it back to
     * the panel's field. VS Code's terminal shortcut works the same way.
     */
    private void toggleLookupPage() {
        Node focus = scene.getFocusOwner();
        if (lookupOpen && !busy && isInside(focus, lookupPageNode)) {
            closeLookupPage();
        } else {
            showLookupPage();
        }
    }

    /**
     * Whether the open panel takes the Document card's place: an invoice is open and the window
     * is too narrow (under about 1100px) to keep the Document card beside the panel. A wider
     * window shows Overview, Document and the panel as three columns.
     */
    private boolean lookupInInvoiceCard() {
        return currentDocument != null && documentSlot != null && !roomForDocumentBesideLookup();
    }

    /** The Document card keeps at least this width beside the lookup panel, at 100% zoom. */
    static final double DOCUMENT_BESIDE_LOOKUP_MIN = 440;
    /** The lookup column's narrowest useful width, at 100% zoom: the 340px card and its 8px gutter. */
    private static final double LOOKUP_PANEL_MIN = 348;
    private static final double LOOKUP_DIVIDER_WIDTH = 8;
    /**
     * The Overview's share of the window: 18.75% with the lookup column open (the lookup's default being
     * 31.25%), a little more without it. The shares hold at every window size, so a large screen keeps
     * the proportions of a 1920px one at 125%.
     */
    private static final double OVERVIEW_SHARE_WITH_LOOKUP = 0.1875;
    private static final double OVERVIEW_SHARE = 0.22;

    static double invoiceColumnsMinWidth(double zoom) {
        return Math.ceil(InvoiceOverview.CARD_MIN_WIDTH * zoom) + Math.ceil(DOCUMENT_BESIDE_LOOKUP_MIN * zoom)
            + 2 * DesktopUi.ZONE_GAP + 1;
    }

    private void updateColumnLayout() {
        if (workAreaSplit == null) {
            return;
        }
        updateOverviewWidth();
        placeLookupPage();
        double zoom = DesktopUi.interfaceZoom().get();
        double minimum = invoiceColumnsMinWidth(zoom);
        constrainInvoiceColumns(workAreaMain, documentSlot, currentDocument != null, zoom);
        if (stage != null) {
            stage.setMinWidth(currentDocument == null ? MIN_WINDOW_WIDTH : minimum + DesktopUi.ZONE_GAP);
        }
    }

    static void constrainInvoiceColumns(Region main, Region slot, boolean invoice, double zoom) {
        main.setMinWidth(invoice ? invoiceColumnsMinWidth(zoom) : 280 * zoom);
        if (slot != null) {
            slot.setMinWidth(DOCUMENT_BESIDE_LOOKUP_MIN * zoom);
        }
    }

    /** The Overview card's width: its share of the window, never under 240px at 100% zoom. */
    private void updateOverviewWidth() {
        double zoomFactor = DesktopUi.interfaceZoom().get();
        double width = workAreaSplit == null ? 0 : workAreaSplit.getWidth();
        boolean threeColumns = lookupOpen && !lookupInInvoiceCard();
        double share = threeColumns ? OVERVIEW_SHARE_WITH_LOOKUP : OVERVIEW_SHARE;
        double target = Math.max(width * share, InvoiceOverview.CARD_MIN_WIDTH * zoomFactor);
        invoiceOverview.setCardWidth(width > 0 ? target : InvoiceOverview.CARD_WIDTH * zoomFactor);
    }

    private boolean roomForDocumentBesideLookup() {
        double width = workAreaSplit == null ? 0 : workAreaSplit.getWidth();
        double zoom = DesktopUi.interfaceZoom().get();
        return width >= invoiceColumnsMinWidth(zoom) + Math.ceil(LOOKUP_PANEL_MIN * zoom) + LOOKUP_DIVIDER_WIDTH;
    }

    /**
     * Puts the open panel where it belongs: in the Document card's slot in a narrow window,
     * beside the work area otherwise (the third column, or beside Start).
     * Closing removes it from either place. Cheap when nothing has to move.
     */
    private void placeLookupPage() {
        if (lookupPageNode == null || workAreaSplit == null) {
            return;
        }
        boolean inSplit = workAreaSplit.getItems().contains(lookupColumn);
        boolean inSlot = documentSlot != null && documentSlot.getChildren().contains(lookupPageNode);
        boolean wantSlot = lookupOpen && lookupInInvoiceCard();
        boolean wantSplit = lookupOpen && !wantSlot;
        updateOverviewWidth();
        if (inSplit == wantSplit && inSlot == wantSlot) {
            return;
        }
        boolean hadFocus = scene != null && isInside(scene.getFocusOwner(), lookupPageNode);
        if (inSplit && !wantSplit) {
            double[] dividers = workAreaSplit.getDividerPositions();
            if (dividers.length > 0) {
                if (lookupSplitThreeColumns) {
                    threeColumnDividerPosition = Math.clamp(dividers[0], 0.2, 0.9);
                } else {
                    lookupDividerPosition = Math.clamp(dividers[0], 0.2, 0.8);
                }
            }
            workAreaSplit.getItems().remove(lookupColumn);
        }
        if (inSlot && !wantSlot) {
            lookupPageNode.getStyleClass().remove("lookup-in-card");
            documentSlot.getChildren().setAll(documentCard);
        }
        if (wantSlot && !inSlot) {
            lookupPageNode.getStyleClass().add("lookup-in-card");
            documentSlot.getChildren().setAll(lookupPageNode);
        }
        if (wantSplit && !inSplit) {
            lookupColumn.getChildren().setAll(lookupPageNode);
            workAreaSplit.getItems().add(lookupColumn);
            placeLookupDivider();
        }
        updateInvoiceRowPadding();
        if (hadFocus && lookupOpen) {
            Platform.runLater(lookupPage::focusField);
        }
        if (busy) {
            // Replacing the slot's children dropped the progress scrim; put it back on top.
            placeBusyOverlay();
        }
    }

    /** The split's first layout with the new panel moves the divider; put it back once that layout has run. */
    private void placeLookupDivider() {
        double width = workAreaSplit.getWidth();
        double target = lookupDividerPosition;
        lookupSplitThreeColumns = width > 0 && currentDocument != null;
        if (lookupSplitThreeColumns) {
            // Three columns: the panel takes 31.25% by default; the Overview and Document cards keep
            // their room left of it, and the panel keeps its narrowest width.
            double min = (invoiceColumnsMinWidth(DesktopUi.interfaceZoom().get()) + LOOKUP_DIVIDER_WIDTH / 2) / width;
            double max = 1 - DesktopUi.interfaceZoom().get() * LOOKUP_PANEL_MIN / width;
            target = min <= max ? Math.clamp(threeColumnDividerPosition, min, max) : threeColumnDividerPosition;
        }
        placeLookupDividerAt(target);
    }

    private void placeLookupDividerAt(double target) {
        workAreaSplit.setDividerPositions(target);
        scene.addPostLayoutPulseListener(new Runnable() {
            @Override
            public void run() {
                scene.removePostLayoutPulseListener(this);
                if (lookupOpen && workAreaSplit.getItems().contains(lookupColumn)) {
                    workAreaSplit.setDividerPositions(target);
                }
            }
        });
    }

    private void closeLookupPage() {
        closeLookupPage(false);
    }

    private void closeLookupPage(boolean keepDraft) {
        if (!lookupOpen) {
            return;
        }
        lookupOpen = false;
        placeLookupPage();
        invoiceOverview.setActiveParty(null);
        // A lookup result in the status bar belongs to the panel: with the panel closed, the message
        // from before it comes back, unless something newer has replaced it.
        if (lookupStatusMessage != null && lookupStatusMessage.equals(statusLabel.getText())
            && statusBeforeLookup != null) {
            status(statusBeforeLookup);
        }
        lookupStatusMessage = null;
        statusBeforeLookup = null;
        // A party's name that "Search Directory" put in the field and nobody sent does not outlive the panel.
        if (directoryPrefillUnsent && !keepDraft) {
            directoryPrefillUnsent = false;
            topBar.lookupField().clear();
        }
        topBar.foldLookup();
        Node target = lookupReturnFocus;
        lookupReturnFocus = null;
        if (target == null || target.getScene() != scene || !target.isVisible() || target.isDisabled()
            || isInside(target, lookupPageNode)) {
            target = currentDocument == null ? startOpenButton : sourceTabButton;
        }
        target.requestFocus();
    }

    /**
     * Enter in the top bar's field, or Look up, Search and Enter in the panel's. It
     * always opens the panel with the text in its field. A participant ID also runs
     * the one explicit lookup, which is always live and never cached; other text
     * searches the Peppol Directory with the panel's filters. A lookup of the
     * seller's or buyer's own participant ID marks that party on the Overview.
     */
    private void submitLookup(String text) {
        submitLookup(text, null);
    }

    /**
     * The XML editor's "Peppol lookup" (right-click menu or palette): a participant ID made of the selection and the
     * schemeID on its line is looked up live, other selected text is searched in the Peppol Directory.
     */
    private void lookUpXmlText(String text) {
        if (text == null || text.isBlank()) {
            return;
        }
        closeAbout();
        submitLookup(text);
    }

    /** What the selected XML tab's Peppol lookup would send for its selection, or null. */
    private String selectedXmlLookupText() {
        AccessibleCodeArea editor = selectedOutput == null ? xmlEditor : selectedOutput.editor;
        return editor == null || currentDocument == null ? null : XmlEditorMenu.lookupText(editor);
    }

    /** A party's "Peppol lookup" button: the same explicit lookup, for that party's participant ID. */
    private void lookUpParty(PeppolEndpointCandidate endpoint) {
        if (endpoint == null || !endpoint.eligible()) {
            return;
        }
        submitLookup(endpoint.participantId().displayValue(), endpoint.party());
    }

    private void submitLookup(String text, PeppolParty party) {
        if (busy) {
            return;
        }
        showLookupPage();
        lookupPage.setIdentifier(text);
        if (text == null || text.isBlank()) {
            invoiceOverview.setActiveParty(null);
            return;
        }
        if (LookupPage.isSearchText(text)) {
            submitDirectorySearch(text);
            return;
        }
        if (participantLookupScreen.lookupRunning()) {
            status("A lookup is already running.");
            return;
        }
        if (participantLookupScreen.lookUp(text)) {
            lookupPage.setProblem(null);
            lookupStatus("Looking up " + text.strip() + " live in Production and Test…");
            invoiceOverview.setActiveParty(party != null ? party : partyOfIdentifier(text));
        } else {
            invoiceOverview.setActiveParty(null);
            lookupPage.setProblem(participantLookupScreen.problem());
            status(participantLookupScreen.problem());
        }
    }

    /** The Directory search for text that is not a participant ID, with the panel's filters. */
    private void submitDirectorySearch(String text) {
        invoiceOverview.setActiveParty(null);
        if (participantLookupScreen.searchRunning()) {
            status("A Peppol Directory search is already running.");
            return;
        }
        PeppolDirectoryQuery query;
        try {
            query = new PeppolDirectoryQuery(text, lookupPage.countryCode(), lookupPage.billingInvoicesOnly(), 0);
        } catch (IllegalArgumentException exception) {
            lookupPage.setProblem(exception.getMessage());
            participantLookupScreen.showProblem(exception.getMessage());
            status(exception.getMessage());
            return;
        }
        lookupPage.setProblem(null);
        directoryFiltersPending = null;
        directoryPrefillUnsent = false;
        participantLookupScreen.search(query);
        lookupStatus("Searching the Peppol Directory for " + DirectoryResults.quoted(query) + "…");
    }

    /**
     * A changed Directory filter runs the search on the screen again, with the same text. Text
     * typed or put in the field since (a party's name from "Search Directory", an unfinished
     * edit) is never sent this way: it waits for Enter or Search. A change while that search
     * runs is kept and applied when it ends.
     */
    private void directoryFiltersChanged() {
        if (busy || !lookupOpen) {
            return;
        }
        String shown = LookupPage.filterRerunText(participantLookupScreen.shownSearchText(), lookupPage.text());
        if (shown == null || directoryPrefillUnsent) {
            directoryFiltersPending = null;
            return;
        }
        if (participantLookupScreen.searchRunning()) {
            directoryFiltersPending = shown;
            return;
        }
        submitDirectorySearch(shown);
    }

    /** The filter change kept during a search, once it has ended: only for that same search. */
    private void runPendingFilterSearch() {
        String pending = directoryFiltersPending;
        directoryFiltersPending = null;
        if (pending != null && !participantLookupScreen.searchRunning()
            && pending.equals(participantLookupScreen.shownSearchText())) {
            directoryFiltersChanged();
        }
    }

    /** The panel's button follows what runs; a filter change made during a search runs once it ends. */
    private void lookupRunningChanged() {
        if (lookupPage == null) {
            return;
        }
        lookupPage.setRunning(participantLookupScreen.lookupRunning(), participantLookupScreen.searchRunning());
        if (directoryFiltersPending != null && !participantLookupScreen.searchRunning()) {
            Platform.runLater(this::runPendingFilterSearch);
        }
    }

    /** A Directory result: the live lookup of its participant ID, with a way back to the results. */
    private void openDirectoryResult(String participantId) {
        if (busy) {
            return;
        }
        if (participantLookupScreen.lookupRunning()) {
            status("A lookup is already running.");
            return;
        }
        lookupPage.setIdentifier(participantId);
        if (participantLookupScreen.lookUpFromSearch(participantId)) {
            lookupPage.setProblem(null);
            lookupStatus("Looking up " + participantId.strip() + " live in Production and Test…");
            invoiceOverview.setActiveParty(partyOfIdentifier(participantId));
        } else {
            lookupPage.setProblem(participantLookupScreen.problem());
            status(participantLookupScreen.problem());
        }
    }

    /**
     * A party without a usable participant ID: its name goes into the panel's field, ready
     * to search the Peppol Directory. Nothing is sent until the user presses Search.
     */
    private void prefillDirectorySearch(String name) {
        if (busy || name == null || name.isBlank()) {
            return;
        }
        showLookupPage();
        lookupPage.setIdentifier(name.strip());
        directoryPrefillUnsent = true;
        directoryFiltersPending = null;
        lookupStatus("Press Enter or Search to search the Peppol Directory for this name. Nothing is sent before that.");
    }

    /** The party of the open invoice whose participant ID is {@code text}, or null. */
    private PeppolParty partyOfIdentifier(String text) {
        String wanted = text.strip();
        return invoiceEndpoints.stream()
            .filter(PeppolEndpointCandidate::eligible)
            .filter(endpoint -> endpoint.participantId().displayValue().equalsIgnoreCase(wanted))
            .map(PeppolEndpointCandidate::party)
            .findFirst()
            .orElse(null);
    }

    /** Closes the open invoice and returns to the Start screen, after the usual unsaved-changes check. */
    private void closeInvoice() {
        if (busy || currentDocument == null || !confirmDiscardUnsavedDocuments("Closing the invoice")) {
            return;
        }
        closeGeneratedXmlTabs();
        closeCurrentPdf();
        currentDocument = null;
        currentXmlCdar = false;
        currentXmlCii = false;
        currentXmlUbl = false;
        automaticProfileNote = "";
        updateStageTitle();
        invoiceEndpoints = List.of();
        invoiceParties = List.of();
        invoiceDocumentType = "";
        invoiceProcess = "";
        participantLookupScreen.invoiceChanged();
        invoiceOverview.setActiveParty(null);
        updateSummary(InvoiceSummary.empty());
        chosenRuleSetVersion = "";
        sourceValidation = DocumentValidation.NONE;
        refreshValidateSplit();
        validationScreen.setNotRun();
        loadingXml = true;
        setXmlEditorText("");
        forgetXmlEditorHistory();
        mainXmlSaved.setSaved(xmlEditor.getText());
        loadingXml = false;
        currentPage = 0;
        pdfPosition = null;
        pageCount = 0;
        if (pdfStack != null) {
            pdfStack.release();
        }
        if (pageLabel != null) {
            pageLabel.setText("No PDF");
        }
        selectDocument(null);
        clearVisualization();
        stateLabel.setText("Ready");
        stateLabel.getStyleClass().remove("document-unsaved");
        refreshCommandState();
        status("Invoice closed.");
        if (!lookupOpen || !isInside(scene.getFocusOwner(), lookupPageNode)) {
            Platform.runLater(() -> startOpenButton.requestFocus());
        }
    }

    /** The badge in the document row shows the selected document's Profile value, and is hidden when there is none. */
    private void refreshProfileBadge() {
        InvoiceSummary shown = selectedOutput == null ? currentSummary : selectedOutput.summary;
        String profile = currentDocument == null || shown == null ? "" : shown.profileName();
        boolean present = profile != null && !profile.isBlank();
        profileBadge.setText(present ? profile : "");
        profileBadge.setAccessibleText(present ? "Invoice profile: " + profile : "");
        profileBadge.setVisible(present);
        profileBadge.setManaged(present);
    }

    /**
     * About is a page under the top bar, not a dialog. The invoice, its edits, the selected tab and
     * the validation drawer are only hidden, never rebuilt, so Close or Esc brings them back as they
     * were; the drawer neither opens nor closes by itself. Opening About starts no network work.
     */
    private void showAbout() {
        if (busy || workArea == null || scene == null) {
            return;
        }
        if (aboutPage == null) {
            aboutPage = new AboutPage(APP_NAME, appIcon, applicationVersion(), AboutPage.currentRuntimeLine(),
                this::openExternalLink, this::closeAbout);
        }
        showPage(aboutPage.node(), "About is open. Esc closes it.");
        aboutPage.focusClose();
    }

    /**
     * Tools > Peppol code lists: the bundled OpenPeppol code lists, as a page in place of the work
     * area like About. Reading them starts no network work.
     */
    private void showCodeLists() {
        if (openCodeLists()) {
            codeListsPage.focusSearch();
        }
    }

    private boolean openCodeLists() {
        if (busy || workArea == null || scene == null) {
            return false;
        }
        if (codeListsPage == null) {
            codeListsPage = new CodeListsPage(this::openExternalLink, this::closeAbout);
        }
        showPage(codeListsPage.node(), "Peppol code lists are open. Esc closes them.");
        return true;
    }

    /** File > New test invoice: the form as a page in place of the work area. It starts no network work. */
    private void showTestInvoicePage() {
        if (refusedWhileBusy() || workArea == null || scene == null) {
            return;
        }
        if (testInvoicePage == null) {
            testInvoicePage = new TestInvoicePage(this::createTestInvoice, this::closeAbout);
        }
        showPage(testInvoicePage.node(), "New test invoice is open. Esc closes it.");
        testInvoicePage.focusFirst();
    }

    /**
     * Writes the test invoice to a file the user picks, opens it and validates it with the rules it was made for.
     * The file is written before any question about the open invoice's unsaved changes, so Cancel there loses
     * nothing. Findings do not stop it: a tester may want a faulty file.
     */
    private void createTestInvoice(TestInvoice invoice) {
        if (stopping.get() || refusedWhileBusy() || !ensureServiceReady(() -> createTestInvoice(invoice))) {
            return;
        }
        Path target = chooseTestInvoiceTarget(invoice);
        if (target == null) {
            return;
        }
        String extension = invoice.format().container().extension();
        runCancellableWork(
            "Creating the test invoice...",
            "New test invoice failed",
            () -> {
                byte[] ubl = service().createTestInvoice(invoice);
                byte[] bytes = switch (invoice.format().container()) {
                    case UBL -> ubl;
                    case CII -> testInvoiceFromWorker(WorkerOperation.CONVERT_UBL_TO_CII, ubl, "xml");
                    case PDF -> testInvoiceFromWorker(WorkerOperation.CONVERT_TO_FACTURX, ubl, "pdf");
                };
                return writeGeneratedFile(bytes, target, extension);
            },
            saved -> {
                recentInvoices.remember(saved);
                testInvoicePage.newNumber();
                announce("Saved the test invoice as " + saved.getFileName() + ".");
                // The work counts as running until this handler has returned.
                Platform.runLater(() -> {
                    closeAbout();
                    openInvoice(saved, () -> validateWith(invoice.format().validationProfile()));
                });
            });
    }

    private byte[] testInvoiceFromWorker(WorkerOperation operation, byte[] ubl, String kind) {
        return WorkerResultAdapter.singleOutputBytes(workerClient.execute(new WorkerRequest(
            operation, ubl, null, "test-invoice.xml", "test-invoice.xml", ValidationProfile.DEFAULT)), kind);
    }

    private Path chooseTestInvoiceTarget(TestInvoice invoice) {
        String extension = invoice.format().container().extension();
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save test invoice");
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter(
            invoice.format().label().replaceFirst(" \\([^)]*\\)$", "") + " (*" + extension + ")", "*" + extension));
        Path directory = lastOpenDirectory();
        if (directory != null) {
            chooser.setInitialDirectory(directory.toFile());
        }
        chooser.setInitialFileName(invoice.number().replaceAll("[/+]", "-") + extension);
        return chooseNewFile(chooser, extension, "New test invoice");
    }

    /** The file the user picks for a new output, with {@code extension}; never an open file. Null when none. */
    private Path chooseNewFile(FileChooser chooser, String extension, String errorTitle) {
        var file = chooser.showSaveDialog(stage);
        return file == null ? null : newFileTarget(file.toPath(), extension, errorTitle);
    }

    /**
     * The file a save dialog's {@code chosen} name stands for, with {@code extension} added when it has none. Null,
     * after a message, when that added name exists already (the dialog asked about the name without it) or when
     * the file is open in the app.
     */
    private Path newFileTarget(Path chosenName, String extension, String errorTitle) {
        Path chosen = chosenName.toAbsolutePath().normalize();
        if (!chosen.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(extension)) {
            chosen = chosen.resolveSibling(chosen.getFileName() + extension);
            if (Files.exists(chosen)) {
                // The save dialog asked about the name without the extension.
                showError(errorTitle, "Choose another file name: " + chosen.getFileName() + " exists already.");
                return null;
            }
        }
        if (isOpenFile(chosen, null)) {
            showError(errorTitle, REPLACES_OPEN_FILE);
            return null;
        }
        return chosen;
    }

    /** Shows {@code node} in place of the work area, whose content is only hidden; another open page closes. */
    private void showPage(Region node, String statusText) {
        if (openPage == node) {
            return;
        }
        if (openPage != null) {
            workArea.getChildren().remove(openPage);
            openPage = null;
        } else {
            Node focus = scene.getFocusOwner();
            aboutReturnFocus = focus != null && !isInside(focus, topBar.node()) ? focus : null;
            statusBeforePage = new StatusLine(statusLabel.getText(), List.copyOf(statusLabel.getStyleClass()),
                List.copyOf(statusMessage.getChildren()), statusMessage.getAccessibleText());
        }
        setWorkAreaShown(false);
        openPage = node;
        workArea.getChildren().add(node);
        node.setVisible(true);
        Motion.enter(node, 0, 6);
        if (busy) {
            placeBusyOverlay();
        }
        status(statusText);
        pageStatusText = statusText;
    }

    /** The progress scrim can be in the work area too; only running work shows it. */
    private void setWorkAreaShown(boolean shown) {
        for (Node content : workArea.getChildren()) {
            if (content != busyOverlay) {
                content.setVisible(shown);
            }
        }
    }

    /** Closes About or the code lists, whichever is open, and returns to the invoice. */
    private void closeAbout() {
        if (openPage == null) {
            return;
        }
        workArea.getChildren().remove(openPage);
        openPage = null;
        setWorkAreaShown(true);
        // The page's "Esc closes it" must not outlive the page; a message that came while it was open stays.
        if (statusBeforePage != null && Objects.equals(statusLabel.getText(), pageStatusText)) {
            statusLabel.getStyleClass().setAll(statusBeforePage.styles());
            statusLabel.setText(statusBeforePage.text());
            statusMessage.getChildren().setAll(statusBeforePage.parts());
            statusMessage.setAccessibleText(statusBeforePage.accessibleText());
        }
        statusBeforePage = null;
        pageStatusText = null;
        if (busy) {
            placeBusyOverlay();
        }
        Node target = aboutReturnFocus;
        aboutReturnFocus = null;
        if (target == null || target.getScene() != scene || !target.isVisible() || target.isDisabled()) {
            target = currentDocument == null ? startOpenButton : sourceTabButton;
        }
        target.requestFocus();
    }

    /** An action that works on the invoice, or on the lookup, leaves About first so its result is in view. */
    private Runnable leavingAbout(Runnable action) {
        return () -> {
            closeAbout();
            action.run();
        };
    }
    private String applicationVersion() {
        String version = FacturxDesktopApp.class.getPackage().getImplementationVersion();
        return version == null || version.isBlank() ? "development build" : version;
    }

    private StackPane busyOverlay() {
        ProgressIndicator indicator = new ProgressIndicator();
        indicator.getStyleClass().add("busy-indicator");
        // Names the spinner after the running operation ("Saving invoice...").
        indicator.accessibleTextProperty().bind(busyLabel.textProperty());

        busyCancelButton.setCancelButton(true);
        busyCancelButton.setTooltip(new Tooltip("Stop this operation and its background worker (Esc)"));
        busyCancelButton.setOnAction(event -> cancelCurrentWork());
        busyCancelButton.setVisible(false);
        busyCancelButton.setManaged(false);
        busyPanel.getChildren().setAll(indicator, busyLabel, busyCancelButton);
        busyPanel.setAlignment(Pos.CENTER);
        busyPanel.getStyleClass().add("busy-panel");

        busyOverlay.getChildren().setAll(busyPanel);
        busyOverlay.getStyleClass().add("busy-overlay");
        return busyOverlay;
    }

    /**
     * Builds the three columns once. The window opens first and builds them a moment later (or at the
     * first invoice), so the first frame stays quick.
     */
    private void materializeInvoicePage() {
        if (invoicePageBuilt || pageHolder == null) {
            return;
        }
        invoicePageBuilt = true;
        try {
            pageHolder.getChildren().setAll(invoicePane());
        } catch (RuntimeException failure) {
            Label error = new Label("Could not load the invoice view: " + displayMessage(failure));
            error.setWrapText(true);
            error.getStyleClass().add("utility-message-error");
            pageHolder.getChildren().setAll(new StackPane(error));
            status("Could not load the invoice view: " + displayMessage(failure));
        }
    }

    private Node lazyTabPlaceholder(String title) {
        Label loading = new Label("Loading " + title + "…");
        loading.getStyleClass().add("utility-empty-state");
        StackPane placeholder = new StackPane(loading);
        placeholder.getStyleClass().add("utility-canvas");
        return placeholder;
    }

    /**
     * The three columns: the Overview card at the left (about a fifth of the window, between 240
     * and 320px, scrolling on its own), the Document card in the middle and, while it is open
     * beside them, the lookup panel at the right ({@link #placeLookupPage()}). In a narrow window
     * the lookup panel takes the Document card's place instead.
     */
    private Node invoicePane() {
        documentCard = documentPane();
        documentSlot = new StackPane(documentCard);
        constrainInvoiceColumns(workAreaMain, documentSlot, currentDocument != null, DesktopUi.interfaceZoom().get());
        documentSlot.setMinHeight(0);
        HBox.setHgrow(documentSlot, Priority.ALWAYS);
        invoiceRow = new HBox(DesktopUi.ZONE_GAP, invoiceOverview.node(), documentSlot);
        updateInvoiceRowPadding();
        invoiceRow.setFillHeight(true);
        invoiceRow.setMinSize(0, 0);
        invoiceRow.getStyleClass().add("summary-canvas");
        showSelectedOverview();
        updateOverviewWidth();
        placeLookupPage();
        return invoiceRow;
    }

    /** Keep the card outline clear of the lookup divider. */
    private void updateInvoiceRowPadding() {
        if (invoiceRow == null) {
            return;
        }
        boolean lookupBeside = lookupColumn != null && workAreaSplit != null
            && workAreaSplit.getItems().contains(lookupColumn);
        // 1px, not 0, beside the lookup: the column's last pixel lies under the split's divider and clip,
        // which would cut the right edge of the Document outline.
        double gap = DesktopUi.ZONE_GAP;
        double right = lookupBeside ? 1 : gap;
        invoiceRow.setPadding(new Insets(gap, right, gap, gap));
    }

    private static void describeShortcut(Button button, String help) {
        button.setTooltip(new Tooltip(help));
        button.setAccessibleHelp(help);
    }

    private static void describeButton(Button button, String name, String detail) {
        button.setAccessibleText(name);
        button.setTooltip(new Tooltip(detail == null ? name : detail));
    }

    /**
     * The Document card, with its own tabs: Original PDF (a Factur-X file only), XML and Visualize
     * from XML. A standalone XML has no Original PDF tab and opens on Visualize from XML, which
     * renders when it is opened. Choosing the rendering is the user's own action, so it renders then;
     * nothing renders because an invoice was merely loaded, except the one a standalone XML shows by
     * default. The XML tab carries the XML toolbar (Format, Copy, find, zoom) and a dot while the
     * XML has unsaved edits. A brief visit to XML retains only the current original page.
     */
    private VBox documentPane() {
        pdfNode = pdfPane();
        releaseHiddenPdf.setOnFinished(event -> releasePdfPreview());
        prepareXmlRows.setOnFinished(event -> prepareFirstXmlRows());
        if (xmlNode == null) {
            xmlNode = xmlPane();
        }
        visualizationNode = visualizeInvoicePane();
        ToggleGroup group = new ToggleGroup();
        pdfModeButton = documentModeButton("Original PDF", "Show the Factur-X PDF as it is", DocumentMode.PDF, group);
        xmlModeButton = documentModeButton("XML", "Show and edit the XML", DocumentMode.XML, group);
        renderedModeButton = documentModeButton("Visualize from XML",
            "Show the invoice rendered from its XML", DocumentMode.RENDERED, group);
        group.selectedToggleProperty().addListener((observable, previous, selected) -> {
            if (selected == null) {
                if (previous != null) {
                    previous.setSelected(true);
                }
                return;
            }
            if (!syncingModes) {
                closeFindingCard();
                setDocumentMode((DocumentMode) selected.getUserData());
            }
        });
        documentSwitch = new HBox(pdfModeButton, xmlModeButton, renderedModeButton);
        documentSwitch.getStyleClass().add("document-modes");
        documentSwitch.setAlignment(Pos.CENTER_LEFT);
        // One row always: the tabs at the left; paging and zoom at the right, which folds into a "⋯" menu
        // a control group at a time as the card narrows.
        for (Button control : List.of(previousPageButton, nextPageButton, zoomOutButton, zoomInButton,
            previousVisualizationPageButton, nextVisualizationPageButton, visualizationZoomOutButton,
            visualizationZoomInButton, renderAgainButton, saveVisualizationButton)) {
            control.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        }
        FoldingToolbar header = new FoldingToolbar(documentSwitch);
        documentHeader = header;
        header.setPadding(new Insets(0, 6, 0, 12));
        header.setMinWidth(0);
        header.getStyleClass().add("document-toolbar");
        documentHolder = new StackPane();
        documentHolder.setMinSize(0, 0);
        // Only the toolbar and the document inherit Light's slate palette.
        header.getStyleClass().add("document-pane");
        documentHolder.getStyleClass().add("document-pane");
        validationDrawer.setBody(documentHolder);
        VBox box = new VBox(header, validationDrawer.node());
        VBox.setVgrow(validationDrawer.node(), Priority.ALWAYS);
        box.getStyleClass().addAll("invoice-card", "document-card");
        box.setMinSize(0, 0);
        DesktopUi.coverCorners(box, 16);
        DesktopUi.sheetEdge(box);
        layoutDocumentMode();
        refreshDocumentModes();
        return box;
    }

    /** The right group of the Document card's header for one view: its controls, "⋯" and the folding stages. */
    private record PagingControls(List<Node> controls, MenuButton more, List<FoldingToolbar.Stage> stages) {
    }

    /** A menu item that does what a button does, and is disabled with it. */
    private static MenuItem mirrorItem(Button button, String text) {
        MenuItem item = new MenuItem(text);
        item.setOnAction(event -> button.fire());
        item.disableProperty().bind(button.disableProperty());
        return item;
    }

    /** "Page 4 / 12   100%" as "4 / 12"; any other text (No PDF, Opening…) as it is. */
    static String compactPageLabel(String text) {
        if (text != null && text.startsWith("Page ")) {
            int end = text.indexOf("  ");
            return (end < 0 ? text : text.substring(0, end)).substring("Page ".length());
        }
        return text;
    }

    /**
     * Page label, previous/next and zoom for one view, in the stages the header folds through as the
     * Document card narrows: everything; the arrows in "⋯"; the zoom in "⋯" as well; the label as
     * "4 / 12"; and last "⋯" alone, whose first item states the page and the zoom. {@code permanent}
     * are the items "⋯" always holds, and make it visible at every stage.
     */
    private static PagingControls pagingControls(Label label, Button previous, Button next, Button zoomOut,
        Label zoomLabel, Button zoomIn, MenuButton more, List<MenuItem> permanent) {
        Label compact = new Label();
        compact.getStyleClass().addAll(label.getStyleClass());
        compact.textProperty().bind(javafx.beans.binding.Bindings.createStringBinding(
            () -> compactPageLabel(label.getText()), label.textProperty()));
        // The zoom is the same "− 100% +" stepper as the XML editor's text size, in the same place.
        HBox zoomStepper = new HBox(2, zoomOut, zoomLabel, zoomIn);
        zoomStepper.setAlignment(Pos.CENTER_LEFT);
        MenuItem status = new MenuItem();
        status.textProperty().bind(javafx.beans.binding.Bindings.concat(
            label.textProperty(), "   ", zoomLabel.textProperty()));
        status.setDisable(true);
        MenuItem previousItem = mirrorItem(previous, "Previous page");
        MenuItem nextItem = mirrorItem(next, "Next page");
        MenuItem zoomOutItem = mirrorItem(zoomOut, "Zoom out");
        MenuItem zoomInItem = mirrorItem(zoomIn, "Zoom in");
        boolean always = !permanent.isEmpty();
        List<Node> all = new ArrayList<>(List.of(label, compact, previous, next, zoomStepper, more));
        List<Node> full = new ArrayList<>(List.of(label, previous, next, zoomStepper));
        List<Node> noArrows = new ArrayList<>(List.of(label, zoomStepper, more));
        List<FoldingToolbar.Stage> stages = new ArrayList<>();
        if (always) {
            full.add(more);
        }
        stages.add(new FoldingToolbar.Stage(full, FoldingToolbar.menu(List.of(), permanent)));
        stages.add(new FoldingToolbar.Stage(noArrows,
            FoldingToolbar.menu(List.of(previousItem, nextItem), permanent)));
        List<MenuItem> navigation = List.of(previousItem, nextItem, zoomOutItem, zoomInItem);
        stages.add(new FoldingToolbar.Stage(List.of(label, more), FoldingToolbar.menu(navigation, permanent)));
        stages.add(new FoldingToolbar.Stage(List.of(compact, more), FoldingToolbar.menu(navigation, permanent)));
        List<MenuItem> everything = new ArrayList<>();
        everything.add(status);
        everything.add(new SeparatorMenuItem());
        everything.addAll(navigation);
        stages.add(new FoldingToolbar.Stage(List.of(more), FoldingToolbar.menu(everything, permanent)));
        return new PagingControls(all, more, stages);
    }

    private PagingControls pdfPaging() {
        if (pdfPaging == null) {
            pdfPaging = pagingControls(pageLabel, previousPageButton, nextPageButton, zoomOutButton,
                pdfZoomLabel, zoomInButton, FoldingToolbar.moreButton("More page controls", "Page and zoom controls"), List.of());
        }
        return pdfPaging;
    }

    /** The rendering's group; its "⋯" also holds Render again and Save PDF as, whatever the width. */
    private PagingControls visualizationPaging() {
        if (visualizationPaging == null) {
            MenuItem renderAgain = new MenuItem(renderAgainButton.getText());
            renderAgain.setOnAction(event -> renderAgainButton.fire());
            renderAgain.disableProperty().bind(renderAgainButton.disableProperty());
            renderAgain.visibleProperty().bind(renderAgainButton.visibleProperty());
            MenuItem saveAs = new MenuItem(saveVisualizationButton.getText());
            saveAs.setOnAction(event -> saveVisualizationButton.fire());
            saveAs.disableProperty().bind(saveVisualizationButton.disableProperty());
            visualizationPaging = pagingControls(visualizationPageLabel, previousVisualizationPageButton,
                nextVisualizationPageButton, visualizationZoomOutButton, visualizationZoomLabel, visualizationZoomInButton,
                FoldingToolbar.moreButton("More document actions", "Render again, Save PDF as"), List.of(renderAgain, saveAs));
        }
        return visualizationPaging;
    }
    private ToggleButton documentModeButton(String text, String description, DocumentMode mode, ToggleGroup group) {
        ToggleButton button = new ToggleButton(text);
        button.setToggleGroup(group);
        button.setUserData(mode);
        button.setAccessibleText(text);
        button.setTooltip(new Tooltip(description));
        button.getStyleClass().add("document-mode");
        FocusKeeper.tag(button, "document-mode-" + mode.name().toLowerCase(java.util.Locale.ROOT));
        return button;
    }

    /** The user chose a Document card tab: show it, and render what it needs. */
    private void setDocumentMode(DocumentMode mode) {
        documentMode = mode;
        rememberDocumentMode();
        if (documentHolder == null) {
            return;
        }
        layoutDocumentMode();
        showDocumentMode(true);
    }

    /** Each document keeps its own Document card tab while another one is selected. */
    private void rememberDocumentMode() {
        if (selectedOutput == null) {
            sourceDocumentMode = documentMode;
        } else {
            selectedOutput.mode = documentMode;
        }
    }

    /** The XML the XML tab shows: the opened invoice's, or the selected output's. */
    private Node selectedXmlNode() {
        return selectedOutput == null ? xmlNode : selectedOutput.xmlBox;
    }

    /** Prepare the first screen of RichTextFX cells in small groups while the PDF is in view.
     * Detach after preparation so the first real layout refreshes CSS for the visible editor. */
    private void prepareFirstXmlRows() {
        if (currentDocument == null || selectedOutput != null || documentMode == DocumentMode.XML
            || documentHolder.getWidth() <= 0 || documentHolder.getScene() == null) {
            return;
        }
        if (xmlNode.getParent() == null) {
            setShown(xmlNode, false);
            documentHolder.getChildren().add(xmlNode);
        }
        double height = documentHolder.getHeight();
        if (height > xmlNode.getHeight()) {
            xmlNode.resize(documentHolder.getWidth(), Math.min(height, xmlNode.getHeight() + 96));
            xmlNode.layout();
            if (xmlNode.getHeight() < height) {
                prepareXmlRows.playFromStart();
            } else {
                documentHolder.getChildren().remove(xmlNode);
            }
        }
    }

    private void layoutDocumentMode() {
        syncingModes = true;
        try {
            (switch (documentMode) {
                case PDF -> pdfModeButton;
                case XML -> xmlModeButton;
                case RENDERED -> renderedModeButton;
            }).setSelected(true);
        } finally {
            syncingModes = false;
        }
        // The toolbar row shows the view controls of the view on screen, the zoom always last at the right:
        // the PDF views' page and zoom; for the XML, Format, Copy, Find and the text size.
        switch (documentMode) {
            case PDF -> {
                PagingControls paging = pdfPaging();
                documentHeader.setStages(paging.controls(), paging.more(), paging.stages());
            }
            case XML -> {
                XmlEditorPane.ViewControls text = XmlEditorPane.viewControls(selectedXmlNode());
                if (text == null) {
                    documentHeader.setStages(List.of(), null, List.of());
                } else {
                    documentHeader.setStages(text.controls(), text.more(), text.stages());
                }
            }
            case RENDERED -> {
                PagingControls paging = visualizationPaging();
                documentHeader.setStages(paging.controls(), paging.more(), paging.stages());
            }
        }
        prepareXmlRows.stop();
        // Detach inactive editors. RichTextFX can then resolve styles for the current layout
        // when the editor returns, including after resizing or opening the lookup panel.
        Node active = switch (documentMode) {
            case PDF -> pdfNode;
            case XML -> selectedXmlNode();
            case RENDERED -> visualizationNode;
        };
        if (documentHolder.getChildren().size() != 1 || documentHolder.getChildren().getFirst() != active) {
            documentHolder.getChildren().setAll(active);
        }
        setShown(xmlNode, true);
    }

    /**
     * Renders what the current view needs and frees what it does not. The
     * rendering from the XML is produced only when the user chose it
     * ({@code userAction}); otherwise its empty state offers the button.
     */
    private void showDocumentMode(boolean userAction) {
        if (documentHolder == null) {
            return;
        }
        releaseHiddenPdf.stop();
        if (documentMode == DocumentMode.XML) {
            if (selectedOutput == null && currentPdf != null && pdfStack.hasPages()) {
                // A quick comparison can return to the same page without reopening the file.
                pdfStack.suspend();
                releaseHiddenPdf.playFromStart();
            } else {
                releasePdfPreview();
            }
            releaseVisualizationPreview();
            return;
        }
        if (documentMode == DocumentMode.PDF) {
            pdfStack.resume();
            if (currentPdf == null && !pdfRendering && currentDocument != null && currentDocument.hasPdfView()) {
                renderCurrentPage();
            }
            releaseVisualizationPreview();
            return;
        }
        releasePdfPreview();
        if (visualizationPdfBytes == null) {
            if (userAction && currentDocument != null && !busy && serviceReady.get()
                && (selectedOutput != null || !currentXmlCdar)) {
                visualizeXmlIntoPdf();
            }
        } else if (visualizationPdf == null && !visualizationRendering) {
            renderVisualizationPage();
        }
    }

    /**
     * Which tabs the selected document allows. A Factur-X file has Original PDF; a standalone XML
     * and every generated output do not, and the rendering is then the first view of a standalone XML.
     */
    private void refreshDocumentModes() {
        if (pdfModeButton == null) {
            return;
        }
        boolean hasDocument = currentDocument != null;
        boolean hasPdf = hasDocument && selectedOutput == null && currentDocument.hasPdfView();
        boolean engineReady = serviceReady.get() && service != null;
        boolean canRender = hasDocument && engineReady && (selectedOutput != null || !currentXmlCdar);
        pdfModeButton.setVisible(hasPdf);
        pdfModeButton.setManaged(hasPdf);
        xmlModeButton.setDisable(!hasDocument);
        renderedModeButton.setDisable(!canRender);
        DocumentMode fallback = documentMode;
        if (documentMode == DocumentMode.PDF && !hasPdf && hasDocument) {
            fallback = canRender ? DocumentMode.RENDERED : DocumentMode.XML;
        } else if (documentMode == DocumentMode.RENDERED && !canRender && hasDocument) {
            fallback = hasPdf ? DocumentMode.PDF : DocumentMode.XML;
        }
        if (fallback != documentMode) {
            documentMode = fallback;
            rememberDocumentMode();
            layoutDocumentMode();
            showDocumentMode(false);
        }
    }

    private VBox pdfPane() {
        initializePdfControls();
        describeButton(previousPageButton, "Previous page", "Show the previous PDF page");
        describeButton(nextPageButton, "Next page", "Show the next PDF page");
        describeButton(zoomOutButton, "Zoom out", "Zoom out the PDF page");
        describeButton(zoomInButton, "Zoom in", "Zoom in the PDF page");
        previousPageButton.setOnAction(event -> changePage(-1));
        nextPageButton.setOnAction(event -> changePage(1));
        zoomOutButton.setOnAction(event -> changeZoom(-0.1));
        zoomInButton.setOnAction(event -> changeZoom(0.1));

        // The paging and zoom controls sit in the Document card's one toolbar row (documentPane).
        pageLabel.getStyleClass().add("toolbar-status");

        VBox box = new VBox(pdfStack.scrollPane());
        VBox.setVgrow(pdfStack.scrollPane(), Priority.ALWAYS);
        box.getStyleClass().add("content-pane");
        // The commands were refreshed before this lazily built card had its controls.
        refreshPdfButtons();
        return box;
    }

    private void initializePdfControls() {
        if (pdfStack != null) {
            return;
        }
        pdfStack = new PdfPageStack(backgroundExecutor, () -> pdfRenderTarget(pdfStack.scrollPane()));
        pdfStack.setOnPageChanged(page -> {
            currentPage = page;
            updatePageLabel();
            refreshPdfButtons();
        });
        pdfStack.setOnRendered(heapRelease::workFinished);
        followOutputScale(pdfStack);
        pdfStack.setOnFailure(failure -> status("Could not render a PDF page: " + failure.getMessage()));
        pageLabel = new Label("No PDF");
    }

    private VBox xmlPane() {
        initializeXmlControls();
        // Save beside the edits: the same command as File > Save changes and Ctrl+S, enabled while there
        // are unsaved changes.
        Button saveXmlButton = DesktopUi.quietTextButton(DesktopUi.SAVE_ICON, "Save", "Save changes");
        saveXmlButton.setOnAction(event -> fireIfEnabled(saveButton));
        saveXmlButton.disableProperty().bind(saveButton.disableProperty());
        saveXmlButton.setTooltip(new Tooltip("Save changes to the current file (" + SAVE_SHORTCUT.getDisplayText() + ")"));
        Button formatButton = DesktopUi.quietTextButton(DesktopUi.FORMAT_ICON, "Pretty print", "Pretty print XML");
        formatButton.setOnAction(event -> formatXml());
        // Save as lives in the File menu and on Ctrl+Shift+S, not on this toolbar; the button stays as
        // the one command both of them fire (it is not shown).
        saveAsButton.setOnAction(event -> saveSelectedDocumentAs());
        Button copyXmlButton = DesktopUi.quietTextButton(DesktopUi.COPY_ICON, "Copy", "Copy XML");
        copyXmlButton.setOnAction(event -> {
            copyToClipboard(xmlEditor.getText());
            status("XML copied to the clipboard.");
        });
        copyXmlButton.setTooltip(new Tooltip("Copy the whole XML to the clipboard"));

        // plainTextChanges, not textProperty: a listener on the text property
        // rebuilds the whole document string on every keystroke.
        findingOverlay = new FindingCardOverlay(xmlEditor);
        findingOverlay.setOnClose(this::closeFindingFromCard);
        findingOverlay.setOnCopy(validationScreen::copyActive);
        XmlFolding folding = XmlFolding.of(xmlEditor);
        folding.setOnRefused(this::status);
        folding.setOnHidden(() -> {
            if (findingOverlay.isHiddenBy(folding)) {
                closeFindingCard();
            }
        });
        xmlEditor.plainTextChanges().subscribe(change -> {
            xmlEdits.changed(change);
            mainXmlSaved.edited();
            closeFindingCardOnEdit(change.getPosition());
            if (!loadingXml) {
                if (currentPdf != null && documentMode != DocumentMode.PDF) {
                    releasePdfPreview();
                }
                boolean syntaxWasKnown = currentXmlCdar || currentXmlCii || currentXmlUbl;
                currentXmlCdar = false;
                currentXmlCii = false;
                currentXmlUbl = false;
                markEdited(syntaxWasKnown);
                scheduleXmlEditorRefresh();
            }
        });

        VBox box = XmlEditorPane.create(xmlEditor, xmlFindBar, xmlEditorZoom, XML_EDITOR_HELP, null,
            List.of(saveXmlButton, formatButton, copyXmlButton), List.of(), findingOverlay);
        box.addEventFilter(KeyEvent.KEY_PRESSED, this::handleXmlShortcut);
        box.addEventFilter(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.F8 && !event.isShortcutDown() && !event.isAltDown()
                && !validationScreen.reportedIssues().isEmpty()) {
                validationScreen.activateRelative(event.isShiftDown() ? -1 : 1);
                event.consume();
            }
        });
        xmlGutter = new XmlGutterMarks(xmlEditor);
        return box;
    }

    private void initializeXmlControls() {
        if (xmlEditor != null) {
            return;
        }
        xmlEditor = new AccessibleCodeArea("Invoice XML");
        XmlEditorMenu.install(xmlEditor, this::lookUpXmlText);
        xmlFindBar = new XmlFindBar(xmlEditor);
        watchFindSpace(xmlFindBar, xmlEditor);
        mainXmlSaved = new UnsavedText(xmlEditor::getLength, xmlEditor::getText);
        xmlEditPause.setOnFinished(event -> startXmlEditorRefresh());
    }

    /**
     * Each Convert item says in words why it cannot run for the XML that is open;
     * the reason is part of its text so a screen reader reads it with the item.
     */
    private void refreshConversionNotes() {
        boolean hasDocument = currentDocument != null;
        boolean engineReady = serviceReady.get() && service != null;
        // Convert follows the selected document, as Validate and Save do.
        boolean cdar = selectedOutput == null && currentXmlCdar;
        String syntax = hasDocument ? selectedXmlSyntax() : null;
        boolean ubl = "UBL".equals(syntax);
        boolean cii = "CII".equals(syntax);
        String shown = selectedOutput == null ? "the open XML" : "this output";
        String cdarNote = cdar ? "not available for a CDAR message" : null;
        String ublReason = !hasDocument ? "open an invoice first" : cdarNote != null ? cdarNote
            : ubl ? null
            : cii ? shown + " is CII; available when it is UBL"
            : "available when the XML is UBL";
        String ciiReason = !hasDocument ? "open an invoice first" : cdarNote != null ? cdarNote
            : cii ? null
            : ubl ? shown + " is UBL; available when it is CII"
            : "available when the XML is CII";
        describeConvertItem(ublToCiiItem, "UBL to CII", ublReason, busy || !engineReady);
        describeConvertItem(ciiToUblItem, "CII to UBL", ciiReason, busy || !engineReady);
        String facturxReason = !hasDocument ? "open an invoice first" : cdarNote != null ? cdarNote
            : selectedOutput == null && currentDocument.sourceType() == InvoiceSourceType.PDF
                ? "this invoice is a hybrid PDF already"
            : ubl || cii ? null : "available when the XML is CII or UBL";
        describeConvertItem(toFacturxItem, "To Factur-X / ZUGFeRD PDF", facturxReason, busy || !engineReady);
        describeConvertItem(toXRechnungPdfItem, "To ZUGFeRD XRECHNUNG PDF", facturxReason, busy || !engineReady);
        convertMenu.setDisable(busy || !engineReady || !hasDocument);
    }

    private static void describeConvertItem(MenuItem item, String name, String reason, boolean blocked) {
        item.setText(reason == null ? name : name + " \u2014 " + reason);
        item.setUserData(reason);
        item.setDisable(reason != null || blocked);
    }

    private VBox visualizeInvoicePane() {
        initializeVisualizationControls();
        describeButton(previousVisualizationPageButton, "Previous page",
            "Show the previous page of the visualization");
        describeButton(nextVisualizationPageButton, "Next page", "Show the next page of the visualization");
        describeButton(visualizationZoomOutButton, "Zoom out", "Zoom out the visualization");
        describeButton(visualizationZoomInButton, "Zoom in", "Zoom in the visualization");
        previousVisualizationPageButton.setOnAction(event -> changeVisualizationPage(-1));
        nextVisualizationPageButton.setOnAction(event -> changeVisualizationPage(1));
        visualizationZoomOutButton.setOnAction(event -> changeVisualizationZoom(-0.1));
        visualizationZoomInButton.setOnAction(event -> changeVisualizationZoom(0.1));
        renderAgainButton.setOnAction(event -> visualizeXmlIntoPdf());
        renderAgainButton.setTooltip(new Tooltip("Render the invoice again from the XML as it is now"));
        renderAgainButton.visibleProperty().bind(visualizationAvailable);
        renderAgainButton.managedProperty().bind(visualizationAvailable);
        saveVisualizationButton.setOnAction(event -> saveVisualizationAs());
        saveVisualizationButton.setTooltip(new Tooltip("Save the generated PDF visualization to a new file"));

        // Its controls sit in the Document card's one toolbar row (documentPane).
        visualizationPageLabel.getStyleClass().add("toolbar-status");

        visualizeEmptyStateButton.setOnAction(event -> visualizeXmlIntoPdf());
        visualizeEmptyStateButton.getStyleClass().add("tab-empty-state-button");
        visualizeEmptyStateButton.visibleProperty().bind(visualizationAvailable.not());
        visualizeEmptyStateButton.managedProperty().bind(visualizeEmptyStateButton.visibleProperty());

        StackPane preview = new StackPane(visualizationStack.scrollPane(), visualizeEmptyStateButton);
        StackPane.setAlignment(visualizeEmptyStateButton, Pos.CENTER);
        VBox box = new VBox(preview);
        VBox.setVgrow(preview, Priority.ALWAYS);
        box.getStyleClass().add("content-pane");
        // The commands were refreshed before this lazily built card had its controls.
        refreshVisualizationButtons();
        return box;
    }

    private void initializeVisualizationControls() {
        if (visualizationStack != null) {
            return;
        }
        visualizationStack = new PdfPageStack(backgroundExecutor,
            () -> pdfRenderTarget(visualizationStack.scrollPane()));
        visualizationStack.setOnPageChanged(page -> {
            visualizationCurrentPage = page;
            updateVisualizationLabel();
            refreshVisualizationButtons();
        });
        visualizationStack.setOnRendered(heapRelease::workFinished);
        followOutputScale(visualizationStack);
        visualizationStack.setOnFailure(failure ->
            status("Could not render a visualization page: " + failure.getMessage()));
        visualizationPageLabel = new Label("No preview");
    }

    private void handleXmlShortcut(KeyEvent event) {
        if (SAVE_SHORTCUT.match(event)) {
            if (!refusedWhileBusy() && !saveButton.isDisabled()) {
                saveInvoice();
            }
            event.consume();
        }
    }

    private HBox statusBar() {
        statusMessage.setAlignment(Pos.CENTER_LEFT);
        statusMessage.getChildren().setAll(statusLabel);
        statusMessage.getStyleClass().add("status-announcer");
        statusMessage.setAccessibleRole(AccessibleRole.TEXT);
        assistiveTabStop(statusMessage);
        statusMessage.addEventHandler(KeyEvent.KEY_PRESSED, event -> {
            if (event.getCode() == KeyCode.ESCAPE && returnFocusFromStatus()) {
                event.consume();
            }
        });
        statusMessage.setMinWidth(0);
        HBox.setHgrow(statusMessage, Priority.ALWAYS);
        HBox bar = new HBox(8, statusMessage);
        bar.setAlignment(Pos.CENTER_LEFT);
        statusLabel.setAlignment(Pos.CENTER_RIGHT);
        bar.setPadding(new Insets(0, DesktopUi.ZONE_GAP, 0, DesktopUi.ZONE_GAP));
        bar.getStyleClass().add("status-bar");
        statusLabel.getStyleClass().add("status-message");
        return bar;
    }

    private double initialWidth(Rectangle2D bounds) {
        double width = Math.max(MIN_WINDOW_WIDTH, Math.min(INITIAL_WINDOW_WIDTH, bounds.getWidth() * 0.92));
        return Math.min(width, Math.max(360, bounds.getWidth() - 16));
    }

    private double initialHeight(Rectangle2D bounds) {
        double height = Math.max(MIN_WINDOW_HEIGHT, Math.min(INITIAL_WINDOW_HEIGHT, bounds.getHeight() * 0.88));
        return Math.min(height, Math.max(320, bounds.getHeight() - 48));
    }

    private void keepStageInsideScreen() {
        Rectangle2D bounds = Screen.getScreensForRectangle(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight())
            .stream()
            .findFirst()
            .orElse(Screen.getPrimary())
            .getVisualBounds();
        double width = Math.min(stage.getWidth(), bounds.getWidth());
        double height = Math.min(stage.getHeight(), bounds.getHeight());
        stage.setWidth(width);
        stage.setHeight(height);
        stage.setX(clamp(stage.getX(), bounds.getMinX(), bounds.getMaxX() - width));
        stage.setY(clamp(stage.getY(), bounds.getMinY(), bounds.getMaxY() - height));
    }

    private void openInvoice() {
        openInvoice(null);
    }

    /**
     * Opens {@code requested}, or asks for a file when it is null. The path comes from the command
     * line (Windows "Open with" and double-click pass the file as the first argument).
     */
    private void openInvoice(Path requested) {
        openInvoice(requested, () -> { });
    }

    /** Runs {@code action} now, or after the work that is running unless the user cancels that. */
    private void whenIdle(Runnable action) {
        if (busy) {
            afterWork = action;
        } else {
            action.run();
        }
    }

    /** As {@link #openInvoice(Path)}; {@code afterwards} runs once the invoice is open and other work may start. */
    private void openInvoice(Path requested, Runnable afterwards) {
        // While the engine still starts, the user can already choose the file.
        if (refusedWhileBusy() || serviceInitializationFailure != null && !ensureServiceReady(null)) {
            return;
        }
        if (!confirmDiscardUnsavedDocuments("Opening another invoice")) {
            return;
        }

        Path invoicePath = requested;
        if (invoicePath == null) {
            FileChooser chooser = new FileChooser();
            chooser.setTitle("Open invoice");
            chooser.getExtensionFilters().setAll(
                new FileChooser.ExtensionFilter("Invoice files", "*.pdf", "*.xml"),
                new FileChooser.ExtensionFilter("PDF files", "*.pdf"),
                new FileChooser.ExtensionFilter("XML files", "*.xml")
            );
            Path lastDirectory = lastOpenDirectory();
            if (lastDirectory != null) {
                chooser.setInitialDirectory(lastDirectory.toFile());
            }
            // A command that waits for the engine keeps waiting while the user chooses; a chosen file replaces it.
            Runnable waiting = pendingServiceAction.getAndSet(null);
            var file = chooser.showOpenDialog(stage);
            if (file == null) {
                if (waiting != null && ensureServiceReady(waiting)) {
                    waiting.run();
                }
                return;
            }
            invoicePath = file.toPath();
        }

        // No RichTextFX editor, toolbar or invoice layout is needed on an idle Start screen.
        prepareInvoiceWhileOpening();
        Path openPath = invoicePath;
        if (!ensureServiceReady(() -> openInvoice(openPath, afterwards))) {
            return;
        }
        String fileName = openPath.getFileName().toString();
        boolean fromHistory = requested != null && recentInvoices.paths().contains(requested);
        runCancellableWork(
            "Opening " + fileName + "...",
            "Open failed",
            () -> {
                if (fromHistory && Files.notExists(openPath)) {
                    throw new java.nio.file.NoSuchFileException(openPath.toString());
                }
                return openDocument(openPath);
            },
            loaded -> {
                rememberLastOpenDirectory(openPath.getParent());
                applyLoadedDocument(loaded);
                announce("Opened " + fileName + "." + automaticProfileNote);
                // A standalone XML draws its page first (applyLoadedDocument queued that).
                FacturxDocument opened = currentDocument;
                Runnable next = () -> {
                    if (currentDocument == opened) {
                        afterwards.run();
                    }
                };
                if (followUp == null) {
                    followWork(next);
                } else {
                    Platform.runLater(() -> {
                        if (!cancelRequested) {
                            whenIdle(next);
                        }
                    });
                }
            },
            failure -> {
                if (fromHistory && failure instanceof java.nio.file.NoSuchFileException) {
                    recentInvoices.remove(openPath);
                    announce("Cannot find " + fileName + ". Removed from recent files.");
                } else {
                    showError("Open failed", failure);
                }
            });
    }

    /**
     * Opens the invoice named on the command line, if any: the first unnamed argument that is an
     * existing .pdf or .xml file (see {@link CommandLineInvoice} for names with characters the
     * Windows code page lacks). An invoice argument that names no file is reported; any other
     * argument is ignored, so the window still opens empty.
     */
    private void openInvoiceFromCommandLine() {
        CommandLineInvoice.Result found = CommandLineInvoice.find(getParameters().getUnnamed());
        if (found.invoice().isPresent()) {
            Path path = found.invoice().get();
            Platform.runLater(() -> openInvoice(path));
            return;
        }
        found.notFound().ifPresent(argument -> Platform.runLater(() -> showError("Open failed",
            "The file named on the command line was not found: " + argument)));
    }

    private Path lastOpenDirectory() {
        String stored;
        try {
            stored = USER_PREFERENCES.get(LAST_OPEN_DIRECTORY_KEY, null);
        } catch (SecurityException ignored) {
            return null;
        }
        if (stored == null || stored.isBlank()) {
            return null;
        }
        try {
            Path directory = Path.of(stored).toAbsolutePath().normalize();
            return Files.isDirectory(directory) && Files.isReadable(directory) ? directory : null;
        } catch (InvalidPathException | SecurityException ignored) {
            return null;
        }
    }

    private void rememberLastOpenDirectory(Path directory) {
        if (directory == null) {
            return;
        }
        try {
            Path normalized = directory.toAbsolutePath().normalize();
            if (normalized.toString().length() <= Preferences.MAX_VALUE_LENGTH) {
                USER_PREFERENCES.put(LAST_OPEN_DIRECTORY_KEY, normalized.toString());
            }
        } catch (InvalidPathException | SecurityException ignored) {
            // A chooser preference must never prevent opening an invoice.
        }
    }

    private LoadedDocument openDocument(Path path) {
        if (!isPdfPath(path)) {
            // One parse serves both the document summary and the editor analysis.
            OpenedXmlInvoice opened = service().openXmlWithAnalysis(path);
            return prepareLoadedDocument(opened.document(), opened.analysis());
        }
        return prepareLoadedDocument(inspectPdf(path));
    }

    private static boolean isPdfPath(Path path) {
        return path.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".pdf");
    }

    private FacturxDocument inspectPdf(Path path) {
        String fileName = path.getFileName().toString();
        WorkerRequest request = new WorkerRequest(
            WorkerOperation.INSPECT_PDF,
            new byte[0],
            null,
            fileName,
            fileName,
            ValidationProfile.DEFAULT);
        return WorkerResultAdapter.openedPdf(workerClient.execute(request, path), path);
    }

    private LoadedDocument prepareLoadedDocument(FacturxDocument document) {
        return prepareLoadedDocument(document, null);
    }

    /** The PDF preview is not loaded here: the PDF tab loads it when it is shown. */
    private LoadedDocument prepareLoadedDocument(FacturxDocument document, XmlInvoiceAnalysis knownAnalysis) {
        XmlInvoiceAnalysis analysis = knownAnalysis != null
            ? knownAnalysis
            : service().analyzeXml(document.originalXml());
        String peppolDocumentType = peppolService.determineDocumentTypeIdentifier(
            document, analysis.peppolDocumentType());
        // The analysis already holds the process of a standalone XML; a PDF has none by design.
        String peppolProcess = document.sourceType() == InvoiceSourceType.PDF ? "" : analysis.peppolProcess();
        return new LoadedDocument(document, analysis, peppolDocumentType, peppolProcess);
    }

    private void applyLoadedDocument(LoadedDocument loaded) {
        applyLoadedDocument(loaded, DocumentReload.OPEN);
    }

    private void applyLoadedDocument(LoadedDocument loaded, DocumentReload reload) {
        FacturxDocument document = loaded.document();
        automaticProfileNote = "";
        materializeInvoicePage();
        if (!reload.keepsGeneratedTabs()) {
            closeGeneratedXmlTabs();
        }
        closeCurrentPdf();
        currentDocument = document;
        recentInvoices.remember(document.sourcePath());
        updateStageTitle();
        invoiceEndpoints = loaded.analysis().peppolEndpoints();
        invoiceParties = loaded.analysis().parties();
        invoiceDocumentType = loaded.peppolDocumentType();
        invoiceProcess = loaded.peppolProcess() == null ? "" : loaded.peppolProcess();
        participantLookupScreen.invoiceChanged();
        invoiceOverview.setActiveParty(null);
        updateSummary(document.summary());
        currentXmlCdar = loaded.analysis().cdar();
        currentXmlCii = loaded.analysis().cii();
        currentXmlUbl = loaded.analysis().ubl();
        chosenRuleSetVersion = "";
        sourceValidation = DocumentValidation.NONE;
        refreshValidateSplit();
        validationScreen.setNotRun();

        loadingXml = true;
        setXmlEditorText(document.originalXmlText());
        forgetXmlEditorHistory();
        // The editor can normalize the text it was given (line endings); compare later edits with what it holds.
        mainXmlSaved.setSaved(xmlEditor.getText());
        resetXmlEditorToStart();
        loadingXml = false;
        selectFranceCtcForCdar();

        currentPage = 0;
        pdfPosition = null;
        pageCount = document.pdfPageCount();
        zoom = 1.0;
        if (document.hasPdfView()) {
            if (pdfStack != null) {
                pdfStack.release();
            }
            setPageAndZoom(pageLabel, pdfZoomLabel, 0, pageCount, zoom);
        } else {
            if (pdfStack != null) {
                pdfStack.release();
            }
            if (pageLabel != null) {
                pageLabel.setText("No PDF");
            }
        }
        // A successful open starts the user on the opened invoice, regardless of which document and tab
        // were showing for the previous one. A Factur-X file shows its PDF; a standalone XML shows its
        // rendering, produced as soon as the work that opened it has finished.
        sourceDocumentMode = document.hasPdfView() ? DocumentMode.PDF : DocumentMode.RENDERED;
        documentMode = sourceDocumentMode;
        selectDocument(null);
        sourceVisualization.bytes = null;
        clearVisualization();
        refreshDocumentRow();
        refreshDocumentState();
        refreshCommandState();
        if (documentHolder != null) {
            layoutDocumentMode();
            showDocumentMode(false);
            if (!document.hasPdfView()) {
                followWork(() -> {
                    if (currentDocument == document && documentMode == DocumentMode.RENDERED && !busy
                        && selectedOutput == null && visualizationPdfBytes == null && !currentXmlCdar
                        && serviceReady.get()) {
                        visualizeXmlIntoPdf();
                    }
                });
            }
        }
        if (xmlNode != null && xmlNode.getHeight() == 0) {
            prepareXmlRows.playFromStart();
        }
        sourceTabButton.requestFocus();
    }

    private void closeGeneratedXmlTabs() {
        for (GeneratedXmlTabState state : generatedXmlTabs) {
            state.highlightPause.stop();
            state.highlighting.cancel();
        }
        generatedXmlTabs.clear();
        if (documentTabs != null) {
            documentTabs.getChildren().clear();
        }
        if (selectedOutput != null) {
            selectDocument(null);
        }
    }

    /**
     * Runs on every keystroke, so it refreshes the commands only when an edit
     * can change them: the unsaved state flipped, or the XML's syntax was known
     * and is now waiting for the next analysis.
     */
    private void markEdited(boolean syntaxWasKnown) {
        if (currentDocument == null) {
            return;
        }
        boolean unsaved = hasUnsavedChanges();
        // Every edit makes the report out of date, even one that brings the text back to the saved file:
        // the report describes the text that was validated, not the file on disk.
        markDocumentOutdated(null, "XML changed");
        invalidateVisualization(null);
        refreshDocumentState();
        if (syntaxWasKnown || unsaved != commandStateUnsaved) {
            refreshCommandState();
        }
    }

    private void validateEditedXml() {
        if (stopping.get() || currentDocument == null) {
            return;
        }
        // The selected document is validated: the opened invoice, or a converted output as standalone XML.
        GeneratedXmlTabState target = selectedOutput;
        ValidationProfile profile = selectedValidationProfile();
        String version = chosenRuleSetVersion;
        byte[] validatedBytes = target == null ? currentXmlBytes() : target.currentXmlBytes();
        ValidationRequest request = target == null
            ? new ValidationRequest(currentDocument, validatedBytes, hasUnsavedChanges(), profile, version)
            : null;
        String outputSystemId = target == null ? null : selectedXmlSourceName(currentDocument);
        ValidationLocations locations = new ValidationLocations(new String(validatedBytes, StandardCharsets.UTF_8));
        String subject = target == null ? "" : target.title + ": ";
        Node startFocus = scene.getFocusOwner();
        if (!busy) {
            validationDrawer.setValidating(true);
            busyPanel.setMaxSize(Region.USE_PREF_SIZE, Region.USE_PREF_SIZE);
            busyOverlay.getStyleClass().add("validation-running");
        }
        runCancellableWork(
            target == null ? "Validating invoice..." : "Validating " + target.title + "...",
            "Validation failed",
            () -> target == null
                ? validationReport(request)
                : xmlValidationReportForDisplay(validatedBytes, outputSystemId, null, profile, version),
            report -> {
                java.time.LocalTime time = java.time.LocalTime.now();
                String finished = subject + ValidationUiPresentation.displayLabel(profile) + " validation finished: "
                    + ValidationUiPresentation.summary(report) + ".";
                if (selectedOutput != target) {
                    // The user selected another document meanwhile: the report belongs to the one validated.
                    storeValidation(target, new DocumentValidation(
                        ValidationScreen.Snapshot.result(report, profile, locations), time, version));
                    validationStatus(finished, report);
                    return;
                }
                boolean announce = userStillWhereValidationStarted(target, startFocus);
                lastValidationTime = time;
                validationScreen.setLocations(locations);
                validationScreen.setReport(report, profile);
                validationStatus(finished, report);
                revealValidationResult(announce);
            },
            failure -> {
                // A validator that could not run produced no verdict: show that,
                // never the previous report and never "Validation failed".
                if (selectedOutput != target) {
                    DesktopDialogs.ErrorText text = DesktopDialogs.describe("Validation", failure);
                    storeValidation(target, new DocumentValidation(
                        ValidationScreen.Snapshot.couldNotRun(text.summary(), text.technical()),
                        java.time.LocalTime.now(), version));
                    status(subject + "Validation could not run: " + text.summary());
                    return;
                }
                boolean announce = userStillWhereValidationStarted(target, startFocus);
                lastValidationTime = java.time.LocalTime.now();
                showValidationCouldNotRun(failure);
                revealValidationResult(announce);
            });
    }

    /** An edit to {@code document} (null: the opened invoice) makes its report out of date. */
    private void markDocumentOutdated(GeneratedXmlTabState document, String reason) {
        if (selectedOutput == document) {
            validationScreen.markOutdated(reason);
        } else if (document == null) {
            sourceValidation = sourceValidation.outdated(reason);
        } else {
            document.validation = document.validation.outdated(reason);
        }
    }

    /**
     * An edit to {@code document} (null: the opened invoice) makes its rendering describe old XML: drop it,
     * so Visualize from XML renders the XML as it is now and Save PDF as never exports an older version.
     */
    private void invalidateVisualization(GeneratedXmlTabState document) {
        if (selectedOutput == document) {
            if (visualizationPdfBytes != null) {
                clearVisualization();
                refreshVisualizationButtons();
            }
        } else if (document == null) {
            sourceVisualization.bytes = null;
        } else {
            document.visualization.bytes = null;
        }
    }

    /** Keeps a validation for a document that is not selected; it shows when that document is selected again. */
    private void storeValidation(GeneratedXmlTabState document, DocumentValidation validation) {
        if (document == null) {
            sourceValidation = validation;
        } else if (generatedXmlTabs.contains(document)) {
            document.validation = validation;
        }
    }

    /**
     * True when nothing but the busy overlay has taken focus since the run
     * started: same window focus, same tab, and focus still on the control that
     * had it (or on the overlay's Cancel button, or nowhere).
     */
    private boolean userStillWhereValidationStarted(GeneratedXmlTabState startOutput, Node startFocus) {
        Node owner = scene.getFocusOwner();
        return ValidationUiPresentation.shouldFocusVerdict(
            stage.isFocused(),
            selectedOutput == startOutput,
            owner == null || owner == startFocus || owner == busyCancelButton);
    }

    private boolean lookupCoversDrawer() {
        return lookupOpen && documentSlot != null && documentSlot.getChildren().contains(lookupPageNode);
    }

    private void revealValidationResult(boolean focus) {
        if (stopping.get() || validationDrawer == null) {
            return;
        }
        boolean covered = lookupCoversDrawer();
        if (covered) {
            closeLookupPage(true);
        }
        validationDrawer.reveal();
        if (focus || covered) {
            Platform.runLater(() -> {
                if (!stopping.get() && !busy && validationDrawer.isExpanded() && !lookupCoversDrawer()) {
                    if (validationScreen.reportedIssues().isEmpty()) {
                        validationDrawer.focusLine();
                    } else {
                        validationScreen.focusTable();
                    }
                }
            });
        }
    }

    private void showValidationCouldNotRun(Throwable failure) {
        DesktopDialogs.ErrorText text = DesktopDialogs.describe("Validation", failure);
        validationScreen.setCouldNotRun(text.summary(), text.technical());
        status("Validation could not run: " + text.summary());
        statusLabel.getStyleClass().add("status-fatal");
    }

    private ValidationReport validationReport(ValidationRequest request) {
        FacturxDocument document = request.document();
        ValidationProfile profile = request.profile();
        if (document.sourceType() != InvoiceSourceType.PDF || request.hasUnsavedChanges()) {
            return xmlValidationReportForDisplay(
                request.xml(),
                xmlSystemId(document),
                document.sourceType() == InvoiceSourceType.PDF ? document.sourcePath() : null,
                profile,
                request.ruleSetVersion());
        }

        WorkerRequest workerRequest = new WorkerRequest(
            WorkerOperation.VALIDATE_PDF,
            new byte[0],
            null,
            document.sourcePath().getFileName().toString(),
            document.sourcePath().getFileName().toString(),
            profile,
            request.ruleSetVersion());
        return WorkerResultAdapter.validationReport(workerClient.execute(workerRequest, document.sourcePath()));
    }

    private ValidationReport xmlValidationReportForDisplay(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile) {
        return xmlValidationReportForDisplay(xml, systemId, sourcePdf, profile, "");
    }

    /** {@code ruleSetVersion}: a version of the detected rule set to run instead of the newest, or empty. */
    private ValidationReport xmlValidationReportForDisplay(
        byte[] xml,
        String systemId,
        Path sourcePdf,
        ValidationProfile profile,
        String ruleSetVersion) {
        WorkerOperation operation = sourcePdf == null
            ? WorkerOperation.VALIDATE_XML
            : WorkerOperation.VALIDATE_XML_FACTURX;
        String sourceName = systemId == null || systemId.isBlank() ? "invoice.xml" : systemId;
        WorkerRequest request = new WorkerRequest(
            operation,
            xml,
            null,
            sourceName,
            sourceName,
            profile,
            ruleSetVersion);
        return WorkerResultAdapter.validationReport(sourcePdf == null
            ? workerClient.execute(request)
            : workerClient.execute(request, null, sourcePdf));
    }

    /**
     * Shows a finding that has a place in the XML: the Document card's XML tab, the line about a
     * quarter from the top and marked, and the finding's card right under it (under the ghost line
     * for a missing element). Called for every selection in the findings table, for F8 and for the
     * card's own previous and next buttons; focus stays where it is.
     */
    private void showFindingCard(FindingCard.View view) {
        if (currentDocument == null || findingOverlay == null) {
            return;
        }
        if (selectedOutput != null) {
            // The report on show is the output's own: its findings point into the output's XML.
            showFindingInOutput(selectedOutput, view);
            return;
        }
        ValidationIssue issue = view.issue();
        // The card is rebuilt for every finding: keep keyboard focus in it when it was there (F8, the arrows).
        boolean cardHadFocus = findingOverlay.hasFocus();
        if (cardHadFocus) {
            FocusRing.runLater(scene, findingOverlay::focusCard);
        }
        if (findingOverlay.isShowing() && shownFinding == issue) {
            // The same finding, refreshed (a new position or the out-of-date note): only the card's text changes.
            findingOverlay.replaceContent(findingCard(view));
            return;
        }
        materializeInvoicePage();
        String xmlText = xmlEditor.getText();
        int anchor;
        int marked;
        int caret;
        int markFrom = -1;
        int markTo = -1;
        if (view.missing().isPresent()) {
            MissingElementFinder.Missing missing = view.missing().get();
            caret = Math.min(missing.offset(), xmlText.length());
            anchor = Math.max(0, missing.lineBefore() - 2);
            marked = -1;
        } else {
            Optional<XmlLocationFinder.Match> match = XmlLocationFinder.locate(xmlText, issue.location());
            if (match.isEmpty()) {
                status("Could not find " + issue.location() + " in the XML editor.");
                return;
            }
            caret = match.get().start();
            String attribute = view.target().attribute();
            if (!attribute.isEmpty()) {
                // The faulty part is an attribute: underline only it, and put the caret on it.
                Optional<XmlLocationFinder.Match> range =
                    XmlLocationFinder.locateAttribute(xmlText, match.get(), attribute);
                if (range.isPresent()) {
                    markFrom = range.get().start();
                    markTo = range.get().end();
                    caret = markFrom;
                }
            }
            anchor = paragraphOf(caret);
            marked = anchor;
        }
        showSourceXml();
        // The XML tab may be on screen for the first time (the Document card showed Visualize from XML):
        // lay it out now, so the editor has its height and the follow-the-caret request left from opening
        // the invoice is spent while the caret is still at the start. Spent later, it would put the caret's
        // line at the top edge over the scroll below, hiding the finding's line and so its card.
        Parent root = xmlEditor.getScene() == null ? null : xmlEditor.getScene().getRoot();
        if (root != null) {
            root.applyCss();
            root.layout();
        }
        shownFinding = issue;
        XmlFolding folding = XmlFolding.of(xmlEditor);
        folding.reveal(anchor);
        folding.reveal(marked < 0 ? anchor + 1 : marked);
        folding.reveal(paragraphOf(caret));
        if (folding.isCollapsed(marked)) {
            folding.toggle(marked);
        }
        xmlEditor.moveTo(caret);
        findingOverlay.show(findingCard(view), anchor, marked, markFrom, markTo, issue.warning());
        int target = anchor;
        Platform.runLater(() -> {
            scrollParagraphToQuarter(target);
            findingOverlay.requestLayout();
        });
        String where = XmlTextSearch.position(xmlText, caret);
        status(view.missing().isPresent()
            ? "Showing where " + view.missing().get().termLabel() + " would go in the XML editor. " + where + "."
            : issue.code() + ": " + where + "." + (view.outdated()
                ? " The results are out of date, so the element may have moved." : ""));
    }

    /**
     * A finding of an output's report: the output's XML tab opens with the caret on the finding and the
     * faulty element selected. The finding card and the gutter belong to the opened invoice's editor;
     * the drawer row carries the finding's text here.
     */
    private void showFindingInOutput(GeneratedXmlTabState output, FindingCard.View view) {
        AccessibleCodeArea editor = output.editor;
        String xmlText = editor.getText();
        ValidationIssue issue = view.issue();
        int from;
        int to;
        if (view.missing().isPresent()) {
            from = Math.min(view.missing().get().offset(), xmlText.length());
            to = from;
        } else {
            Optional<XmlLocationFinder.Match> match = XmlLocationFinder.locate(xmlText, issue.location());
            if (match.isEmpty()) {
                status("Could not find " + issue.location() + " in " + output.title + ".");
                return;
            }
            from = match.get().start();
            to = match.get().end();
            String attribute = view.target().attribute();
            if (!attribute.isEmpty()) {
                Optional<XmlLocationFinder.Match> range =
                    XmlLocationFinder.locateAttribute(xmlText, match.get(), attribute);
                if (range.isPresent()) {
                    from = range.get().start();
                    to = range.get().end();
                }
            }
        }
        materializeInvoicePage();
        if (lookupOpen && lookupInInvoiceCard()) {
            closeLookupPage();
        }
        if (documentMode != DocumentMode.XML) {
            setDocumentMode(DocumentMode.XML);
        }
        XmlFolding.of(editor).reveal(editor.offsetToPosition(from,
            org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor());
        editor.selectRange(from, to);
        editor.requestFollowCaret();
        String where = XmlTextSearch.position(xmlText, from);
        status(view.missing().isPresent()
            ? "Showing where " + view.missing().get().termLabel() + " would go in " + output.title + ". " + where + "."
            : issue.code() + " in " + output.title + ": " + where + "." + (view.outdated()
                ? " The results are out of date, so the element may have moved." : ""));
    }

    private VBox findingCard(FindingCard.View view) {
        return FindingCard.forXml(view,
            new FindingCard.Actions(
                () -> validationScreen.activateRelative(-1),
                () -> validationScreen.activateRelative(1),
                this::closeFindingFromCard,
                validationScreen::copyActive),
            validationScreen.technicalOpen(), () -> findingOverlay.relayoutAndReveal());
    }

    private int paragraphOf(int offset) {
        return xmlEditor.offsetToPosition(Math.max(0, Math.min(offset, xmlEditor.getLength())),
            org.fxmisc.richtext.model.TwoDimensional.Bias.Forward).getMajor();
    }

    /** Scrolls so that the paragraph sits about a quarter of the editor's height from the top. */
    private void scrollParagraphToQuarter(int paragraph) {
        XmlFolding folding = XmlFolding.of(xmlEditor);
        int paragraphs = Math.max(1, xmlEditor.getParagraphs().size() - folding.hiddenLines());
        double lineHeight = xmlEditor.getTotalHeightEstimate() > 0
            ? xmlEditor.getTotalHeightEstimate() / paragraphs : 18 * DesktopUi.interfaceZoom().get();
        int above = (int) Math.max(1, Math.round(xmlEditor.getHeight() / 4 / Math.max(1, lineHeight)));
        xmlEditor.showParagraphAtTop(folding.above(paragraph, above));
    }

    /** Takes the finding card and its marks off the XML editor; the findings table keeps its selection. */
    private void hideFindingCard() {
        shownFinding = null;
        if (findingOverlay != null) {
            findingOverlay.hide();
        }
    }

    /** Closes the finding on show, if any: the user moved on to another tab. */
    private void closeFindingCard() {
        if (findingOverlay != null && findingOverlay.isShowing()) {
            validationScreen.closeActive();
        }
    }

    /** Esc or the close button on the card: close it and give focus back to the finding's row. */
    private void closeFindingFromCard() {
        validationScreen.closeActive();
        validationScreen.focusTable();
    }

    /** An edit at or above the card's line moves the line: the card closes. */
    private void closeFindingCardOnEdit(int position) {
        if (findingOverlay == null || !findingOverlay.isShowing()) {
            return;
        }
        if (paragraphOf(position) <= findingOverlay.anchorParagraph()) {
            validationScreen.closeActive();
        }
    }

    /**
     * File > Save changes and Ctrl+S save the selected document: the opened invoice, or the selected output
     * as its own file (asking where the first time). The original invoice is never written from an output tab.
     */
    private void saveSelectedDocument() {
        if (selectedOutput != null) {
            saveGeneratedXml(selectedOutput, !selectedOutput.persisted);
        } else {
            saveInvoice();
        }
    }

    /** File > Save as and Ctrl+Shift+S: a new file for the selected document. */
    private void saveSelectedDocumentAs() {
        if (selectedOutput != null) {
            saveGeneratedXml(selectedOutput, true);
        } else {
            saveInvoiceAs();
        }
    }

    private void saveInvoice() {
        if (refusedWhileBusy() || !ensureServiceReady(this::saveInvoice) || currentDocument == null) {
            return;
        }
        Path targetPath = chooseInvoiceSaveTarget(currentDocument);
        if (targetPath == null) {
            return;
        }

        saveInvoiceToTarget(currentDocument, targetPath);
    }

    private void saveInvoiceAs() {
        if (refusedWhileBusy() || !ensureServiceReady(this::saveInvoiceAs) || currentDocument == null) {
            return;
        }
        Path targetPath = chooseInvoiceSaveCopyTarget(currentDocument);
        if (targetPath == null) {
            return;
        }

        saveInvoiceToTarget(currentDocument, targetPath);
    }

    private void repairPdfContainer() {
        if (!ensureServiceReady(this::repairPdfContainer)
            || currentDocument == null
            || currentDocument.sourceType() != InvoiceSourceType.PDF) {
            return;
        }
        if (hasUnsavedChanges()) {
            showError("Repair unavailable",
                "Save or discard the XML editor changes before repairing the PDF container.");
            return;
        }

        Path targetPath = chooseRepairedPdfTarget(currentDocument);
        if (targetPath == null) {
            return;
        }
        Path source = currentDocument.sourcePath().toAbsolutePath().normalize();
        Path target = targetPath.toAbsolutePath().normalize();
        if (source.equals(target)) {
            showError("Choose a new output file",
                "PDF repair creates a separate copy so the original invoice remains unchanged.");
            return;
        }

        // Writes a separate copy and never touches the original, so an
        // affirmative default is safe here.
        ButtonType repair = new ButtonType("Create repaired copy", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.CONFIRMATION,
            "Repair Factur-X PDF",
            "Rebuild the hybrid PDF container?",
            "The app will preserve the embedded invoice XML, rebuild the Factur-X XMP and "
                + "attachment metadata, validate the staged PDF, and write the repaired copy to:"
                + System.lineSeparator() + System.lineSeparator() + target,
            repair, cancel);
        if (!alert.showAndWait().orElse(cancel).equals(repair)) {
            return;
        }

        saveInvoiceToTarget(currentDocument, target);
    }

    private Path chooseRepairedPdfTarget(FacturxDocument document) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save repaired Factur-X PDF");
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("PDF invoice", "*.pdf"));
        Path source = document.sourcePath().toAbsolutePath().normalize();
        if (source.getParent() != null && source.getParent().toFile().isDirectory()) {
            chooser.setInitialDirectory(source.getParent().toFile());
        }
        String fileName = source.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        chooser.setInitialFileName(dot > 0
            ? fileName.substring(0, dot) + "-repaired" + fileName.substring(dot)
            : fileName + "-repaired.pdf");
        var file = chooser.showSaveDialog(stage);
        return file == null ? null : file.toPath();
    }

    private void saveInvoiceToTarget(FacturxDocument document, Path targetPath) {
        byte[] xml = currentXmlBytes();
        runBackgroundWork(
            "Validating edited XML...",
            "Save validation failed",
            () -> new SaveValidation(
                document,
                xml,
                saveValidationReport(xml, saveValidationSystemId(document)),
                targetPath),
            validation -> {
                if (ValidationUiPresentation.blockingCount(validation.report()) > 0) {
                    // Asks first: the dialog is not a part of the work.
                    Platform.runLater(() -> continueSaveAfterValidation(validation));
                } else {
                    followWork(() -> continueSaveAfterValidation(validation));
                }
            },
            failure -> {
                // The file is untouched, but any report on screen no longer
                // describes the XML that was about to be saved.
                DesktopDialogs.ErrorText text = DesktopDialogs.describe("Validation", failure);
                validationScreen.setCouldNotRun(text.summary(), text.technical());
                showError("Save validation failed", failure);
            });
    }

    /**
     * Save validation runs in a worker with the Default profile, which is the
     * same check the core save applies, without loading the rules here.
     */
    private ValidationReport saveValidationReport(byte[] xml, String systemId) {
        return xmlValidationReportForDisplay(xml, systemId, null, ValidationProfile.DEFAULT);
    }

    private Path chooseInvoiceSaveTarget(FacturxDocument document) {
        // Save changes is the one constructive choice: the filled, Enter-default button. A copy is made with
        // File > Save as, so the dialog offers only Save changes and Cancel.
        ButtonType save = new ButtonType("Save changes", ButtonBar.ButtonData.OK_DONE);
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.CONFIRMATION,
            "Save invoice",
            "Replace the original invoice?",
            "",
            save, cancel);
        // What saving does; the document row already names the file, so the dialog does not repeat its path.
        DesktopDialogs.setBody(alert, DesktopDialogs.paragraph(
            "Saving replaces the invoice XML in this file. No backup is created. "
                + "To keep the original, choose Cancel, then File > Save as"));
        return alert.showAndWait().orElse(cancel) == save ? document.sourcePath() : null;
    }

    private Path chooseInvoiceSaveCopyTarget(FacturxDocument document) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save invoice copy");
        boolean pdf = document.sourceType() == InvoiceSourceType.PDF;
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter(
            pdf ? "PDF invoice" : "XML invoice", pdf ? "*.pdf" : "*.xml"));
        Path source = document.sourcePath().toAbsolutePath().normalize();
        if (source.getParent() != null && source.getParent().toFile().isDirectory()) {
            chooser.setInitialDirectory(source.getParent().toFile());
        }
        String fileName = source.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        chooser.setInitialFileName(dot > 0
            ? fileName.substring(0, dot) + "-copy" + fileName.substring(dot)
            : fileName + "-copy");
        var file = chooser.showSaveDialog(stage);
        return file == null ? null : file.toPath();
    }

    private String saveValidationSystemId(FacturxDocument document) {
        if (document.sourceType() == InvoiceSourceType.PDF) {
            return "edited.xml";
        }
        return document.sourcePath().getFileName().toString();
    }

    private String xmlSourceName(FacturxDocument document) {
        if (document.sourceType() != InvoiceSourceType.PDF) {
            return document.sourcePath().getFileName().toString();
        }
        String sourceName = document.sourcePath().getFileName().toString();
        int dot = sourceName.lastIndexOf('.');
        String stem = dot > 0 ? sourceName.substring(0, dot) : sourceName;
        return stem + ".xml";
    }

    private String xmlSystemId(FacturxDocument document) {
        return document.sourceType() == InvoiceSourceType.PDF
            ? "edited.xml"
            : document.sourcePath().getFileName().toString();
    }

    private void continueSaveAfterValidation(SaveValidation validation) {
        ValidationReport report = validation.report();
        SaveOptions options = SaveOptions.STRICT;
        if (ValidationUiPresentation.blockingCount(report) > 0) {
            // Save validation always uses the Default profile; say so on the
            // Validation screen. No tab changes until the user has answered.
            lastValidationTime = java.time.LocalTime.now();
            validationScreen.setLocations(new ValidationLocations(new String(validation.xml(), StandardCharsets.UTF_8)));
            validationScreen.setReport(report, ValidationProfile.DEFAULT);
            validationStatus(
                "Save validation found issues: " + ValidationUiPresentation.summary(report) + ".",
                report);
            InvalidSaveChoice choice = confirmInvalidSave(report);
            if (choice == InvalidSaveChoice.REVIEW) {
                // The user asked to review the findings: the one time a save opens the drawer.
                revealValidationResult(true);
                return;
            }
            if (choice != InvalidSaveChoice.SAVE_ANYWAY) {
                return;
            }
            options = SaveOptions.ALLOW_INVALID_XML;
        }

        FacturxDocument document = validation.document();
        byte[] xml = validation.xml();
        SaveOptions saveOptions = options;
        CompletableFuture<Void> previewClosed =
            closePdfPreviewBeforeOverwrite(document, validation.targetPath());
        runBackgroundWork(
            "Saving invoice...",
            "Save failed",
            () -> {
                // The close runs on the background executor. Waiting here, off
                // the JavaFX thread, guarantees Windows can replace an in-place
                // PDF only after PDFBox has released its file handle.
                previewClosed.get();
                return saveDocument(document, xml, saveOptions, validation.targetPath(),
                    new PrevalidatedXml(xml, validation.report(), this::saveValidationReport));
            },
            saved -> {
                SaveResult result = saved.result();
                applyLoadedDocument(saved.loaded(), DocumentReload.AFTER_SAVE);
                showSaveReport(result.validationReport());

                String message = "Saved " + result.outputPath().getFileName()
                    + ". " + ValidationUiPresentation.summary(result.validationReport()) + ".";
                if (!saved.reloadWarning().isBlank()) {
                    message += " " + saved.reloadWarning();
                }
                saveStatus(message, result.validationReport(), saved.reloadWarning().isBlank());
                selectXmlTabAfterSave();
                Platform.runLater(this::selectXmlTabAfterSave);
            },
            failure -> {
                reloadPdfPreviewAfterFailedSave();
                if (canOfferUnsignedTestCopy(failure, validation.document())) {
                    offerUnsignedTestCopyRecovery(validation);
                } else {
                    showError("Save failed", failure);
                }
            });
    }

    /**
     * After a save the Validation panel shows the report of the save's own check, which ran on exactly the XML
     * that was written. The reload has just emptied the panel, so give the report back the lines of the XML the
     * editor now holds (without them a finding cannot be clicked through to its line) and the time it was run.
     */
    private void showSaveReport(ValidationReport report) {
        lastValidationTime = java.time.LocalTime.now();
        validationScreen.setLocations(new ValidationLocations(xmlEditor.getText()));
        validationScreen.setReport(report, ValidationProfile.DEFAULT);
    }

    /**
     * The normal save attempt can fail on a preserved PDF signature whether
     * edited XML was clean or the user chose Save anyway for business-rule
     * findings. Keep this decision based on the structured core exception and
     * Factur-X document identity; unrelated save failures remain ordinary
     * errors.
     */
    static boolean canOfferUnsignedTestCopy(Throwable failure, FacturxDocument document) {
        return failure instanceof SignedPdfSaveException
            && document != null
            && document.sourceType() == InvoiceSourceType.PDF
            && document.formatName().startsWith("Factur-X");
    }

    private void offerUnsignedTestCopyRecovery(
        SaveValidation validation) {

        FacturxDocument document = validation.document();
        ButtonType saveUnsigned = DesktopDialogs.riskyButton("Save unsigned test copy");
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.WARNING,
            "Save signed invoice failed",
            "The PDF signature cannot survive the edited XML save.",
            "The save attempt failed because the staged PDF remains signed. "
                + "If XML business-rule findings were present, this was after your Save anyway choice. "
                + "You may create a separate Factur-X test copy with all PDF digital signature fields and "
                + "signature permissions removed. The original signed invoice will not be changed."
                + System.lineSeparator() + System.lineSeparator()
                + "This copy is intended for testing only and must be signed again before production use.",
            saveUnsigned, cancel);
        DesktopDialogs.useSafeDefault(alert);
        if (!alert.showAndWait().filter(saveUnsigned::equals).isPresent()) {
            status("Unsigned test-copy recovery cancelled. The signed source was unchanged.");
            return;
        }

        Path target = chooseUnsignedTestCopyTarget(document, validation.targetPath());
        if (target == null) {
            return;
        }
        Path source = document.sourcePath().toAbsolutePath().normalize();
        target = target.toAbsolutePath().normalize();
        if (source.equals(target)) {
            showError("Choose a new output file",
                "Unsigned test-copy recovery never overwrites the original signed invoice.");
            return;
        }

        Path output = target;
        byte[] xml = validation.xml();
        runBackgroundWork(
            "Creating unsigned Factur-X test copy...",
            "Unsigned test-copy failed",
            () -> {
                SaveResult result = service().saveUnsignedFacturxCopy(
                    source,
                    xml,
                    output,
                    SaveOptions.ALLOW_INVALID_SCHEMATRON);
                try {
                    return new SavedDocument(
                        result,
                        openDocument(result.outputPath()),
                        "");
                } catch (FacturxException parseFailure) {
                    FacturxDocument fallback = new FacturxDocument(
                        result.outputPath(),
                        document.sourceType(),
                        document.pdfPageCount(),
                        xml,
                        workerXmlText(xml),
                        InvoiceSummary.empty(),
                        result.validationReport(),
                        "");
                    return new SavedDocument(
                        result,
                        prepareLoadedDocument(fallback),
                        "Saved file could not be parsed for the summary view.");
                }
            },
            saved -> {
                applyLoadedDocument(saved.loaded(), DocumentReload.AFTER_SAVE);
                showSaveReport(saved.result().validationReport());
                String message = "Saved unsigned Factur-X test copy "
                    + saved.result().outputPath().getFileName()
                    + ". Digital signature fields were removed; the original signed invoice is unchanged.";
                if (!saved.reloadWarning().isBlank()) {
                    message += " " + saved.reloadWarning();
                }
                saveStatus(message, saved.result().validationReport(), saved.reloadWarning().isBlank());
                selectXmlTabAfterSave();
                Platform.runLater(this::selectXmlTabAfterSave);
            },
            failureAfterRecovery -> showError("Unsigned test-copy failed", failureAfterRecovery));
    }

    private Path chooseUnsignedTestCopyTarget(FacturxDocument document, Path attemptedTarget) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save unsigned Factur-X test copy");
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("PDF invoice", "*.pdf"));
        Path source = document.sourcePath().toAbsolutePath().normalize();
        Path base = attemptedTarget == null ? source : attemptedTarget.toAbsolutePath().normalize();
        if (source.getParent() != null && source.getParent().toFile().isDirectory()) {
            chooser.setInitialDirectory(source.getParent().toFile());
        }
        String fileName = base.getFileName().toString();
        int dot = fileName.lastIndexOf('.');
        chooser.setInitialFileName(dot > 0
            ? fileName.substring(0, dot) + "-invalid.pdf"
            : fileName + "-invalid.pdf");
        var file = chooser.showSaveDialog(stage);
        if (file == null) {
            return null;
        }
        Path selected = file.toPath();
        String selectedName = selected.getFileName().toString();
        if (!selectedName.toLowerCase(Locale.ROOT).endsWith(".pdf")) {
            selected = selected.resolveSibling(selectedName + ".pdf");
        }
        return selected;
    }

    private CompletableFuture<Void> closePdfPreviewBeforeOverwrite(
        FacturxDocument document,
        Path targetPath
    ) {
        if (document.sourceType() != InvoiceSourceType.PDF) {
            return CompletableFuture.completedFuture(null);
        }

        Path source = document.sourcePath().toAbsolutePath().normalize();
        Path target = targetPath.toAbsolutePath().normalize();
        if (source.equals(target)) {
            // PDFBox keeps the source file open on Windows; release it before the core service
            // atomically replaces the PDF. The page stack lets go of its renderer over that document
            // too. A successful save reloads a fresh preview; a failed one reloads the old file's.
            CompletableFuture<Void> closed = closeCurrentPdf();
            releasePdfStack();
            refreshPdfButtons();
            return closed;
        }
        return CompletableFuture.completedFuture(null);
    }

    /** An in-place PDF save released the preview first; when the save fails, the unchanged file is shown again. */
    private void reloadPdfPreviewAfterFailedSave() {
        if (currentDocument != null && documentMode == DocumentMode.PDF) {
            showDocumentMode(false);
        }
    }

    private void selectXmlTabAfterSave() {
        if (currentDocument != null) {
            showSourceXml();
        }
    }

    /**
     * Brings the opened invoice's XML tab forward: the source document, the Document card's XML tab,
     * and out from under the lookup panel when that takes the Document card's place.
     */
    private void showSourceXml() {
        materializeInvoicePage();
        if (lookupOpen && lookupInInvoiceCard()) {
            closeLookupPage();
        }
        selectDocument(null);
        setDocumentMode(DocumentMode.XML);
    }

    private SavedDocument saveDocument(
        FacturxDocument document,
        byte[] xml,
        SaveOptions options,
        Path targetPath,
        XmlSaveValidator xmlValidator
    ) throws Exception {
        Path source = document.sourcePath().toAbsolutePath().normalize();
        Path target = targetPath.toAbsolutePath().normalize();
        if (document.sourceType() == InvoiceSourceType.XML) {
            // A standalone XML save writes the edited bytes straight to the
            // target with the core's staged replacement, reusing the report
            // the save dialog already produced for exactly these bytes.
            SaveResult result = service().overwriteXml(target, xml, options, xmlValidator);
            return reopenSavedDocument(document, xml, result);
        }
        boolean saveAsCopy = !source.equals(target);
        FacturxDocument saveDocument = document;
        Path stagedCopy = null;
        Path targetParent = target.getParent();
        if (saveAsCopy && targetParent == null) {
            throw new IOException("The selected output path has no parent directory.");
        }
        SaveResult result;
        // Staging is inside the try so a failed copy removes its partial file too.
        try {
            if (saveAsCopy) {
                String targetName = target.getFileName().toString();
                int dot = targetName.lastIndexOf('.');
                String suffix = dot >= 0 ? targetName.substring(dot) : ".tmp";
                stagedCopy = Files.createTempFile(targetParent, ".peppol-utils-copy-", suffix);
                Files.copy(source, stagedCopy, StandardCopyOption.REPLACE_EXISTING);
                saveDocument = new FacturxDocument(
                    stagedCopy,
                    document.sourceType(),
                    document.pdfPageCount(),
                    document.originalXml(),
                    document.originalXmlText(),
                    document.summary(),
                    document.validationReport(),
                    document.vesId());
            }
            result = service().saveInvoice(saveDocument, xml, options);
            if (saveAsCopy) {
                // Same backup-and-restore replacement as an in-place save.
                service().publishStagedFile(stagedCopy, target);
                result = new SaveResult(target, result.validationReport());
            }
        } catch (Exception e) {
            if (stagedCopy != null) {
                try {
                    Files.deleteIfExists(stagedCopy);
                } catch (IOException cleanupFailure) {
                    e.addSuppressed(cleanupFailure);
                }
            }
            throw e;
        }
        return reopenSavedDocument(document, xml, result);
    }

    private SavedDocument reopenSavedDocument(
        FacturxDocument document,
        byte[] xml,
        SaveResult result
    ) {
        try {
            return new SavedDocument(result, openDocument(result.outputPath()), "");
        } catch (FacturxException e) {
            FacturxDocument fallback = new FacturxDocument(
                result.outputPath(),
                document.sourceType(),
                document.pdfPageCount(),
                xml,
                workerXmlText(xml),
                InvoiceSummary.empty(),
                result.validationReport(),
                "");
            return new SavedDocument(
                result,
                preparedOrUnparsed(
                    () -> prepareLoadedDocument(fallback),
                    () -> new LoadedDocument(fallback, UNPARSED_XML_ANALYSIS, "", "")),
                "Saved file could not be parsed for the summary view.");
        }
    }

    /** The analysis of saved XML that cannot be parsed: no summary, syntax or Peppol identifiers. */
    private static final XmlInvoiceAnalysis UNPARSED_XML_ANALYSIS =
        new XmlInvoiceAnalysis(InvoiceSummary.empty(), List.of(), "", false, false, false);

    /**
     * What {@code prepare} builds from a saved file, or {@code unparsed} when the file's XML cannot
     * be parsed: after Save anyway with XML that is not well-formed, the file is written and must
     * not be reported as a failed save because its summary cannot be built.
     */
    static <T> T preparedOrUnparsed(java.util.function.Supplier<T> prepare, java.util.function.Supplier<T> unparsed) {
        try {
            return prepare.get();
        } catch (FacturxException unreadable) {
            return unparsed.get();
        }
    }

    private void formatXml() {
        if (!ensureServiceReady(this::formatXml) || currentDocument == null) {
            return;
        }
        byte[] xml = currentXmlBytes();
        runBackgroundWork(
            "Pretty printing XML...",
            "Pretty print failed",
            () -> service().prettyPrintXml(xml),
            formatted -> {
                setXmlEditorText(formatted);
                announce("Pretty printed the XML.");
            });
    }

    /** The XML the Document card shows: the editor of the selected output, else the opened invoice's. */
    private byte[] selectedXmlBytes() {
        return selectedOutput == null ? currentXmlBytes() : selectedOutput.currentXmlBytes();
    }

    private String selectedXmlSourceName(FacturxDocument document) {
        if (selectedOutput == null) {
            return xmlSourceName(document);
        }
        return selectedOutput.outputPath != null && selectedOutput.outputPath.getFileName() != null
            ? selectedOutput.outputPath.getFileName().toString()
            : "converted.xml";
    }

    /** Renders the selected document from its XML in the worker; the result shows on Visualize from XML. */
    private void visualizeXmlIntoPdf() {
        if (stopping.get() || currentDocument == null) {
            return;
        }
        byte[] xml = selectedXmlBytes();
        GeneratedXmlTabState target = selectedOutput;
        // Read on this thread: the work below runs on another one.
        String sourceName = selectedXmlSourceName(currentDocument);
        PdfRenderTarget renderTarget =
            pdfRenderTarget(visualizationStack == null ? null : visualizationStack.scrollPane());
        runCancellableWork(
            "Visualizing invoice...",
            "Visualize failed",
            () -> visualizeDocument(xml, sourceName, renderTarget),
            visualized -> {
                if (selectedOutput != target) {
                    closePdfAsync(visualized.pdf(), "visualization");
                    return;
                }
                closeVisualizationPdf();
                materializeInvoicePage();
                initializeVisualizationControls();
                visualizationPdfBytes = visualized.pdfBytes();
                visualizationAvailable.set(true);
                visualizationPdf = visualized.pdf();
                visualizationCurrentPage = 0;
                visualizationPosition = null;
                visualizationPageCount = visualizationPdf.getNumberOfPages();
                visualizationZoom = 1.0;
                visualizationStack.show(visualized.pages(), visualizationZoom, 0, visualized.firstPage());
                updateVisualizationLabel();
                if (documentMode != DocumentMode.RENDERED) {
                    documentMode = DocumentMode.RENDERED;
                    rememberDocumentMode();
                    if (documentHolder != null) {
                        layoutDocumentMode();
                    }
                }
                showDocumentMode(false);
                announce("Rendered the invoice from its XML.");
            });
    }

    private VisualizedDocument visualizeDocument(
        byte[] xml,
        String sourceName,
        PdfRenderTarget renderTarget
    ) throws Exception {
        PDDocument generatedPdf = null;
        try {
            WorkerRequest request = new WorkerRequest(
                WorkerOperation.VISUALIZE_XML_TO_PDF,
                xml,
                null,
                sourceName,
                sourceName,
                ValidationProfile.DEFAULT);
            byte[] pdfBytes = WorkerResultAdapter.singleOutputBytes(
                workerClient.execute(request), "pdf");
            generatedPdf = Loader.loadPDF(pdfBytes);
            RenderedPdfPage firstPage = PdfPagePreview.render(generatedPdf, 0, 1.0, renderTarget);
            return new VisualizedDocument(pdfBytes, generatedPdf, pageSource(generatedPdf), firstPage);
        } catch (Exception e) {
            if (generatedPdf != null) {
                generatedPdf.close();
            }
            throw e;
        }
    }

    private void saveVisualizationAs() {
        if (!ensureServiceReady(this::saveVisualizationAs) || visualizationPdfBytes == null) {
            return;
        }
        Path outputPath = chooseVisualizationSaveTarget();
        if (outputPath == null) {
            return;
        }
        if (isOpenFile(outputPath, null)) {
            showError("Save visualization failed", REPLACES_OPEN_FILE);
            return;
        }

        byte[] preview = visualizationPdfBytes;
        runBackgroundWork(
            "Saving PDF visualization...",
            "Save visualization failed",
            () -> saveVisualizationPdf(preview, outputPath),
            savedPath -> announce("Saved PDF visualization as " + savedPath.getFileName() + "."));
    }

    private Path chooseVisualizationSaveTarget() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save PDF visualization");
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter("PDF files", "*.pdf"));

        if (currentDocument != null) {
            Path source = currentDocument.sourcePath().toAbsolutePath().normalize();
            if (source.getParent() != null && source.getParent().toFile().isDirectory()) {
                chooser.setInitialDirectory(source.getParent().toFile());
            }
            String sourceName = source.getFileName().toString();
            int dot = sourceName.lastIndexOf('.');
            String stem = dot > 0 ? sourceName.substring(0, dot) : sourceName;
            chooser.setInitialFileName(stem + "-visualization.pdf");
        } else {
            chooser.setInitialFileName("invoice-visualization.pdf");
        }

        var file = chooser.showSaveDialog(stage);
        return file == null ? null : file.toPath();
    }

    private Path saveVisualizationPdf(byte[] preview, Path outputPath) throws IOException {
        Path target = outputPath.toAbsolutePath().normalize();
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("The selected output path has no parent directory.");
        }

        Path staged = Files.createTempFile(parent, ".peppol-utils-visualization-", ".pdf");
        try {
            // The generated bytes, exactly as the worker produced them.
            Files.write(staged, preview);
            try {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    /** "CII" or "UBL" for the XML the Document card shows, or null for CDAR and other XML. */
    private String selectedXmlSyntax() {
        if (selectedOutput != null) {
            return selectedOutput.currentSyntax;
        }
        if (currentDocument == null || currentXmlCdar) {
            return null;
        }
        return currentXmlCii ? "CII" : currentXmlUbl ? "UBL" : null;
    }

    /**
     * Tools > Save anonymized copy: the shown XML, with its unsaved edits, anonymized in the worker
     * and written to a new file the user picks. A CII invoice can be saved as a Factur-X PDF whose
     * pages are drawn from the anonymized XML (the default for a Factur-X source) or as XML; a UBL
     * invoice as XML. The open invoice is never replaced.
     */
    private void saveAnonymizedCopy() {
        if (stopping.get() || currentDocument == null || !ensureServiceReady(this::saveAnonymizedCopy)) {
            return;
        }
        FacturxDocument document = currentDocument;
        String syntax = selectedXmlSyntax();
        if (syntax == null) {
            showError("Save anonymized copy",
                "An anonymized copy can be made of a CII invoice or a UBL invoice or credit note.");
            return;
        }
        boolean pdfPossible = "CII".equals(syntax);
        boolean preferPdf = pdfPossible && selectedOutput == null && document.sourceType() == InvoiceSourceType.PDF;
        AnonymizedTarget target = chooseAnonymizedTarget(document, pdfPossible, preferPdf);
        if (target == null) {
            return;
        }
        byte[] xml = selectedXmlBytes();
        String sourceName = selectedXmlSourceName(document);
        WorkerOperation operation = target.pdf() ? WorkerOperation.ANONYMIZE_TO_FACTURX : WorkerOperation.ANONYMIZE_XML;
        runCancellableWork(
            "Anonymizing invoice...",
            "Save anonymized copy failed",
            () -> {
                byte[] bytes = WorkerResultAdapter.singleOutputBytes(
                    workerClient.execute(new WorkerRequest(operation, xml, null, sourceName, sourceName,
                        ValidationProfile.DEFAULT)),
                    target.pdf() ? "pdf" : "xml");
                return writeGeneratedFile(bytes, target.path(), target.pdf() ? ".pdf" : ".xml");
            },
            saved -> {
                recentInvoices.remember(saved);
                announce("Saved an anonymized copy as " + saved.getFileName()
                    + (target.pdf() ? " (Factur-X PDF drawn from the anonymized XML)." : "."));
            });
    }

    private record AnonymizedTarget(Path path, boolean pdf) {
    }

    private AnonymizedTarget chooseAnonymizedTarget(FacturxDocument document, boolean pdfPossible, boolean preferPdf) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save anonymized copy");
        FileChooser.ExtensionFilter pdfFilter = new FileChooser.ExtensionFilter(
            "Factur-X PDF, pages drawn from the anonymized XML (*.pdf)", "*.pdf");
        FileChooser.ExtensionFilter xmlFilter = new FileChooser.ExtensionFilter("XML invoice (*.xml)", "*.xml");
        if (pdfPossible) {
            chooser.getExtensionFilters().setAll(preferPdf ? List.of(pdfFilter, xmlFilter) : List.of(xmlFilter, pdfFilter));
        } else {
            chooser.getExtensionFilters().setAll(xmlFilter);
        }
        chooser.setSelectedExtensionFilter(chooser.getExtensionFilters().getFirst());
        Path source = document.sourcePath().toAbsolutePath().normalize();
        if (source.getParent() != null && source.getParent().toFile().isDirectory()) {
            chooser.setInitialDirectory(source.getParent().toFile());
        }
        String sourceName = selectedOutput != null && selectedOutput.outputPath != null
            && selectedOutput.outputPath.getFileName() != null
            ? selectedOutput.outputPath.getFileName().toString()
            : source.getFileName().toString();
        int dot = sourceName.lastIndexOf('.');
        String stem = dot > 0 ? sourceName.substring(0, dot) : sourceName;
        chooser.setInitialFileName(stem + "-anonymized" + (preferPdf ? ".pdf" : ".xml"));

        var file = chooser.showSaveDialog(stage);
        if (file == null) {
            return null;
        }
        String name = file.getName().toLowerCase(Locale.ROOT);
        boolean pdf = name.endsWith(".pdf")
            || !name.endsWith(".xml") && chooser.getSelectedExtensionFilter() == pdfFilter;
        if (pdf && !pdfPossible) {
            showError("Save anonymized copy",
                "A Factur-X PDF carries CII XML; save the anonymized copy of a UBL invoice as .xml.");
            return null;
        }
        // The copy never replaces an open file (the invoice it is made from included), nor a file the save
        // dialog did not ask about because the extension is added here.
        Path chosen = newFileTarget(file.toPath(), pdf ? ".pdf" : ".xml", "Save anonymized copy");
        return chosen == null ? null : new AnonymizedTarget(chosen, pdf);
    }

    /** Writes bytes the worker produced to {@code outputPath} through a staged file beside it. */
    private static Path writeGeneratedFile(byte[] bytes, Path outputPath, String suffix) throws IOException {
        Path target = outputPath.toAbsolutePath().normalize();
        Path parent = target.getParent();
        if (parent == null) {
            throw new IOException("The selected output path has no parent directory.");
        }
        Path staged = Files.createTempFile(parent, ".peppol-utils-output-", suffix);
        try {
            Files.write(staged, bytes);
            try {
                Files.move(staged, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (java.nio.file.AtomicMoveNotSupportedException ignored) {
                Files.move(staged, target, StandardCopyOption.REPLACE_EXISTING);
            }
            return target;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private record FacturxCopy(Path path, String declared, String specification, List<String> lost,
                               boolean xrechnung) {
        String title() {
            return xrechnung ? "Convert to ZUGFeRD XRECHNUNG PDF" : "Convert to Factur-X / ZUGFeRD PDF";
        }
    }

    /**
     * Convert &gt; To Factur-X / ZUGFeRD PDF and To ZUGFeRD XRECHNUNG PDF: the selected CII or UBL, with its
     * unsaved edits, as a new hybrid PDF whose pages are drawn from the CII it carries. Factur-X and ZUGFeRD are
     * one format; the XRECHNUNG profile is the German public buyers' variant, and the worker refuses an invoice
     * that does not meet XRechnung rather than fill anything in. The open invoice stays open and unchanged; the
     * user is told when the PDF names another specification (BT-24) and may open it.
     */
    private void convertToPdf(boolean xrechnung) {
        MenuItem item = xrechnung ? toXRechnungPdfItem : toFacturxItem;
        if (stopping.get() || currentDocument == null || conversionReason(item) != null) {
            return;
        }
        String title = xrechnung ? "Convert to ZUGFeRD XRECHNUNG PDF" : "Convert to Factur-X / ZUGFeRD PDF";
        FacturxDocument document = currentDocument;
        String sourceName = selectedXmlSourceName(document);
        FileChooser chooser = new FileChooser();
        chooser.setTitle(title);
        chooser.getExtensionFilters().setAll(new FileChooser.ExtensionFilter(
            xrechnung ? "ZUGFeRD XRECHNUNG PDF (*.pdf)" : "Factur-X / ZUGFeRD PDF (*.pdf)", "*.pdf"));
        Path folder = document.sourcePath().toAbsolutePath().getParent();
        if (folder != null && Files.isDirectory(folder)) {
            chooser.setInitialDirectory(folder.toFile());
        }
        chooser.setInitialFileName(sourceName.replaceFirst("\\.[^.]*$", "")
            + (xrechnung ? "-xrechnung.pdf" : "-facturx.pdf"));
        Path target = chooseNewFile(chooser, ".pdf", title);
        if (target == null) {
            return;
        }
        byte[] xml = selectedXmlBytes();
        runCancellableWork(
            xrechnung ? "Converting to a ZUGFeRD XRECHNUNG PDF..." : "Converting to a Factur-X / ZUGFeRD PDF...",
            title + " failed",
            () -> {
                byte[] pdf = WorkerResultAdapter.singleOutputBytes(workerClient.execute(new WorkerRequest(
                    xrechnung ? WorkerOperation.CONVERT_TO_ZUGFERD_XRECHNUNG : WorkerOperation.CONVERT_TO_FACTURX,
                    xml, null, sourceName, sourceName, ValidationProfile.DEFAULT)), "pdf");
                String declared = service().summarize(xml).guidelineId();
                List<String> lost = service().isUblSyntax(xml) ? lostInFacturx(xml, pdf, target.getParent()) : List.of();
                return new FacturxCopy(writeGeneratedFile(pdf, target, ".pdf"), declared,
                    xrechnung ? FacturxService.xrechnungSpecification(declared)
                        : FacturxService.facturxSpecification(declared), lost, xrechnung);
            },
            copy -> {
                recentInvoices.remember(copy.path());
                announce("Saved the PDF as " + copy.path().getFileName() + ".");
                // The work counts as running until this handler has returned.
                Platform.runLater(() -> offerFacturxCopy(copy));
            });
    }

    /** Compared before the PDF gets its name, so a saved PDF is never reported as failed. */
    private List<String> lostInFacturx(byte[] ubl, byte[] pdf, Path folder) throws IOException {
        // Not named .pdf: a program that watches the folder must not take it for the result.
        Path staged = Files.createTempFile(folder, ".peppol-utils-output-", ".tmp");
        try {
            Files.write(staged, pdf);
            return service().contentLostByConversion(ubl, service().extractPrimaryXml(staged)).stream()
                // BT-24 has its own sentence.
                .filter(value -> !value.startsWith("CustomizationID: ")).toList();
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    private void offerFacturxCopy(FacturxCopy copy) {
        if (stopping.get()) {
            return;
        }
        ButtonType open = new ButtonType("Open the PDF", ButtonBar.ButtonData.OK_DONE);
        Alert alert = DesktopDialogs.alert(stage,
            copy.lost().isEmpty() ? Alert.AlertType.INFORMATION : Alert.AlertType.WARNING,
            copy.title(),
            "Saved " + copy.path().getFileName(),
            facturxCopyText(copy.declared(), copy.specification(), copy.lost(), copy.xrechnung()),
            open, DesktopDialogs.cancelButton("Close"));
        showWholeList(alert, copy.lost());
        if (alert.showAndWait().filter(open::equals).isPresent()) {
            openInvoice(copy.path());
        }
    }

    static String facturxCopyText(String declared, String specification, List<String> lost) {
        return facturxCopyText(declared, specification, lost, false);
    }

    /**
     * What the new PDF holds, its profile when that is XRECHNUNG, and the specification it names when that is
     * not the invoice's own. {@code xrechnungChecked}: the XML passed the XRechnung rules before the PDF was made.
     */
    static String facturxCopyText(String declared, String specification, List<String> lost, boolean xrechnungChecked) {
        boolean xrechnung = specification.toLowerCase(Locale.ROOT).contains("xrechnung");
        String text = "Its pages are drawn from the CII XML it carries. "
            + (xrechnungChecked ? "That XML meets the XRechnung rules; the PDF has not been validated yet."
                : "It has not been validated yet.")
            + (xrechnung ? "\n\nIt has the ZUGFeRD profile XRECHNUNG, for Germany; France does not take that profile."
                : "")
            + (lost.isEmpty() ? "" : "\n\nThese values of the UBL are not in the PDF:\n\n" + lostContentList(lost));
        if (specification.equals(declared)) {
            return text;
        }
        return text + "\n\nThe PDF names " + specificationName(specification)
            + " as its specification (BT-24). The invoice names " + declared + ".";
    }

    private static String specificationName(String specification) {
        String key = specification.toLowerCase(Locale.ROOT);
        java.util.regex.Matcher xrechnung = java.util.regex.Pattern.compile("xrechnung_(\\d+\\.\\d+)$").matcher(key);
        if (xrechnung.find()) {
            return "XRechnung " + xrechnung.group(1);
        }
        return key.endsWith(":extended") ? "Factur-X EXTENDED" : "EN 16931";
    }

    /** About &gt; Check for updates: one request to GitHub, only now; the download stays the user's own step. */
    private void checkForUpdates() {
        if (stopping.get()) {
            return;
        }
        runCancellableWork(
            "Checking for updates...",
            "Check for updates failed",
            () -> new String(WorkerResultAdapter.singleOutputBytes(workerClient.execute(new WorkerRequest(
                WorkerOperation.CHECK_FOR_UPDATES, null, null, "update.txt", "update.txt",
                ValidationProfile.DEFAULT)), "version"), StandardCharsets.US_ASCII),
            // The work counts as running until this handler has returned.
            released -> Platform.runLater(() -> showUpdateResult(released)));
    }

    private void showUpdateResult(String released) {
        if (stopping.get()) {
            return;
        }
        UpdateNotice notice = UpdateNotice.of(released, applicationVersion(), UpdateCheck.isStoreInstall());
        status(notice.header() + ".");
        ButtonType close = DesktopDialogs.cancelButton(notice.page() == null ? "Close" : "Not now");
        ButtonType open = new ButtonType(notice.button(), ButtonBar.ButtonData.OK_DONE);
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.INFORMATION, "Check for updates",
            notice.header(), notice.text(),
            notice.page() == null ? new ButtonType[] {close} : new ButtonType[] {open, close});
        if (alert.showAndWait().filter(open::equals).isPresent()) {
            openExternalLink(notice.page());
        }
    }

    private void convertUblToCii() {
        if (stopping.get() || !"UBL".equals(selectedXmlSyntax())) {
            return;
        }
        // The selected document is converted: the opened invoice, or an output (a round trip, say).
        FacturxDocument document = currentDocument;
        byte[] xml = selectedXmlBytes();
        String sourceName = selectedXmlSourceName(document);
        String systemId = selectedOutput == null ? xmlSystemId(document) : sourceName;
        runCancellableWork(
            "Converting UBL to CII...",
            "UBL to CII failed",
            () -> {
                var result = WorkerResultAdapter.ublToCii(
                    workerClient.execute(new WorkerRequest(
                        WorkerOperation.CONVERT_UBL_TO_CII,
                        xml,
                        null,
                        sourceName,
                        systemId,
                        ValidationProfile.DEFAULT)),
                    document.sourcePath());
                return new Converted<>(result, service().contentLostByConversion(xml, result.xml()));
            },
            converted -> Platform.runLater(() -> {
                showConvertedCiiResult(converted.result());
                warnAboutLostContent("UBL", "CII", converted.lost());
            }));
    }

    private void convertCiiToUbl() {
        if (stopping.get() || !"CII".equals(selectedXmlSyntax())) {
            return;
        }
        // The selected document is converted: the opened invoice, or an output (a round trip, say).
        FacturxDocument document = currentDocument;
        byte[] xml = selectedXmlBytes();
        String sourceName = selectedXmlSourceName(document);
        String systemId = selectedOutput == null ? xmlSystemId(document) : sourceName;
        runCancellableWork(
            "Converting CII to UBL...",
            "CII to UBL failed",
            () -> {
                var result = WorkerResultAdapter.ciiToUbl(
                    workerClient.execute(new WorkerRequest(
                        WorkerOperation.CONVERT_CII_TO_UBL,
                        xml,
                        null,
                        sourceName,
                        systemId,
                        ValidationProfile.DEFAULT)),
                    document.sourcePath());
                return new Converted<>(result, service().contentLostByConversion(xml, result.xml()));
            },
            converted -> Platform.runLater(() -> {
                showConvertedUblResult(converted.result());
                warnAboutLostContent("CII", "UBL", converted.lost());
            }));
    }

    private record Converted<T>(T result, List<String> lost) {
    }

    /** The converters drop what the other syntax or EN 16931 has no place for; the user must not miss that. */
    private void warnAboutLostContent(String from, String to, List<String> lost) {
        if (stopping.get() || lost.isEmpty()) {
            return;
        }
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.WARNING, "Convert " + from + " to " + to,
            "The " + to + " leaves out part of the invoice",
            "These values of the " + from + " are not in the converted " + to + ":\n\n" + lostContentList(lost)
                + "\n\nCheck them before you use the " + to + ". Your invoice is not changed.",
            DesktopDialogs.cancelButton("Close"));
        showWholeList(alert, lost);
        alert.showAndWait();
    }

    private static final int LISTED_LOSSES = 8;

    /** The text of the dialog names the first ones; the details, which can be copied, name all. */
    private static void showWholeList(Alert alert, List<String> lost) {
        if (lost.size() > LISTED_LOSSES) {
            DesktopDialogs.expandableTechnicalDetails(alert, String.join("\n", lost));
        }
    }

    static String lostContentList(List<String> lost) {
        int shown = lost.size() <= LISTED_LOSSES ? lost.size() : LISTED_LOSSES - 1;
        return "• " + String.join("\n• ", lost.subList(0, shown))
            + (shown < lost.size() ? "\n• and " + (lost.size() - shown) + " more" : "");
    }

    private void showConvertedUblResult(CiiToUblResult result) {
        String xmlText = workerXmlText(result.xml());
        GeneratedXmlTabState state = new GeneratedXmlTabState(
            "Converted UBL",
            xmlText,
            result.suggestedOutputPath(),
            "UBL");
        configureGeneratedXmlTab(state, xmlText);
        selectDocument(state);
        announce("Converted CII to UBL. Review or save the result from the Converted UBL tab.");
    }

    private void showConvertedCiiResult(UblToCiiResult result) {
        String xmlText = workerXmlText(result.xml());
        GeneratedXmlTabState state = new GeneratedXmlTabState(
            "Converted CII",
            xmlText,
            result.suggestedOutputPath(),
            "CII");
        configureGeneratedXmlTab(state, xmlText);
        selectDocument(state);
        announce("Converted UBL to CII. Review or save the result from the Converted CII tab.");
    }

    private void configureGeneratedXmlTab(GeneratedXmlTabState state, String xmlText) {
        Button formatButton = DesktopUi.quietTextButton(DesktopUi.FORMAT_ICON, "Pretty print", "Pretty print XML");
        formatButton.setOnAction(event -> formatGeneratedXml(state));
        Button saveButton = DesktopUi.quietTextButton(DesktopUi.SAVE_ICON, "Save as", "Save as");
        saveButton.setOnAction(event -> saveGeneratedXml(state, true));
        Button copyXmlButton = DesktopUi.quietTextButton(DesktopUi.COPY_ICON, "Copy", "Copy XML");
        copyXmlButton.setOnAction(event -> {
            copyToClipboard(state.editor.getText());
            status("XML copied to the clipboard.");
        });
        copyXmlButton.setTooltip(new Tooltip("Copy the whole XML to the clipboard"));
        String sourceSyntax = "UBL".equals(state.syntaxToken) ? "CII" : "UBL";
        // Provenance only: the tab's dot and the Saved/Unsaved state say whether the output is on disk.
        Label generatedDescription = new Label("Converted from " + sourceSyntax);
        generatedDescription.setTooltip(new Tooltip("Converted from the current " + sourceSyntax
            + " invoice. Output syntax: " + state.syntaxToken
            + ". The first save asks for a file and later saves update it; the original invoice is not changed."));
        generatedDescription.setMinWidth(0);
        HBox generatedBanner = new HBox(generatedDescription);
        generatedBanner.setAlignment(Pos.CENTER_LEFT);
        generatedBanner.getStyleClass().add("generated-banner");

        XmlFolding.of(state.editor).setOnRefused(this::status);
        XmlEditorMenu.install(state.editor, this::lookUpXmlText);
        watchFindSpace(state.findBar, state.editor);
        VBox box = XmlEditorPane.create(state.editor, state.findBar, state.xmlZoom, XML_EDITOR_HELP,
            generatedBanner, List.of(formatButton, copyXmlButton), List.of(saveButton));
        // Undo must not empty the converted output: its text is the starting point, not an edit.
        state.editor.loadDocument(xmlText);
        // The editor can normalize the text it was given (line endings); compare later edits with what it holds.
        state.saved.setSaved(state.editor.getText());
        scheduleGeneratedHighlighting(state);
        state.editor.plainTextChanges().subscribe(change -> {
            state.highlighting.cancel();
            state.edits.changed(change);
            boolean wasUnsaved = state.hasUnsavedChanges();
            boolean hadSyntax = state.currentSyntax != null;
            state.currentSyntax = null;
            state.saved.edited();
            markDocumentOutdated(state, "XML changed");
            invalidateVisualization(state);
            state.highlightPause.playFromStart();
            state.refreshState();
            if (selectedOutput == state && (hadSyntax || wasUnsaved != state.hasUnsavedChanges())) {
                refreshCommandState();
            }
        });
        state.highlightPause.setOnFinished(event -> {
            scheduleGeneratedHighlighting(state);
            refreshOutputOverview(state);
        });
        state.xmlBox = box;
        state.editor.setEditable(EditorEditability.generatedEditor(busy));
        generatedXmlTabs.add(state);
        addOutputTab(state);
        state.refreshState();
        refreshOutputOverview(state);
        Platform.runLater(() -> resetGeneratedXmlEditorToStart(state.editor));
    }

    /** An output joins the document row after the opened invoice, as a tab with a dot while unsaved and a close button. */
    private void addOutputTab(GeneratedXmlTabState state) {
        ToggleButton select = new ToggleButton(state.title);
        select.getStyleClass().add("document-tab-select");
        select.setOnAction(event -> {
            closeFindingCard();
            selectDocument(state);
        });
        select.setTooltip(new Tooltip(state.documentLabel()));
        select.setFocusTraversable(true);
        state.tabButton = select;
        Button close = DesktopUi.iconButton(DesktopUi.CLOSE_ICON, "Close " + state.title);
        close.getStyleClass().addAll(DesktopUi.QUIET_BUTTON, "document-tab-close");
        close.setTooltip(new Tooltip("Close this output (Ctrl+W)"));
        close.setOnAction(event -> requestOutputClose(state));
        HBox box = new HBox(select, close);
        box.setAlignment(Pos.CENTER_LEFT);
        box.getStyleClass().add("document-tab");
        state.tabBox = box;
        if (documentTabs != null) {
            documentTabs.getChildren().add(box);
        }
        syncDocumentTabs();
    }

    /** Reads an output's XML off the JavaFX thread for the Overview; an unreadable edit keeps the last good one. */
    private void refreshOutputOverview(GeneratedXmlTabState state) {
        if (stopping.get()) {
            return;
        }
        String text = state.editor.getText();
        try {
            editorRefreshExecutor.execute(() -> {
                XmlInvoiceAnalysis analysis;
                try {
                    analysis = service().analyzeXml(text.getBytes(StandardCharsets.UTF_8));
                } catch (Exception unreadable) {
                    return; // An unreadable edit has no conversion direction. Keep the last good Overview.
                }
                Platform.runLater(() -> {
                    if (stopping.get() || !generatedXmlTabs.contains(state)
                        || !text.equals(state.editor.getText())) {
                        return;
                    }
                    state.summary = analysis.summary();
                    state.endpoints = analysis.peppolEndpoints();
                    state.parties = analysis.parties();
                    state.currentSyntax = conversionSyntax(analysis);
                    if (selectedOutput == state) {
                        showSelectedOverview();
                        refreshCommandState();
                    }
                });
            });
        } catch (RejectedExecutionException shuttingDown) {
            // The window is closing.
        }
    }

    static String conversionSyntax(XmlInvoiceAnalysis analysis) {
        if (analysis == null || analysis.cdar()) {
            return null;
        }
        return analysis.cii() ? "CII" : analysis.ubl() ? "UBL" : null;
    }

    private void resetGeneratedXmlEditorToStart(CodeArea editor) {
        editor.moveTo(0);
        editor.showParagraphAtTop(0);
        editor.requestFollowCaret();
    }

    /**
     * The worker's XML as the editor shows it, unchanged. It is not formatted here: that would run
     * FacturxService in this process and load the parser and converter state the worker keeps out of it.
     */
    private static String workerXmlText(byte[] xml) {
        return new String(xml == null ? new byte[0] : xml, StandardCharsets.UTF_8);
    }

    /**
     * Highlights a generated tab's XML off the FX thread. Spans computed for
     * text that has since changed are dropped, so they can never be applied to
     * the wrong characters.
     */
    private void scheduleGeneratedHighlighting(GeneratedXmlTabState state) {
        if (stopping.get()) {
            return;
        }
        String text = state.editor.getText();
        var edit = state.edits.pending();
        state.highlighting.schedule(
            0,
            () -> XmlSyntaxHighlighter.highlight(text, edit),
            spans -> {
                if (spans != null && !stopping.get()) {
                    XmlSyntaxHighlighter.apply(state.editor, state.edits, spans);
                }
            });
    }

    private void formatGeneratedXml(GeneratedXmlTabState state) {
        byte[] xml = state.currentXmlBytes();
        runBackgroundWork(
            "Pretty printing " + state.documentLabel() + " XML...",
            "Pretty print failed",
            () -> service().prettyPrintXml(xml),
            formatted -> {
                state.editor.replaceText(formatted);
                state.refreshState();
                announce("Pretty printed the " + state.documentLabel() + " XML.");
            });
    }

    /** Saves an output: to a file the user picks, or, once it is on disk, again to the same file. */
    private void saveGeneratedXml(GeneratedXmlTabState state, boolean chooseTarget) {
        if (refusedWhileBusy()) {
            return;
        }
        Path outputPath = chooseTarget || !state.persisted || state.outputPath == null
            ? chooseGeneratedXmlTarget(state)
            : state.outputPath;
        if (outputPath == null) {
            return;
        }
        if (isOpenFile(outputPath, state)) {
            showError(state.syntaxToken + " save failed", REPLACES_OPEN_FILE);
            return;
        }
        String writtenText = state.editor.getText();
        byte[] xml = writtenText.getBytes(StandardCharsets.UTF_8);
        runBackgroundWork(
            "Saving " + state.documentLabel() + " XML...",
            state.syntaxToken + " save failed",
            () -> service().saveXmlWithoutValidation(outputPath, xml),
            result -> {
                recentInvoices.remember(result.outputPath());
                state.markSaved(result.outputPath(), writtenText);
                selectDocument(state);
                refreshCommandState();
                announce("Saved " + result.outputPath().getFileName() + ".");
            });
    }

    private Path chooseGeneratedXmlTarget(GeneratedXmlTabState state) {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Save Converted " + state.syntaxToken + " XML");
        chooser.getExtensionFilters().setAll(
            new FileChooser.ExtensionFilter("XML files", "*.xml"));
        Path suggested = state.outputPath;
        if (suggested != null) {
            Path absoluteSuggested = suggested.toAbsolutePath().normalize();
            Path parent = absoluteSuggested.getParent();
            if (parent != null && parent.toFile().isDirectory()) {
                chooser.setInitialDirectory(parent.toFile());
            }
            if (absoluteSuggested.getFileName() != null) {
                chooser.setInitialFileName(absoluteSuggested.getFileName().toString());
            }
        }

        var file = chooser.showSaveDialog(stage);
        return file == null ? null : file.toPath();
    }

    /**
     * Only absolute https links open: a link that ever came from invoice content must not start a
     * file: or custom-scheme handler.
     */
    static boolean isHttpsLink(String url) {
        if (url == null) {
            return false;
        }
        try {
            URI uri = URI.create(url);
            return "https".equalsIgnoreCase(uri.getScheme()) && uri.getHost() != null;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /**
     * Opens an https page in the browser from a background thread, through the operating system's opener
     * ({@link ExternalLinks}): AWT's Desktop.browse on this thread froze the native window for good.
     */
    private void openExternalLink(String url) {
        if (!isHttpsLink(url)) {
            showError("Open link failed", "Only https links can be opened.");
            return;
        }
        status("Opening " + url + "...");
        Thread.ofVirtual().name("open-link").start(() -> {
            try {
                ExternalLinks.open(url);
                // The opener runs on its own: that it started is all the app can know.
                Platform.runLater(() -> status("Sent to your browser: " + url));
            } catch (IOException | RuntimeException e) {
                Platform.runLater(() -> showError("Open link failed", e));
            }
        });
    }

    /** The previous or next page of the visualization: the view scrolls to the top of that page. */
    private void changeVisualizationPage(int delta) {
        if (visualizationPdfBytes == null || visualizationStack == null || !visualizationStack.hasPages()) {
            return;
        }
        visualizationStack.jumpToPage(visualizationCurrentPage + delta);
    }

    private void changeVisualizationZoom(double delta) {
        if (visualizationPdfBytes == null) {
            return;
        }
        visualizationZoom = Math.max(0.5, Math.min(2.5, visualizationZoom + delta));
        if (visualizationStack != null && visualizationStack.hasPages()) {
            visualizationStack.setZoom(visualizationZoom);
        }
        updateVisualizationLabel();
    }

    private void changePage(int delta) {
        if (currentDocument == null || currentDocument.sourceType() != InvoiceSourceType.PDF
            || pdfStack == null || !pdfStack.hasPages()) {
            return;
        }
        pdfStack.jumpToPage(currentPage + delta);
    }

    private void changeZoom(double delta) {
        if (currentDocument == null || currentDocument.sourceType() != InvoiceSourceType.PDF) {
            return;
        }
        zoom = Math.max(0.5, Math.min(2.5, zoom + delta));
        if (pdfStack != null && pdfStack.hasPages()) {
            pdfStack.setZoom(zoom);
        }
        updatePageLabel();
    }

    private void updatePageLabel() {
        setZoomStatus(pdfZoomLabel, zoom);
        if (pageLabel != null && pdfStack != null && pdfStack.hasPages()) {
            setPageAndZoom(pageLabel, pdfZoomLabel, currentPage, pageCount, zoom);
        }
    }

    private void updateVisualizationLabel() {
        setZoomStatus(visualizationZoomLabel, visualizationZoom);
        if (visualizationPageLabel != null && visualizationStack != null && visualizationStack.hasPages()) {
            setPageAndZoom(visualizationPageLabel, visualizationZoomLabel, visualizationCurrentPage,
                visualizationPageCount, visualizationZoom);
        }
    }

    /** The zoom between minus and plus, styled as the XML editor's text size is. */
    private static Label zoomStatusLabel() {
        Label label = new Label("100%");
        label.getStyleClass().add("xml-zoom-status");
        label.setTooltip(new Tooltip("Current zoom"));
        label.setAccessibleText("Zoom 100%");
        return label;
    }

    private static void setZoomStatus(Label label, double zoom) {
        String percentage = PdfPagePreview.zoomText(zoom);
        label.setText(percentage);
        label.setAccessibleText("Zoom " + percentage);
    }

    /** "Page 4 / 12" in the page label and the zoom in its own label, between minus and plus. */
    private static void setPageAndZoom(Label pageLabel, Label zoomLabel, int page, int count, double zoom) {
        pageLabel.setText(PdfPagePreview.pageText(page, count));
        setZoomStatus(zoomLabel, zoom);
    }

    /**
     * The pages of an open PDF for the continuous view: their sizes, read once, and a renderer
     * that takes the document's monitor, as every PDFBox use of it does.
     */
    private static PdfPageStack.Source pageSource(PDDocument pdf) {
        int count = pdf.getNumberOfPages();
        double[] widths = new double[count];
        double[] heights = new double[count];
        synchronized (pdf) {
            for (int index = 0; index < count; index++) {
                double[] size = PdfPagePreview.pageSizePoints(pdf.getPage(index));
                widths[index] = size[0];
                heights[index] = size[1];
            }
        }
        return new PdfPageStack.Source(widths, heights, (index, requestedZoom, target, cancelled) -> {
            synchronized (pdf) {
                // The wait for the document's monitor is where a stale render queues up.
                return cancelled.getAsBoolean() ? null : PdfPagePreview.render(pdf, index, requestedZoom, target);
            }
        });
    }

    /** Opens the PDF if it is not open and shows all of its pages, scrolled to the current one. */
    private void renderCurrentPage() {
        FacturxDocument document = currentDocument;
        if (document == null || document.sourceType() != InvoiceSourceType.PDF || pdfStack == null) {
            return;
        }
        PDDocument shownPdf = currentPdf;
        long generation = ++pdfRenderGeneration;
        pdfRendering = true;
        pageLabel.setText("Opening the PDF…");
        refreshPdfButtons();
        try {
            loadPreview(shownPdf,
                // Loaded from memory so the preview never holds the invoice file open while a save replaces it.
                () -> Loader.loadPDF(readPreviewPdf(document.sourcePath())), "current",
                () -> generation != pdfRenderGeneration || currentDocument != document || currentPdf != shownPdf,
                (openedPdf, pages, failure) -> {
                    currentPdf = openedPdf;
                    pdfRendering = false;
                    if (failure == null) {
                        pageCount = pages.count();
                        pdfStack.show(pages, zoom, currentPage, null);
                        pdfStack.restore(pdfPosition);
                        updatePageLabel();
                    } else {
                        pageLabel.setText("The PDF could not be opened");
                        status("Could not open the PDF: " + failure.getMessage());
                    }
                    refreshPdfButtons();
                });
        } catch (RuntimeException exception) {
            pdfRendering = false;
            status("Could not start PDF rendering: " + exception.getMessage());
            refreshPdfButtons();
        }
    }

    /** Opens the generated PDF if it is not open and shows all of its pages, scrolled to the current one. */
    private void renderVisualizationPage() {
        byte[] pdfBytes = visualizationPdfBytes;
        if (pdfBytes == null) {
            return;
        }
        materializeInvoicePage();
        PDDocument shownPdf = visualizationPdf;
        long generation = ++visualizationRenderGeneration;
        visualizationRendering = true;
        visualizationPageLabel.setText("Opening the visualization…");
        refreshVisualizationButtons();
        try {
            loadPreview(shownPdf, () -> Loader.loadPDF(pdfBytes), "visualization",
                () -> generation != visualizationRenderGeneration || visualizationPdfBytes != pdfBytes
                    || visualizationPdf != shownPdf,
                (openedPdf, pages, failure) -> {
                    visualizationPdf = openedPdf;
                    visualizationRendering = false;
                    if (failure == null) {
                        visualizationPageCount = pages.count();
                        visualizationStack.show(pages, visualizationZoom, visualizationCurrentPage, null);
                        visualizationStack.restore(visualizationPosition);
                        updateVisualizationLabel();
                    } else {
                        visualizationPageLabel.setText("The visualization could not be opened");
                        status("Could not open the visualization: " + failure.getMessage());
                    }
                    refreshVisualizationButtons();
                });
        } catch (RuntimeException exception) {
            visualizationRendering = false;
            status("Could not start visualization rendering: " + exception.getMessage());
            refreshVisualizationButtons();
        }
    }

    /** Opens a preview's PDF; see {@link #loadPreview}. */
    @FunctionalInterface
    private interface PreviewPdfLoader {
        PDDocument load() throws Exception;
    }

    /** What a preview load hands back: the PDF (null when it could not be opened), its pages, or the failure. */
    @FunctionalInterface
    private interface PreviewLoaded {
        void accept(PDDocument pdf, PdfPageStack.Source pages, Throwable failure);
    }

    /**
     * The load both PDF previews share: off the JavaFX thread, opens the PDF with {@code loader} when
     * {@code shownPdf} is null and reads its page sizes; then, on the JavaFX thread, passes the outcome to
     * {@code loaded} unless {@code stale} says a newer load or another document took over, in which case a
     * PDF this load opened is closed. Throws when the executor refuses the work.
     */
    private void loadPreview(PDDocument shownPdf, PreviewPdfLoader loader, String name, BooleanSupplier stale,
        PreviewLoaded loaded) {
        backgroundExecutor.execute(() -> {
            PDDocument pdf = shownPdf;
            PdfPageStack.Source pages = null;
            Throwable failure = null;
            try {
                if (pdf == null) {
                    pdf = loader.load();
                }
                pages = pageSource(pdf);
            } catch (Exception | LinkageError | OutOfMemoryError exception) {
                // A LinkageError (a native image missing a JNI registration, for example) must
                // still end the load, or the page would stay on "Opening" forever. A PDF too
                // large for the heap is a preview failure, not the end of the window.
                failure = exception;
            }
            PDDocument openedPdf = pdf;
            PdfPageStack.Source completedPages = pages;
            Throwable completedFailure = failure;
            Platform.runLater(() -> {
                if (stale.getAsBoolean()) {
                    if (shownPdf == null && openedPdf != null) {
                        closePdfAsync(openedPdf, name);
                    }
                    return;
                }
                loaded.accept(openedPdf, completedPages, completedFailure);
                heapRelease.workFinished();
            });
        });
    }

    /** A move to a display of another scale renders the pages in view again, sharp for that display. */
    private void followOutputScale(PdfPageStack pages) {
        if (stage != null) {
            stage.outputScaleXProperty().addListener((obs, was, now) -> pages.renderTargetChanged());
            stage.outputScaleYProperty().addListener((obs, was, now) -> pages.renderTargetChanged());
        }
    }

    private PdfRenderTarget pdfRenderTarget(ScrollPane scroll) {
        return PdfPagePreview.renderTarget(scroll, stage, INITIAL_WINDOW_WIDTH);
    }

    private double clamp(double value, double min, double max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * An editor refresh runs after every typing pause, and a rebuild recreates
     * every Overview row and value node. So the card is rebuilt only when the
     * summary or the electronic addresses changed, and only while the opened invoice
     * is the selected document; with an output selected, the opened invoice's Overview is
     * rebuilt when it is selected again.
     */
    private void refreshOverviewAfterEdit(InvoiceSummary summary, List<PeppolEndpointCandidate> endpoints,
        List<InvoicePartyDetails> parties) {
        InvoiceSummary next = summary == null ? currentSummary : summary;
        if (next.equals(currentSummary) && endpoints.equals(invoiceEndpoints) && parties.equals(invoiceParties)) {
            return;
        }
        invoiceEndpoints = endpoints;
        invoiceParties = parties;
        if (invoiceRow == null || selectedOutput == null) {
            updateSummary(next);
            return;
        }
        // An output is selected: the opened invoice's Overview is rebuilt when it is selected again.
        currentSummary = next;
    }

    /** Records the opened invoice's summary and, while it is the selected document, shows it in the Overview. */
    private void updateSummary(InvoiceSummary summary) {
        currentSummary = summary == null ? InvoiceSummary.empty() : summary;
        if (invoiceRow == null) {
            refreshProfileBadge();
            return;
        }
        if (selectedOutput == null) {
            showSelectedOverview();
        }
    }

    /** The Overview and the profile badge follow the selected document. */
    private void showSelectedOverview() {
        refreshProfileBadge();
        if (invoiceRow == null) {
            return;
        }
        if (selectedOutput == null) {
            invoiceOverview.update(currentSummary,
                currentDocument == null ? "" : currentDocument.formatName(), invoiceEndpoints, invoiceParties);
        } else {
            invoiceOverview.update(selectedOutput.summary, selectedOutput.formatName(), selectedOutput.endpoints,
                selectedOutput.parties);
        }
    }

    /** The last explicit run's state changed: the XML gutter and the drawer's line follow. */
    private void verdictChanged() {
        ValidationVerdict verdict = validationScreen.verdict();
        if (verdict.state() == ValidationStateModel.State.NOT_RUN) {
            lastValidationTime = null;
        }
        if (verdict.outdated() && validationStatusMessage != null
            && validationStatusMessage.equals(statusLabel.getText())) {
            status("Validation out of date: " + verdict.reasonNote() + ". Validate again for current results.");
        }
        updateGutter(verdict);
        if (validationDrawer != null) {
            validationDrawer.show(verdict, lastValidationTime == null ? null
                : lastValidationTime.format(java.time.format.DateTimeFormatter.ofPattern("HH:mm")),
                validationScreen.runSummary(), validationScreen.versionListShown());
        }
    }

    /** Line markers come only from the last explicit run; an edit dims them, a new document clears them. */
    private void updateGutter(ValidationVerdict verdict) {
        if (xmlGutter == null) {
            return;
        }
        if (selectedOutput != null) {
            // The gutter belongs to the opened invoice's editor; an output's report must not mark its lines.
            gutterGeneration++;
            xmlGutter.clear();
            return;
        }
        if (verdict.state() != ValidationStateModel.State.RESULT) {
            gutterGeneration++;
            xmlGutter.clear();
            return;
        }
        if (verdict.outdated()) {
            gutterGeneration++;
            xmlGutter.markStale();
            return;
        }
        ValidationLocations locations = validationScreen.locations();
        List<ValidationIssue> issues = validationScreen.reportedIssues();
        if (locations == null || issues.isEmpty()) {
            gutterGeneration++;
            xmlGutter.clear();
            return;
        }
        long generation = ++gutterGeneration;
        try {
            backgroundExecutor.execute(() -> {
                Map<Integer, List<ValidationIssue>> marks = new java.util.TreeMap<>();
                List<ValidationIssue> shown = new ArrayList<>();
                for (ValidationIssue issue : issues) {
                    if (issue.severity() != Severity.ERROR && issue.severity() != Severity.FATAL
                        && issue.severity() != Severity.WARNING) {
                        continue;
                    }
                    shown.add(issue);
                    // A missing element has no line to mark: its ghost line carries the red mark.
                    int line = locations.missing(issue).isPresent() ? 0 : locations.line(issue);
                    if (line > 0) {
                        marks.computeIfAbsent(line, key -> new ArrayList<>()).add(issue);
                    }
                }
                List<XmlGutterMarks.Ghost> ghosts = XmlGutterMarks.ghostLines(locations, shown);
                Platform.runLater(() -> {
                    if (generation == gutterGeneration && !validationScreen.isOutdated()) {
                        xmlGutter.show(marks, ghosts);
                    }
                });
            });
        } catch (RuntimeException rejected) {
            xmlGutter.clear();
        }
    }

    private void preserveScrollPositionAfterToggle(Node toggledNode) {
        ScrollPane scroll = nearestScrollPane(toggledNode);
        if (scroll == null || scroll.getContent() == null) {
            return;
        }
        Bounds before = toggledNode.localToScene(toggledNode.getBoundsInLocal());
        if (before == null || !Double.isFinite(before.getMinY())) {
            return;
        }
        Runnable restore = () -> {
            Node content = scroll.getContent();
            if (content == null) {
                return;
            }
            scroll.applyCss();
            scroll.layout();
            if (content instanceof Parent parent) {
                parent.applyCss();
                parent.layout();
            }
            Bounds newViewport = scroll.getViewportBounds();
            Bounds after = toggledNode.localToScene(toggledNode.getBoundsInLocal());
            if (after == null || !Double.isFinite(after.getMinY())) {
                return;
            }
            double currentOffset = ScrollViewportMath.pixelOffset(
                content.getLayoutBounds().getHeight(),
                newViewport == null ? 0 : newViewport.getHeight(),
                scroll.getVvalue());
            double adjustedOffset = ScrollViewportMath.adjustPixelOffsetForViewportShift(
                currentOffset, before.getMinY(), after.getMinY());
            scroll.setVvalue(ScrollViewportMath.vvalueForPixelOffset(
                content.getLayoutBounds().getHeight(),
                newViewport == null ? 0 : newViewport.getHeight(),
                adjustedOffset));
        };
        // The first pulse applies the TitledPane skin/layout change. A second
        // queued callback runs after focus handling as well, preventing the
        // control from scrolling the enclosing lookup view back to its header.
        Platform.runLater(() -> Platform.runLater(restore));
    }

    private ScrollPane nearestScrollPane(Node node) {
        for (Node current = node == null ? null : node.getParent(); current != null;
            current = current.getParent()) {
            if (current instanceof ScrollPane scroll) {
                return scroll;
            }
        }
        return null;
    }

    private FacturxService service() {
        FacturxService current = service;
        if (stopping.get() || current == null || !serviceReady.get()) {
            throw new IllegalStateException("The invoice engine is still starting.");
        }
        return current;
    }

    private boolean ensureServiceReady(Runnable pendingAction) {
        if (stopping.get()) {
            return false;
        }
        if (serviceReady.get() && service != null) {
            return true;
        }
        if (pendingAction != null) {
            this.pendingServiceAction.set(pendingAction);
        }
        // An explicit command is a user-visible demand for the engine.  Start
        // it immediately instead of waiting for the deferred startup timer.
        initializeServiceAfterWindowShown();
        if (serviceInitializationFailure != null) {
            pendingServiceAction.set(null);
            status("Invoice engine unavailable: " + displayMessage(serviceInitializationFailure));
        } else {
            status("The invoice engine is starting. Your command runs as soon as it is ready.");
        }
        return false;
    }

    private void refreshCommandState() {
        boolean hasDocument = currentDocument != null;
        boolean engineReady = serviceReady.get() && service != null;
        boolean cdar = currentXmlCdar;
        if (cdar) {
            switchToFranceCtcForCdar();
        }
        commandStateUnsaved = hasUnsavedChanges();
        openButton.setDisable(busy || serviceInitializationFailure != null);
        refreshWorkArea();
        saveButton.setDisable(busy || !engineReady || !hasDocument
            || !(selectedOutput == null ? hasUnsavedChanges() : selectedOutput.hasUnsavedChanges()));
        saveAsButton.setDisable(busy || !engineReady || !hasDocument);
        validateSplit.setDisable(busy || !engineReady || !hasDocument);
        closeInvoiceDisabled.set(busy || !hasDocument);
        anonymizeDisabled.set(busy || !engineReady || !hasDocument || selectedXmlSyntax() == null);
        boolean hasPdf = hasDocument && currentDocument.sourceType() == InvoiceSourceType.PDF;
        repairPdfButton.setVisible(hasPdf);
        repairPdfButton.setManaged(hasPdf);
        repairPdfButton.setDisable(busy || !engineReady || !hasPdf || hasUnsavedChanges());
        validationEmptyStateButton.setDisable(busy || !engineReady || !hasDocument);
        visualizeEmptyStateButton.setDisable(busy || !engineReady || !hasDocument || cdar);
        renderAgainButton.setDisable(busy || !engineReady || !hasDocument || cdar);
        refreshConversionNotes();
        refreshValidateSplit();
        if (xmlEditor != null) {
            xmlEditor.setEditable(EditorEditability.mainEditor(busy, engineReady, hasDocument));
        }
        for (GeneratedXmlTabState generated : generatedXmlTabs) {
            generated.editor.setEditable(EditorEditability.generatedEditor(busy));
        }
        refreshDocumentModes();
        refreshPdfButtons();
        refreshVisualizationButtons();
    }

    private void selectFranceCtcForCdar() {
        if (isCurrentCdarXml()) {
            switchToFranceCtcForCdar();
        }
    }

    /**
     * CDAR messages are only validated by the France CTC rules. Switching is
     * automatic, so say so in the status bar and remember the note for the
     * "Opened ..." message that follows a file open.
     */
    private void switchToFranceCtcForCdar() {
        if (validationProfile.get() == ValidationProfile.FRANCE_CTC) {
            return;
        }
        validationProfile.set(ValidationProfile.FRANCE_CTC);
        automaticProfileNote = " Validation profile switched to France CTC because this is a CDAR message.";
        status(automaticProfileNote.strip());
    }

    private boolean isCurrentCdarXml() {
        return currentDocument != null && currentXmlCdar;
    }

    private void refreshPdfButtons() {
        if (pageLabel == null) {
            return;
        }
        boolean hasPdf = currentDocument != null && currentDocument.sourceType() == InvoiceSourceType.PDF;
        previousPageButton.setDisable(busy || pdfRendering || !hasPdf || currentPage <= 0);
        nextPageButton.setDisable(busy || pdfRendering || !hasPdf || currentPage + 1 >= pageCount);
        zoomOutButton.setDisable(busy || pdfRendering || !hasPdf);
        zoomInButton.setDisable(busy || pdfRendering || !hasPdf);
    }

    private void refreshVisualizationButtons() {
        if (visualizationPageLabel == null) {
            return;
        }
        boolean hasPreview = visualizationPdfBytes != null;
        previousVisualizationPageButton.setDisable(
            busy || visualizationRendering || !hasPreview || visualizationCurrentPage <= 0);
        nextVisualizationPageButton.setDisable(
            busy || visualizationRendering || !hasPreview
                || visualizationCurrentPage + 1 >= visualizationPageCount);
        visualizationZoomOutButton.setDisable(busy || visualizationRendering || !hasPreview);
        visualizationZoomInButton.setDisable(busy || visualizationRendering || !hasPreview);
        saveVisualizationButton.setDisable(busy || visualizationRendering || !hasPreview);
    }

    /**
     * The status-bar pill describes the selected document: a generated tab's
     * own save state while it is selected, otherwise the opened invoice's.
     * Before an invoice is open it keeps showing the engine state.
     */
    private void refreshDocumentState() {
        if (currentDocument == null) {
            return;
        }
        GeneratedXmlTabState generated = selectedOutput;
        boolean sourceDirty = hasUnsavedChanges();
        Path path = currentDocument.sourcePath();
        if (sourceTabButton != null) {
            updateSourceTab(path == null || path.getFileName() == null ? "Invoice" : path.getFileName().toString(), sourceDirty);
        }
        boolean unsaved = generated == null ? sourceDirty : generated.hasUnsavedChanges();
        String name = generated == null ? "Invoice" : generated.title;
        stateLabel.setText(unsaved ? "Unsaved" : "Saved");
        stateLabel.setAccessibleText(name + ": " + (unsaved ? "unsaved" : "saved"));
        stateLabel.getStyleClass().remove("document-unsaved");
        if (unsaved) {
            stateLabel.getStyleClass().add("document-unsaved");
        }
        if (xmlModeButton != null) {
            // A dot on the XML tab while the selected document's XML has unsaved edits.
            xmlModeButton.setText(unsaved ? "XML \u2022" : "XML");
            xmlModeButton.setAccessibleText(unsaved ? "XML, unsaved changes" : "XML");
        }
    }

    private boolean hasUnsavedChanges() {
        return currentDocument != null && xmlEditor != null && mainXmlSaved.differs();
    }

    private boolean confirmCloseWhileBusy() {
        ButtonType exitAndCancel = DesktopDialogs.riskyButton("Exit and cancel");
        ButtonType keepWorking = DesktopDialogs.cancelButton("Keep working");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.WARNING,
            "Operation in progress",
            "An operation is still in progress.",
            "Exiting cancels the operation. Any unsaved changes remain unsaved.",
            exitAndCancel, keepWorking);
        DesktopDialogs.useSafeDefault(alert);
        return alert.showAndWait().filter(exitAndCancel::equals).isPresent();
    }

    private boolean confirmDiscardUnsavedDocuments(String action) {
        List<GeneratedXmlTabState> dirtyGeneratedTabs = generatedXmlTabs.stream()
            .filter(GeneratedXmlTabState::hasUnsavedChanges)
            .toList();
        if (!hasUnsavedChanges() && dirtyGeneratedTabs.isEmpty()) {
            return true;
        }

        List<String> dirtyDocuments = new ArrayList<>();
        if (hasUnsavedChanges()) {
            dirtyDocuments.add("the current invoice XML");
        }
        for (GeneratedXmlTabState generatedTab : dirtyGeneratedTabs) {
            dirtyDocuments.add(generatedTab.documentLabel());
        }

        ButtonType saveAndReview = new ButtonType("Save", ButtonBar.ButtonData.OTHER);
        ButtonType discard = DesktopDialogs.riskyButton("Discard");
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.CONFIRMATION,
            "Unsaved changes",
            DesktopDialogs.unsavedChangesTitle(action),
            DesktopDialogs.unsavedChangesBody(dirtyDocuments),
            saveAndReview, discard, cancel);
        DesktopDialogs.useSafeDefault(alert);

        ButtonType choice = alert.showAndWait().orElse(cancel);
        if (choice.equals(saveAndReview)) {
            if (refusedWhileBusy()) {
                // The window stays open: nothing was saved.
                return false;
            }
            if (hasUnsavedChanges()) {
                showSourceXml();
                saveInvoice();
            } else {
                GeneratedXmlTabState generatedTab = dirtyGeneratedTabs.getFirst();
                selectDocument(generatedTab);
                saveGeneratedXml(generatedTab, !generatedTab.persisted);
            }
            return false;
        }
        return choice.equals(discard);
    }

    private boolean confirmDiscardGeneratedXml(GeneratedXmlTabState state) {
        if (!state.hasUnsavedChanges()) {
            return true;
        }

        ButtonType saveAndReview = new ButtonType("Save", ButtonBar.ButtonData.OTHER);
        ButtonType discard = DesktopDialogs.riskyButton("Discard");
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.CONFIRMATION,
            "Unsaved generated XML",
            "Close this generated XML without saving?",
            "Choose Save to select an output file, then close the tab after the save completes. Discarding cannot be undone.",
            saveAndReview, discard, cancel);
        DesktopDialogs.useSafeDefault(alert);

        ButtonType choice = alert.showAndWait().orElse(cancel);
        if (choice.equals(saveAndReview)) {
            saveGeneratedXml(state, !state.persisted);
            return false;
        }
        return choice.equals(discard);
    }

    private byte[] currentXmlBytes() {
        initializeXmlControls();
        return xmlEditor.getText().getBytes(StandardCharsets.UTF_8);
    }

    private ValidationProfile selectedValidationProfile() {
        ValidationProfile profile = validationProfile.get();
        return profile == null ? ValidationProfile.DEFAULT : profile;
    }

    /** A newly loaded (or closed) document starts with no undo history: Undo must never bring back another file's XML. */
    private void forgetXmlEditorHistory() {
        if (xmlEditor != null) {
            xmlEditor.forgetUndoHistory();
        }
    }

    private void setXmlEditorText(String text) {
        initializeXmlControls();
        xmlEditorRevision++;
        cancelPendingXmlEditorRefresh();
        xmlEditor.replaceText(text == null ? "" : text);
        if (xmlEditPause.getStatus() != Animation.Status.RUNNING) {
            // While a document loads the text listener schedules nothing; after
            // Format it has already scheduled a refresh, which highlights too.
            scheduleXmlHighlighting(xmlEditorRevision, xmlEditor.getText());
        }
    }

    private void resetXmlEditorToStart() {
        if (xmlEditor == null) {
            return;
        }
        xmlEditor.moveTo(0);
        xmlEditor.showParagraphAtTop(0);
        xmlEditor.requestFollowCaret();
    }

    private void clearVisualization() {
        closeVisualizationPdf();
        visualizationPdfBytes = null;
        visualizationAvailable.set(false);
        if (visualizationStack != null) {
            visualizationStack.release();
        }
        if (visualizationPageLabel != null) {
            visualizationPageLabel.setText("No preview");
        }
        visualizationCurrentPage = 0;
        visualizationPosition = null;
        visualizationPageCount = 0;
        visualizationZoom = 1.0;
        refreshVisualizationButtons();
    }

    /**
     * Highlights newly loaded XML off the JavaFX thread. The first pass in a
     * session runs cold and took 115-140 ms for a 0.25-1 MB invoice, which held
     * the window still right after it opened. An edit or another load changes
     * the revision, so stale spans are dropped.
     */
    private void scheduleXmlHighlighting(long revision, String text) {
        if (text.isEmpty()) {
            return;
        }
        var edit = xmlEdits.pending();
        pendingXmlEditorRefresh = editorRefreshExecutor.schedule(() -> {
            var highlighting = XmlSyntaxHighlighter.highlight(text, edit);
            Platform.runLater(() -> {
                if (!stopping.get() && revision == xmlEditorRevision && highlighting != null) {
                    XmlSyntaxHighlighter.apply(xmlEditor, xmlEdits, highlighting);
                }
            });
        }, 0, TimeUnit.MILLISECONDS);
    }

    /** An edit: anything computed for the old text is stale, and the next refresh waits for a typing pause. */
    private void scheduleXmlEditorRefresh() {
        xmlEditorRevision++;
        cancelPendingXmlEditorRefresh();
        xmlEditPause.playFromStart();
    }

    /** The typing pause ended: read the XML once and analyse it off the JavaFX thread. */
    private void startXmlEditorRefresh() {
        if (stopping.get() || xmlEditor == null) {
            return;
        }
        long revision = xmlEditorRevision;
        String text = xmlEditor.getText();
        var edit = xmlEdits.pending();
        try {
            pendingXmlEditorRefresh = editorRefreshExecutor.schedule(() -> {
                EditorRefresh refresh = createEditorRefresh(text, edit);
                Platform.runLater(() -> applyEditorRefresh(revision, refresh));
            }, 0, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException shuttingDown) {
            pendingXmlEditorRefresh = null;
        }
    }

    private static final String XML_NOT_WELL_FORMED = "XML is not currently well-formed.";

    private EditorRefresh createEditorRefresh(String text, XmlSyntaxHighlighter.Range edit) {
        var highlighting = XmlSyntaxHighlighter.highlight(text, edit);
        try {
            byte[] xml = text.getBytes(StandardCharsets.UTF_8);
            XmlInvoiceAnalysis analysis = service().analyzeXml(xml);
            String peppolDocumentType = currentDocument != null
                && currentDocument.sourceType() == InvoiceSourceType.PDF
                ? peppolService.determineDocumentTypeIdentifier(currentDocument,
                    analysis.peppolDocumentType())
                : analysis.peppolDocumentType();
            String peppolProcess = currentDocument != null && currentDocument.sourceType() == InvoiceSourceType.PDF
                ? "" : analysis.peppolProcess();
            return new EditorRefresh(
                highlighting,
                analysis.summary(),
                analysis.peppolEndpoints(),
                analysis.parties(),
                peppolDocumentType,
                peppolProcess,
                analysis.cdar(),
                analysis.cii(),
                analysis.ubl(),
                "");
        } catch (Exception e) {
            return new EditorRefresh(
                highlighting, null, List.of(), List.of(), "", "", false, false, false,
                XML_NOT_WELL_FORMED);
        }
    }

    private void applyEditorRefresh(long revision, EditorRefresh refresh) {
        if (stopping.get()
            || revision != xmlEditorRevision
            || loadingXml
            || currentDocument == null) {
            return;
        }
        if (refresh.highlighting() != null) {
            XmlSyntaxHighlighter.apply(xmlEditor, xmlEdits, refresh.highlighting());
        }
        if (!refresh.errorMessage().isBlank()) {
            currentXmlCdar = false;
            currentXmlCii = false;
            currentXmlUbl = false;
            refreshOverviewAfterEdit(null, List.of(), List.of());
            status(refresh.errorMessage());
            refreshCommandState();
            return;
        }
        // The edit repaired the XML: the status must not go on saying that it is broken.
        if (XML_NOT_WELL_FORMED.equals(statusLabel.getText())) {
            status("XML is well-formed again.");
        }
        currentXmlCdar = refresh.cdar();
        currentXmlCii = refresh.cii();
        currentXmlUbl = refresh.ubl();
        String refreshedProcess = refresh.peppolProcess() == null ? "" : refresh.peppolProcess();
        boolean invoiceTypeChanged = !Objects.equals(invoiceDocumentType, refresh.peppolDocumentType())
            || !invoiceProcess.equals(refreshedProcess);
        invoiceDocumentType = refresh.peppolDocumentType();
        invoiceProcess = refreshedProcess;
        if (invoiceTypeChanged) {
            participantLookupScreen.invoiceChanged();
        }
        refreshOverviewAfterEdit(refresh.summary(), refresh.peppolEndpoints(), refresh.parties());
        if (refresh.cdar()) {
            switchToFranceCtcForCdar();
        }
        refreshCommandState();
    }

    private void cancelPendingXmlEditorRefresh() {
        xmlEditPause.stop();
        if (pendingXmlEditorRefresh != null) {
            pendingXmlEditorRefresh.cancel(false);
            pendingXmlEditorRefresh = null;
        }
    }

    private enum InvalidSaveChoice { REVIEW, SAVE_ANYWAY, CANCEL }

    private InvalidSaveChoice confirmInvalidSave(ValidationReport report) {
        ButtonType review = new ButtonType("Review findings", ButtonBar.ButtonData.OTHER);
        ButtonType saveAnyway = DesktopDialogs.riskyButton("Save anyway");
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");
        boolean pdf = currentDocument != null && currentDocument.sourceType() == InvoiceSourceType.PDF;
        String saveAnywayGuidance = pdf
            ? "Saving anyway allows XML schema, profile, or business-rule findings. The embedded "
                + "XML must still be readable and the Factur-X attachment, XMP, PDF/A-3, and other "
                + "PDF safety checks must pass."
            : "Saving anyway writes the edited standalone XML even when its syntax, schema, profile, "
                + "or business-rule validation reports findings. Use this low-level option only when "
                + "you intentionally need an invalid XML file for testing.";
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.WARNING,
            "Save invalid invoice?",
            "Validation found " + ValidationUiPresentation.summary(report) + ".",
            ValidationUiPresentation.perSetCounts(report)
                + System.lineSeparator() + System.lineSeparator() + saveAnywayGuidance,
            review, saveAnyway, cancel);
        DesktopDialogs.expandableTechnicalDetails(
            alert, ValidationUiPresentation.formatValidationDetails(report));
        alert.getDialogPane().setExpanded(false);
        DesktopDialogs.useSafeDefault(alert);
        ButtonType selected = alert.showAndWait().orElse(cancel);
        if (selected.equals(review)) {
            return InvalidSaveChoice.REVIEW;
        }
        return selected.equals(saveAnyway) ? InvalidSaveChoice.SAVE_ANYWAY : InvalidSaveChoice.CANCEL;
    }

    private void showError(String title, String message) {
        showError(title, DesktopDialogs.describe(title, message));
    }

    private static final String REPLACES_OPEN_FILE =
        "Choose another file name: that file is open in Fakt-utils, and a copy is never saved over it.";

    /**
     * Whether a Save as target is the opened invoice or the file of another open output
     * ({@code self}, the output being saved, may keep its own file).
     */
    private boolean isOpenFile(Path target, GeneratedXmlTabState self) {
        List<Path> open = new ArrayList<>();
        if (currentDocument != null) {
            open.add(currentDocument.sourcePath());
        }
        for (GeneratedXmlTabState state : generatedXmlTabs) {
            if (state != self && state.outputPath != null) {
                open.add(state.outputPath);
            }
        }
        return isOneOf(target, open);
    }

    static boolean isOneOf(Path target, List<Path> files) {
        Path normalized = target.toAbsolutePath().normalize();
        for (Path file : files) {
            if (normalized.equals(file.toAbsolutePath().normalize())) {
                return true;
            }
            try {
                if (Files.isSameFile(target, file)) {
                    return true;
                }
            } catch (IOException | SecurityException unavailable) {
                // A new destination or a missing open file has only its path spelling to compare.
            }
        }
        return false;
    }

    /** The work finished, but showing its result threw: say so, without calling the work failed. */
    static DesktopDialogs.ErrorText resultNotShown(Throwable failure) {
        DesktopDialogs.ErrorText details = DesktopDialogs.describe("Display not refreshed", failure);
        return new DesktopDialogs.ErrorText(
            "The operation finished, but the window could not show its result.",
            "Close and reopen the file to see its current state.",
            details.technical());
    }

    private void showError(String title, Throwable failure) {
        showError(title, DesktopDialogs.describe(title, failure));
    }

    private void showError(String title, DesktopDialogs.ErrorText text) {
        // Report the outcome first: behind the dialog the status must not still say the work is running.
        status(title + ": " + text.summary());
        Alert alert = DesktopDialogs.alert(stage, Alert.AlertType.ERROR,
            title, text.summary(), text.nextStep(), ButtonType.OK);
        DesktopDialogs.expandableTechnicalDetails(alert, text.technical());
        alert.showAndWait();
    }

    private <T> void runBackgroundWork(
        String message,
        String failureTitle,
        BackgroundWork<T> work,
        Consumer<T> onSuccess
    ) {
        runWork(message, work, onSuccess, failure -> showError(failureTitle, failure), false);
    }

    private <T> void runBackgroundWork(
        String message,
        String failureTitle,
        BackgroundWork<T> work,
        Consumer<T> onSuccess,
        Consumer<Throwable> onFailure
    ) {
        runWork(message, work, onSuccess, onFailure, false);
    }

    /**
     * For operations that run in the one-shot worker process: the busy overlay
     * offers Cancel, which terminates that process. Operations that commit
     * files (save, repair) are never cancellable from the overlay.
     */
    private <T> void runCancellableWork(
        String message,
        String failureTitle,
        BackgroundWork<T> work,
        Consumer<T> onSuccess
    ) {
        runWork(message, work, onSuccess, failure -> showError(failureTitle, failure), true);
    }

    private <T> void runCancellableWork(
        String message,
        String failureTitle,
        BackgroundWork<T> work,
        Consumer<T> onSuccess,
        Consumer<Throwable> onFailure
    ) {
        runWork(message, work, onSuccess, onFailure, true);
    }

    /** Runs {@code next} as soon as the running work has ended well, as a part of it: the scrim stays as it is. */
    private void followWork(Runnable next) {
        if (busy) {
            followUp = next;
        } else {
            Platform.runLater(next);
        }
    }

    private <T> void runWork(
        String message,
        BackgroundWork<T> work,
        Consumer<T> onSuccess,
        Consumer<Throwable> onFailure,
        boolean cancellable
    ) {
        if (refusedWhileBusy()) {
            return;
        }

        cancelRequested = false;
        followUp = null;
        setBusy(true, message, cancellable);
        Task<T> task = new Task<>() {
            @Override
            protected T call() throws Exception {
                return work.run();
            }
        };
        currentTask = task;
        task.setOnSucceeded(event -> {
            currentTask = null;
            if (stopping.get()) {
                return;
            }
            Exception successHandlerException = null;
            try {
                onSuccess.accept(task.getValue());
                if (followUp == null) {
                    followUp = afterWork;
                    afterWork = null;
                }
            } catch (Exception e) {
                successHandlerException = e;
            } finally {
                setBusy(false, "");
            }
            // A finished operation never leaves its "...ing" message behind.
            if (message != null && message.equals(statusLabel.getText())) {
                status("Ready.");
            }
            if (successHandlerException != null) {
                // The work itself succeeded (a save wrote its file): do not report it as failed.
                showError("Display not refreshed", resultNotShown(successHandlerException));
            } else if (followUp != null && !cancelRequested) {
                Runnable next = followUp;
                followUp = null;
                busyScrim.continuing(next);
            }
        });
        task.setOnFailed(event -> {
            currentTask = null;
            if (stopping.get()) {
                return;
            }
            setBusy(false, "");
            if (cancelRequested) {
                finishCancelled(message);
            } else {
                onFailure.accept(task.getException());
            }
        });
        task.setOnCancelled(event -> {
            currentTask = null;
            if (!stopping.get()) {
                setBusy(false, "");
                finishCancelled(message);
            }
        });

        try {
            backgroundExecutor.execute(task);
        } catch (RuntimeException e) {
            currentTask = null;
            setBusy(false, "");
            onFailure.accept(e);
        }
    }

    /** True while other work runs; a command chosen then is not queued, and the status says why. */
    private boolean refusedWhileBusy() {
        if (!busy) {
            return false;
        }
        status("Wait for \"" + busyLabel.getText() + "\" to finish, then try again.");
        return true;
    }

    private void finishCancelled(String message) {
        cancelRequested = false;
        String operation = message == null ? "" : message.replaceAll("[.…]+$", "").strip();
        status((operation.isEmpty() ? "Operation" : operation) + " cancelled.");
    }

    /**
     * Terminates the running worker process. The task then fails with the
     * worker's CANCELLED result, which {@link #finishCancelled} reports; the
     * overlay stays up until the operation has actually unwound.
     */
    private void cancelCurrentWork() {
        if (currentTask == null || !busyCancellable || cancelRequested) {
            return;
        }
        cancelRequested = true;
        busyLabel.setText("Cancelling…");
        busyCancelButton.setDisable(true);
        // Stopping the process tree waits for it to end (up to twice its grace); the window must not.
        Thread.ofVirtual().name("peppol-utils-worker-cancel").start(workerClient::cancel);
        // Stopping the worker ends the work it was waiting on. Work stuck in this process
        // (rendering, say) does not end that way, so after a grace period the task is
        // abandoned: the overlay closes and the thread is left to finish or die on its own.
        Task<?> cancelling = currentTask;
        PauseTransition grace = new PauseTransition(CANCEL_GRACE_PERIOD);
        grace.setOnFinished(event -> {
            if (currentTask == cancelling && cancelling != null && !cancelling.isDone()) {
                cancelling.cancel(true);
            }
        });
        grace.play();
    }

    private void setBusy(boolean busy, String message) {
        setBusy(busy, message, false);
    }

    /**
     * Puts the progress scrim over the part of the window the work is about: the Document
     * card, the work area otherwise (the Start screen or an open page), so the
     * top bar, the Overview and the drawer stay in view. Commands, the XML editor and Tab
     * are already held while busy, so a smaller scrim lets nothing new start.
     */
    private void placeBusyOverlay() {
        StackPane host = appRoot;
        if (openPage == null && currentDocument != null && documentSlot != null && documentSlot.getScene() != null) {
            host = documentSlot;
        } else if (workArea != null && workArea.getScene() != null) {
            host = workArea;
        }
        if (host == null) {
            return;
        }
        if (busyOverlay.getParent() == host) {
            // A page opened since the last operation would cover it.
            busyOverlay.toFront();
            return;
        }
        if (busyOverlay.getParent() instanceof javafx.scene.layout.Pane parent) {
            parent.getChildren().remove(busyOverlay);
        }
        host.getChildren().add(busyOverlay);
        busyOverlay.getStyleClass().remove("busy-overlay-in-card");
        if (host == documentSlot) {
            busyOverlay.getStyleClass().add("busy-overlay-in-card");
        }
    }

    private void setBusy(boolean busy, String message, boolean cancellable) {
        this.busy = busy;
        this.busyCancellable = busy && cancellable;
        busyState.set(busy);
        if (stopping.get()) {
            return;
        }
        busyLabel.setText(message == null || message.isBlank() ? "Processing..." : message);
        if (busy) {
            if (commandPalette != null) {
                commandPalette.close();
            }
            placeBusyOverlay();
            busyScrim.show();
        } else {
            busyScrim.hide();
            busyPanel.setMaxSize(Region.USE_COMPUTED_SIZE, Region.USE_COMPUTED_SIZE);
            busyOverlay.getStyleClass().remove("validation-running");
            if (validationDrawer != null) {
                validationDrawer.setValidating(false);
            }
        }
        busyCancelButton.setVisible(busyCancellable);
        busyCancelButton.setManaged(busyCancellable);
        busyCancelButton.setDisable(false);
        if (busy) {
            focusBeforeBusy = scene == null ? null : scene.getFocusOwner();
            status(message);
            if (busyCancellable) {
                busyCancelButton.requestFocus();
            }
        } else {
            restoreFocusAfterBusy();
            heapRelease.workFinished();
        }
        refreshCommandState();
        if (!busy && afterWork != null) {
            Runnable next = afterWork;
            afterWork = null;
            if (!cancelRequested) {
                Platform.runLater(next);
            }
        }
    }

    /**
     * Hiding Cancel would otherwise leave focus nowhere, so it returns to the
     * control that started the operation while that control is still usable.
     */
    private void restoreFocusAfterBusy() {
        Node previous = focusBeforeBusy;
        focusBeforeBusy = null;
        if (scene == null) {
            return;
        }
        Node owner = scene.getFocusOwner();
        if ((owner == null || owner == busyCancelButton) && usableFocusTarget(previous)) {
            previous.requestFocus();
        }
    }

    private boolean usableFocusTarget(Node node) {
        return node != null && node.getScene() == scene && !node.isDisabled() && node.isVisible();
    }

    private void announce(String message) {
        status(message);
        announceStatus();
    }

    /**
     * A Peppol check runs in the background, so its outcome takes focus only
     * when focus is still in the panel the check was started from.
     */
    private void reportPeppolOutcome(String message, boolean focusInPanel) {
        // The results stay in the closed panel for when it opens again; the status bar has moved on.
        if (!lookupOpen) {
            return;
        }
        lookupStatus(message);
        if (focusInPanel) {
            announceStatus();
        }
    }

    /** A lookup or search message in the status bar; closing the panel brings back the one from before. */
    private void lookupStatus(String message) {
        if (!statusLabel.getText().equals(lookupStatusMessage)) {
            statusBeforeLookup = statusLabel.getText();
        }
        lookupStatusMessage = message;
        status(message);
    }

    /**
     * JavaFX has no live regions (checked on 21), so a screen reader hears a status message
     * only when the message takes focus. While an assistive technology is
     * active, the outcome of an operation the user started moves focus to the
     * status bar and Escape returns it; otherwise focus stays where it is. It
     * runs after the busy overlay closes, because success handlers run first.
     */
    private void announceStatus() {
        if (!Platform.isAccessibilityActive()) {
            return;
        }
        Platform.runLater(() -> {
            if (stopping.get() || busy || scene == null) {
                return;
            }
            Node owner = scene.getFocusOwner();
            if (owner != statusMessage) {
                statusReturnFocus = owner;
            }
            statusMessage.requestFocus();
        });
    }

    private boolean returnFocusFromStatus() {
        Node target = statusReturnFocus;
        statusReturnFocus = null;
        if (!usableFocusTarget(target)) {
            return false;
        }
        target.requestFocus();
        return true;
    }

    private String displayMessage(Throwable throwable) {
        if (throwable == null) {
            return "Unexpected error.";
        }
        String message = throwable.getMessage();
        return message == null || message.isBlank()
            ? throwable.getClass().getSimpleName()
            : message;
    }

    private void status(String message) {
        validationStatusMessage = null;
        statusLabel.getStyleClass().removeAll("status-fatal", "status-warning", "status-success");
        statusLabel.setText(message);
        statusMessage.getChildren().setAll(statusLabel);
        statusMessage.setAccessibleText(message);
    }

    private void saveStatus(String message, ValidationReport report, boolean reloadedCleanly) {
        if (reloadedCleanly
            && ValidationUiPresentation.blockingCount(report) == 0
            && ValidationUiPresentation.warningCount(report) == 0) {
            status(message);
            statusLabel.getStyleClass().add("status-success");
        } else {
            validationStatus(message, report);
        }
        announceStatus();
    }

    private void validationStatus(String message, ValidationReport report) {
        status(message);
        validationStatusMessage = message;
        long errorCount = ValidationUiPresentation.blockingCount(report);
        long warningCount = ValidationUiPresentation.warningCount(report);
        if (errorCount == 0 && warningCount == 0) {
            return;
        }

        String summary = ValidationUiPresentation.summary(report);
        int summaryStart = message.indexOf(summary);
        if (summaryStart < 0) {
            statusLabel.getStyleClass().add(errorCount > 0 ? "status-fatal" : "status-warning");
            return;
        }

        int summaryEnd = summaryStart + summary.length();
        Label prefix = statusSegment(message.substring(0, summaryStart), "");
        Label errors = statusSegment(
            ValidationUiPresentation.countLabel(errorCount, "error"), errorCount > 0 ? "status-fatal" : "");
        Label separator = statusSegment(", ", "");
        String warningStyle = errorCount == 0 && warningCount > 0 ? "status-warning" : "";
        Label warnings = statusSegment(ValidationUiPresentation.countLabel(warningCount, "warning"), warningStyle);
        Label suffix = statusSegment(message.substring(summaryEnd), "");
        statusMessage.getChildren().setAll(prefix, errors, separator, warnings, suffix);
        statusMessage.setAccessibleText(message);
    }

    private Label statusSegment(String text, String semanticStyle) {
        Label segment = new Label(text);
        segment.getStyleClass().add("status-segment");
        if (!semanticStyle.isBlank()) {
            segment.getStyleClass().add(semanticStyle);
        }
        return segment;
    }

    private CompletableFuture<Void> closeCurrentPdf() {
        releaseHiddenPdf.stop();
        pdfRenderGeneration++;
        pdfRendering = false;
        PDDocument pdf = currentPdf;
        currentPdf = null;
        if (pdf != null) {
            return closePdfAsync(pdf, "current");
        }
        return CompletableFuture.completedFuture(null);
    }

    /** Frees the original preview after a brief switch to XML, or immediately on other changes; the place in it and the zoom are kept for its return. */
    private void releasePdfPreview() {
        closeCurrentPdf();
        releasePdfStack();
        refreshPdfButtons();
    }

    private void releasePdfStack() {
        if (pdfStack != null && pdfStack.hasPages()) {
            pdfPosition = pdfStack.position();
            pdfStack.release();
        }
    }

    /** Frees the visualization preview of a hidden tab; its bytes, the place in it and its zoom are kept. */
    private void releaseVisualizationPreview() {
        closeVisualizationPdf();
        if (visualizationStack != null && visualizationStack.hasPages()) {
            visualizationPosition = visualizationStack.position();
            visualizationStack.release();
        }
        refreshVisualizationButtons();
    }

    private static byte[] readPreviewPdf(Path pdf) throws IOException {
        try (var input = Files.newInputStream(pdf)) {
            byte[] bytes = input.readNBytes((int) MAX_PREVIEW_PDF_BYTES + 1);
            if (bytes.length > MAX_PREVIEW_PDF_BYTES) {
                throw new IOException("The PDF is larger than the preview limit.");
            }
            return bytes;
        }
    }

    private void closeVisualizationPdf() {
        visualizationRenderGeneration++;
        visualizationRendering = false;
        PDDocument pdf = visualizationPdf;
        visualizationPdf = null;
        if (pdf != null) {
            closePdfAsync(pdf, "visualization");
        }
    }

    /**
     * PDFBox rendering and close both use the document monitor.  Queueing the
     * close on the background executor lets an in-flight render finish (or be
     * interrupted) without ever making the JavaFX event thread wait for it.
     */
    private CompletableFuture<Void> closePdfAsync(PDDocument pdf, String kind) {
        return closeResourceAsync(backgroundExecutor, () -> {
            synchronized (pdf) {
                pdf.close();
            }
        }, "peppol-utils-pdf-close-" + kind);
    }

    static CompletableFuture<Void> closeResourceAsync(
        java.util.concurrent.Executor executor,
        AutoCloseable resource,
        String fallbackThreadName
    ) {
        CompletableFuture<Void> completion = new CompletableFuture<>();
        Runnable close = () -> {
            try {
                resource.close();
                completion.complete(null);
            } catch (Exception exception) {
                completion.completeExceptionally(exception);
            }
        };
        try {
            executor.execute(close);
        } catch (RejectedExecutionException rejected) {
            Thread fallback = new Thread(close, fallbackThreadName);
            fallback.setDaemon(true);
            fallback.start();
        }
        return completion;
    }

    @Override
    public void stop() {
        stopping.set(true);
        prepareNext.stop();
        prepareLookup.stop();
        prepareXmlRows.stop();
        closeCurrentPdf();
        closeVisualizationPdf();
        peppolExecutor.shutdownNow();
        peppolLookupRunner.close();
        peppolDirectoryRunner.close();
        // Stop the worker first: its caller then cleans up the job directory before the
        // executor interrupts it.
        workerClient.close();
        backgroundExecutor.shutdownNow();
        editorRefreshExecutor.shutdownNow();
        NativeLibraryCache.releaseUsageLock();
        Platform.exit();
    }

    public static void main(String[] args) {
        // The native window, the JAR's relaunched JVM and the development launcher all enter here.
        System.setProperty("javafx.enablePreview", "true");
        smoothText(System.getProperties());
        launch(args);
    }

    /**
     * Smooths text in both directions on Windows. By default JavaFX asks DirectWrite for ClearType glyphs that
     * are smoothed only from left to right, so the curves of large text had steps at their tops and bottoms,
     * most of all in the XML at 200%. JavaFX reads the property once, before the first text is drawn.
     */
    static void smoothText(Properties properties) {
        if (properties.getProperty("os.name", "").startsWith("Windows")) {
            properties.putIfAbsent("prism.subpixeltext", "vertical");
        }
    }
}
