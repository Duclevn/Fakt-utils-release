package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.isInside;
import static com.facturxutils.desktop.DesktopUi.peppolStatusWords;

import com.facturxutils.core.FacturxException;
import com.facturxutils.core.PeppolDirectoryMatch;
import com.facturxutils.core.PeppolDirectoryQuery;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolParticipantId;
import com.facturxutils.core.PeppolService;
import com.facturxutils.core.PeppolStatus;
import com.facturxutils.desktop.worker.WorkerDirectorySearches;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javafx.geometry.Insets;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.layout.FlowPane;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;

/**
 * The results of a standalone Peppol participant lookup across the Production
 * and Test networks, or of a Peppol Directory search. The text is typed in the
 * lookup panel's field (see {@link LookupPage}), so this screen only shows the
 * outcome: {@link #lookUp(String)} starts a live lookup of a participant ID, and
 * {@link #search(PeppolDirectoryQuery)} searches the Production and Test
 * Directories for other text. A Directory result opens the live lookup of its
 * participant, with a link back to the results. Directory results always say
 * where they come from: the Directory can lag behind the SMP. It is independent
 * of the opened invoice; state is confined to the JavaFX application thread.
 */
final class ParticipantLookupScreen {
    private static final String SEPARATOR = "· ";
    private static final DateTimeFormatter PEPPOL_TIME_FORMAT = DateTimeFormatter
        .ofPattern("HH:mm")
        .withZone(ZoneId.systemDefault());

    private final PeppolService peppolService;
    private final PeppolLookupRunner lookupRunner;
    private final PeppolDirectoryRunner directoryRunner;
    private final PeppolEnvironmentSelector environmentSelector;
    private final PeppolDetailsView detailsView;
    private final BooleanSupplier stopping;
    // Reports a finished lookup in the status bar; true when focus is still on
    // this screen, so a screen reader may be moved to the outcome.
    private final BiConsumer<String, Boolean> announcer;

    private Node resultHeading;
    private final Label participantLookupMessage = new Label();
    private final VBox participantLookupResults = new VBox(10);
    private final EnumMap<PeppolEnvironment, PeppolLookupResult> participantLookupEnvironmentResults =
        new EnumMap<>(PeppolEnvironment.class);
    private PeppolEnvironment selectedParticipantLookupEnvironment = PeppolEnvironment.PRODUCTION;
    private PeppolDetailsTab selectedParticipantLookupDetailTab = PeppolDetailsTab.OVERVIEW;
    private PeppolParticipantId participantLookupId;
    /** "checked 15:25 in Production and Test" once both answers are in; empty while a lookup runs. */
    private String participantLookupChecked = "";
    private long participantLookupGeneration;
    private boolean participantLookupRunning;
    private String problem;
    // The Directory search: its first-page query, the last page and every result shown per environment.
    private boolean showingSearch;
    private boolean lookupFromSearch;
    private PeppolDirectoryQuery searchQuery;
    private final EnumMap<PeppolEnvironment, PeppolDirectorySearchResult> searchResults =
        new EnumMap<>(PeppolEnvironment.class);
    private final EnumMap<PeppolEnvironment, List<PeppolDirectoryMatch>> searchMatches =
        new EnumMap<>(PeppolEnvironment.class);
    private final java.util.EnumSet<PeppolEnvironment> loadingMore = java.util.EnumSet.noneOf(PeppolEnvironment.class);
    private final EnumMap<PeppolEnvironment, String> moreProblems = new EnumMap<>(PeppolEnvironment.class);
    /** Pages loaded per environment: the next page to ask for. Rows are not counted, see {@link DirectoryResults#hasMore}. */
    private final EnumMap<PeppolEnvironment, Integer> searchPages = new EnumMap<>(PeppolEnvironment.class);
    private PeppolEnvironment selectedSearchEnvironment = PeppolEnvironment.PRODUCTION;
    private String searchChecked = "";
    private long searchGeneration;
    private boolean searchRunning;
    private Consumer<String> showText = text -> { };
    private Consumer<String> searchText = text -> { };
    private Consumer<PeppolDirectoryQuery> widenSearch = query -> { };
    private Consumer<String> openResult = text -> { };
    private Runnable runningChanged = () -> { };
    // The shown result list and its footer, so "Show 20 more" appends rows instead of rebuilding the page.
    private VBox shownList;
    private VBox shownFooter;
    private PeppolEnvironment shownEnvironment;
    private Button shownMore;
    private VBox lookupContent;
    private ScrollPane lookupScroll;
    // The field and button are disabled while a lookup runs and the results are
    // rebuilt as answers arrive; focus goes back to the control it was on.
    private final FocusKeeper focusKeeper = new FocusKeeper(() -> lookupContent, () -> resultHeading);

    ParticipantLookupScreen(PeppolService peppolService,
        PeppolLookupRunner lookupRunner,
        PeppolDirectoryRunner directoryRunner,
        PeppolEnvironmentSelector environmentSelector,
        PeppolDetailsView detailsView,
        BooleanSupplier stopping,
        BiConsumer<String, Boolean> announcer) {
        this.peppolService = peppolService;
        this.lookupRunner = lookupRunner;
        this.directoryRunner = directoryRunner;
        this.environmentSelector = environmentSelector;
        this.detailsView = detailsView;
        this.stopping = stopping;
        this.announcer = announcer;
    }

    boolean lookupRunning() {
        return participantLookupRunning;
    }

    boolean searchRunning() {
        return searchRunning;
    }

    /** True while the Directory results, not a lookup, are on the screen. */
    boolean showingSearch() {
        return showingSearch;
    }

    /** The text of the Directory search on the screen (running or answered), or null when none is shown. */
    String shownSearchText() {
        return showingSearch && searchQuery != null ? searchQuery.text() : null;
    }

    /**
     * The panel actions the screen's links use: put text in the field without running
     * anything, search the Directory for a text, run the shown search again with one
     * filter fewer, and open a Directory result's live lookup.
     */
    void setPageLinks(Consumer<String> showText, Consumer<String> searchText,
        Consumer<PeppolDirectoryQuery> widenSearch, Consumer<String> openResult) {
        this.showText = showText;
        this.searchText = searchText;
        this.widenSearch = widenSearch;
        this.openResult = openResult;
    }

    /** Called on the JavaFX thread whenever a lookup or a Directory search starts or ends. */
    void setRunningListener(Runnable runningChanged) {
        this.runningChanged = runningChanged;
    }

    private void updateRunning() {
        runningChanged.run();
    }

    /** Why the last identifier was rejected, or null when it was accepted. */
    String problem() {
        return problem;
    }

    /** Only input errors need a separate row. Progress and time share the result heading. */
    ScrollPane pane() {
        participantLookupMessage.getStyleClass().addAll("utility-message", "utility-message-error");
        participantLookupMessage.setWrapText(true);
        participantLookupMessage.setMaxWidth(Double.MAX_VALUE);
        participantLookupMessage.visibleProperty().bind(participantLookupMessage.textProperty().isNotEmpty());
        participantLookupMessage.managedProperty().bind(participantLookupMessage.visibleProperty());

        participantLookupResults.setFillWidth(true);
        participantLookupResults.setMinWidth(0);
        participantLookupResults.setMaxWidth(Double.MAX_VALUE);
        renderParticipantLookupResults();

        VBox content = new VBox(10, participantLookupMessage, participantLookupResults);
        lookupContent = content;
        content.setPadding(new Insets(16));
        // The 920px column width is in em in the stylesheet (.utility-content) so it follows the zoom.
        content.getStyleClass().add("utility-content");
        StackPane canvas = new StackPane(content);
        canvas.setAlignment(Pos.TOP_CENTER);
        canvas.getStyleClass().add("utility-canvas");
        ScrollPane scroll = new ScrollPane(canvas);
        scroll.setFitToWidth(true);
        scroll.setHbarPolicy(ScrollPane.ScrollBarPolicy.NEVER);
        // The vertical bar's room is always kept, so opening a document type that makes the results
        // taller than the panel does not narrow them and move every line; the bar shows only then.
        scroll.setVbarPolicy(ScrollPane.ScrollBarPolicy.ALWAYS);
        scroll.getStyleClass().add("utility-scroll");
        PeppolDetailsView.configurePeppolDetailScroll(scroll, canvas, content);
        lookupScroll = scroll;
        return scroll;
    }

    /**
     * Looks the typed identifier up on both networks. The lookup is an explicit
     * user action and always live. Returns false, with {@link #problem()} set and
     * shown on the page, when the identifier cannot be parsed or a lookup is
     * already running.
     */
    boolean lookUp(String text) {
        return lookUp(text, false);
    }

    /** The live lookup of a Directory result; its results carry a link back to the Directory results. */
    boolean lookUpFromSearch(String text) {
        return lookUp(text, true);
    }

    private boolean lookUp(String text, boolean fromSearch) {
        if (participantLookupRunning) {
            return false;
        }
        PeppolParticipantId participantId;
        try {
            participantId = peppolService.parseParticipantId(text);
        } catch (FacturxException | IllegalArgumentException e) {
            showProblem(Messages.detailedError(e));
            return false;
        }
        problem = null;
        showingSearch = false;
        lookupFromSearch = fromSearch && searchQuery != null;
        start(participantId);
        if (lookupFromSearch) {
            // A result opened from the Test Directory shows its Test answer first.
            selectedParticipantLookupEnvironment = selectedSearchEnvironment;
            renderParticipantLookupResults();
        }
        return true;
    }

    /** A rejected identifier or search text: shown over the results, which stay as they were. */
    void showProblem(String message) {
        problem = message;
        participantLookupMessage.setText(message);
        if (participantLookupId == null && !showingSearch) {
            renderParticipantLookupResults();
        }
    }

    /**
     * Searches the Production and Test Peppol Directories, one page each. The search is
     * an explicit user action; it sends only the query and its filters. Directory data is
     * what participants last published, so the results say so and open live lookups.
     */
    void search(PeppolDirectoryQuery query) {
        if (searchRunning) {
            return;
        }
        long generation = ++searchGeneration;
        searchQuery = query.pageIndex() == 0 ? query
            : new PeppolDirectoryQuery(query.text(), query.countryCode(), query.billingInvoicesOnly(), 0);
        searchResults.clear();
        searchMatches.clear();
        searchPages.clear();
        loadingMore.clear();
        moreProblems.clear();
        selectedSearchEnvironment = PeppolEnvironment.PRODUCTION;
        searchChecked = "";
        showingSearch = true;
        lookupFromSearch = false;
        problem = null;
        searchRunning = true;
        updateRunning();
        participantLookupMessage.setText("");
        renderParticipantLookupResults();
        PeppolDirectoryQuery sent = searchQuery;
        List<WorkerDirectorySearches.Search> searches = new ArrayList<>();
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            searches.add(new WorkerDirectorySearches.Search(sent, environment));
        }
        directoryRunner.search(searches, results -> acceptSearch(generation, sent, results));
    }

    private void acceptSearch(long generation, PeppolDirectoryQuery query, List<PeppolDirectorySearchResult> results) {
        if (stopping.getAsBoolean() || generation != searchGeneration) {
            return;
        }
        for (PeppolDirectorySearchResult result : results) {
            searchResults.put(result.environment(), result);
            searchMatches.put(result.environment(), new ArrayList<>(result.matches()));
            searchPages.put(result.environment(), 1);
        }
        searchRunning = false;
        updateRunning();
        searchChecked = Messages.text("status.searched", PEPPOL_TIME_FORMAT.format(results.stream()
            .map(PeppolDirectorySearchResult::checkedAt)
            .max(Instant::compareTo)
            .orElse(Instant.now())));
        // Production first, unless only Test found something.
        if (foundCount(PeppolEnvironment.PRODUCTION) == 0 && foundCount(PeppolEnvironment.TEST) > 0) {
            selectedSearchEnvironment = PeppolEnvironment.TEST;
        }
        renderParticipantLookupResults();
        if (showingSearch) {
            announcer.accept(DirectoryResults.outcome(query, searchResults), focusInside());
        }
    }

    private int foundCount(PeppolEnvironment environment) {
        PeppolDirectorySearchResult result = searchResults.get(environment);
        return result != null && result.status() == PeppolDirectoryStatus.FOUND ? result.totalCount() : 0;
    }

    /** "Show 20 more": the next page of the shown environment, added under the results already shown. */
    private void loadMore(PeppolEnvironment environment) {
        PeppolDirectorySearchResult last = searchResults.get(environment);
        int pages = searchPages.getOrDefault(environment, 0);
        if (searchQuery == null || searchRunning || loadingMore.contains(environment)
            || !DirectoryResults.hasMore(last, pages)) {
            return;
        }
        long generation = searchGeneration;
        PeppolDirectoryQuery next = new PeppolDirectoryQuery(searchQuery.text(), searchQuery.countryCode(),
            searchQuery.billingInvoicesOnly(), pages);
        int firstNew = searchMatches.getOrDefault(environment, List.of()).size();
        loadingMore.add(environment);
        moreProblems.remove(environment);
        if (shownEnvironment == environment && shownMore != null) {
            // In place: the button keeps the focus while it says the page is loading.
            shownMore.setText(Messages.text("loading.status"));
            shownMore.setAccessibleHelp(Messages.text("environment.loading", Messages.environment(environment)));
            shownFooter.getChildren().removeIf(node -> node.getStyleClass().contains("directory-more-problem"));
        } else {
            renderParticipantLookupResults();
        }
        directoryRunner.search(List.of(new WorkerDirectorySearches.Search(next, environment)),
            results -> acceptMore(generation, environment, firstNew, results.getFirst()));
    }

    private void acceptMore(long generation, PeppolEnvironment environment, int firstNew,
        PeppolDirectorySearchResult result) {
        if (stopping.getAsBoolean() || generation != searchGeneration) {
            return;
        }
        loadingMore.remove(environment);
        Scene scene = lookupContent == null ? null : lookupContent.getScene();
        // The new rows take the focus only from the button that asked for them; focus the user has
        // moved since (back to the field, say) stays where it is.
        boolean onMore = shownMore != null && scene != null && scene.getFocusOwner() == shownMore;
        PeppolDirectorySearchResult before = searchResults.get(environment);
        List<PeppolDirectoryMatch> shown = searchMatches.computeIfAbsent(environment, ignored -> new ArrayList<>());
        String problemText = null;
        if (result.status() == PeppolDirectoryStatus.FOUND) {
            // An empty page means the Directory has fewer results than it counted: the list is complete.
            searchResults.put(environment, result);
            if (!result.matches().isEmpty()) {
                shown.addAll(result.matches());
                searchPages.merge(environment, 1, Integer::sum);
            }
        } else {
            problemText = result.status() == PeppolDirectoryStatus.RATE_LIMITED
                ? Messages.text("the.peppol.directory.asks.to.wait.before.format", DirectoryResults.waitAdvice(result.retryAfterSeconds()))
                : Messages.text("more.results.could.not.be.loaded.format", result.message());
            moreProblems.put(environment, problemText);
        }
        boolean totalChanged = before != null && searchResults.get(environment).totalCount() != before.totalCount();
        if (!showingSearch) {
            return;
        }
        if (environment != selectedSearchEnvironment) {
            if (totalChanged) {
                // The other environment's tile shows the new count.
                renderParticipantLookupResults();
            }
            return;
        }
        if (shownEnvironment == environment && shownList != null && !totalChanged) {
            for (int index = firstNew; index < shown.size(); index++) {
                shownList.getChildren().add(DirectoryResults.row(shown.get(index), index, openResult));
            }
            fillFooter(environment);
        } else {
            renderParticipantLookupResults();
        }
        if (onMore && lookupContent != null) {
            Node target = FocusKeeper.find(lookupContent, "directory-result:" + firstNew);
            if (target == null) {
                target = shownMore != null ? shownMore
                    : FocusKeeper.find(lookupContent, "directory-result:" + (shown.size() - 1));
            }
            if (target != null) {
                target.requestFocus();
            }
        }
        announcer.accept(problemText != null ? problemText
            : Messages.text("search.showing", DirectoryResults.count(shown.size()),
                DirectoryResults.results(searchResults.get(environment).totalCount()), Messages.environment(environment)), onMore);
    }

    /** True when the keyboard focus is in the panel around the results, the field included. */
    private boolean focusInside() {
        Node scope = lookupScroll != null && lookupScroll.getParent() != null
            ? lookupScroll.getParent() : lookupContent;
        Scene scene = scope == null ? null : scope.getScene();
        return scene != null && isInside(scene.getFocusOwner(), scope);
    }

    /** Back from a Directory result's lookup to the Directory results, which are not searched again. */
    private void backToSearch() {
        if (searchQuery == null) {
            return;
        }
        showingSearch = true;
        showText.accept(searchQuery.text());
        participantLookupMessage.setText("");
        renderParticipantLookupResults();
        if (!searchRunning && !searchResults.isEmpty()) {
            // The status bar goes back to the search too, not to the lookup that was left.
            announcer.accept(DirectoryResults.outcome(searchQuery, searchResults), false);
        }
        if (lookupContent != null) {
            Node selected = FocusKeeper.find(lookupContent, "directory-environment:" + selectedSearchEnvironment.name());
            if (selected != null) {
                selected.requestFocus();
            }
        }
    }

    private void start(PeppolParticipantId participantId) {
        long generation = ++participantLookupGeneration;
        participantLookupId = participantId;
        participantLookupChecked = "";
        participantLookupEnvironmentResults.clear();
        selectedParticipantLookupEnvironment = PeppolEnvironment.PRODUCTION;
        selectedParticipantLookupDetailTab = PeppolDetailsTab.OVERVIEW;
        participantLookupRunning = true;
        updateRunning();
        participantLookupMessage.setText("");
        renderParticipantLookupResults();
        AtomicInteger remaining = new AtomicInteger(PeppolEnvironment.values().length);
        List<PeppolLookupRunner.Lookup> lookups = new ArrayList<>();
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            lookups.add(new PeppolLookupRunner.Lookup(participantId, environment,
                result -> acceptParticipantLookupResult(generation, participantId, result, remaining)));
        }
        lookupRunner.lookup(lookups);
    }

    private void acceptParticipantLookupResult(long generation, PeppolParticipantId participantId,
        PeppolLookupResult result, AtomicInteger remaining) {
        if (stopping.getAsBoolean()
            || generation != participantLookupGeneration
            || !participantId.equals(participantLookupId)) {
            return;
        }
        participantLookupEnvironmentResults.put(result.environment(), result);
        boolean finished = remaining.decrementAndGet() == 0;
        if (finished) {
            participantLookupRunning = false;
            updateRunning();
            // Replace the pending text beside the identifier without inserting or removing a row.
            participantLookupChecked = Messages.text("status.checked", PEPPOL_TIME_FORMAT.format(participantLookupEnvironmentResults.values().stream()
                    .map(PeppolLookupResult::checkedAt)
                    .max(Instant::compareTo)
                    .orElse(Instant.now())));
        }
        if (!showingSearch) {
            renderParticipantLookupResults();
        }
        if (finished && !showingSearch) {
            // The panel around the results holds the identifier field too: focus there counts.
            announcer.accept(lookupOutcome(participantId, participantLookupEnvironmentResults), focusInside());
        }
    }

    /** The outcome of a finished lookup, per environment, for the status bar. */
    static String lookupOutcome(PeppolParticipantId participantId,
        Map<PeppolEnvironment, PeppolLookupResult> results) {
        StringBuilder outcome = new StringBuilder(Messages.text("search.finished", participantId.displayValue()));
        String separator = " ";
        for (PeppolEnvironment environment : PeppolEnvironment.values()) {
            PeppolLookupResult result = results.get(environment);
            if (result != null) {
                outcome.append(separator).append(Messages.environment(environment)).append(' ')
                    .append(peppolStatusWords(result.status()));
                separator = ", ";
            }
        }
        return outcome.append('.').toString();
    }

    /**
     * The identifier and the current lookup status, followed on completion by the check time
     * ("9930:DE150625857 · checked 15:25 in Production and Test"). It wraps after the identifier.
     */
    static Node resultLine(String identifier, String checked) {
        Label participant = new Label(identifier);
        participant.setMinWidth(0);
        participant.getStyleClass().add("utility-results-title");
        FlowPane line = headingLine(participant);
        line.setAlignment(Pos.CENTER_LEFT);
        String status = checked == null || checked.isBlank() ? Messages.text("checking.production.and.test") : checked;
        line.getChildren().add(statusLabel(status, Messages.text("status.checked", "00:00")));
        line.getStyleClass().add("lookup-result-heading");
        line.setAccessibleRole(javafx.scene.AccessibleRole.TEXT);
        line.setAccessibleText(Messages.text("results.for.format", identifier, status));
        return line;
    }

    /**
     * The heading wraps its parts after the identifier or title. A part that starts a line of its own drops the
     * separator in front of it; its width stays reserved, so the wrap point does not depend on it.
     */
    private static FlowPane headingLine(Label first) {
        return new FlowPane(6, 2, first) {
            @Override
            protected void layoutChildren() {
                super.layoutChildren();
                double lineStart = first.getLayoutX() + 0.5;
                for (Node child : getManagedChildren()) {
                    if (child != first && child instanceof Label part) {
                        String words = (String) part.getUserData();
                        part.setText(part.getLayoutX() <= lineStart ? words : SEPARATOR + words);
                    }
                }
            }
        };
    }

    /** Use the same wrap point before and after the two environments answer. */
    private static Label statusLabel(String status, String completed) {
        Label label = new Label(SEPARATOR + status);
        label.setUserData(status);
        label.getStyleClass().add("lookup-result-checked");
        label.setMinWidth(0);
        var measure = new javafx.scene.text.Text(SEPARATOR + completed);
        measure.fontProperty().bind(label.fontProperty());
        label.prefWidthProperty().bind(javafx.beans.binding.Bindings.createDoubleBinding(
            () -> Math.ceil(measure.getLayoutBounds().getWidth()) + 2, measure.layoutBoundsProperty()));
        return label;
    }

    /**
     * The open invoice changed (opened, closed, or its XML edited): a shown lookup result says again
     * whether the participant supports this invoice, instead of keeping the verdict for the one before.
     */
    void invoiceChanged() {
        if (!showingSearch && participantLookupId != null) {
            renderParticipantLookupResults();
        }
    }

    private void renderParticipantLookupResults() {
        focusKeeper.beforeRebuild();
        resultHeading = null;
        participantLookupResults.getChildren().clear();
        shownList = null;
        shownFooter = null;
        shownEnvironment = null;
        shownMore = null;

        if (showingSearch && searchQuery != null) {
            renderSearchResults();
            focusKeeper.afterRebuild();
            return;
        }

        if (participantLookupId == null) {
            Label empty = new Label(problem == null
                ? Messages.text("type.a.company.name.a.vat.number")
                : Messages.text("nothing.was.looked.up.correct.the.text"));
            empty.setWrapText(true);
            empty.getStyleClass().add("utility-empty-state");
            participantLookupResults.getChildren().add(empty);
            focusKeeper.afterRebuild();
            return;
        }

        if (lookupFromSearch && searchQuery != null) {
            participantLookupResults.getChildren().add(backLink());
        }
        resultHeading = resultLine(participantLookupId.displayValue(), participantLookupChecked);
        participantLookupResults.getChildren().add(resultHeading);
        PeppolEnvironment selectedEnvironment = shownEnvironment(selectedParticipantLookupEnvironment,
            participantLookupEnvironmentResults, participantLookupRunning);
        selectedParticipantLookupEnvironment = selectedEnvironment;
        participantLookupResults.getChildren().add(environmentSelector.render(
            participantLookupEnvironmentResults,
            selectedEnvironment,
            environment -> {
                selectedParticipantLookupEnvironment = environment;
                renderParticipantLookupResults();
            },
            participantLookupRunning));
        PeppolLookupResult result = participantLookupEnvironmentResults.get(selectedEnvironment);
        participantLookupResults.getChildren().add(detailsView.render(
            result,
            selectedParticipantLookupDetailTab,
            detailTab -> {
                selectedParticipantLookupDetailTab = detailTab;
            },
            false));
        // Keep the tabs in place when the last answer adds a Directory suggestion.
        if (notRegisteredAnywhere(participantLookupRunning, participantLookupEnvironmentResults)) {
            participantLookupResults.getChildren().add(directorySuggestion(participantLookupId));
        }
        focusKeeper.afterRebuild();
    }

    /**
     * The environment whose answer the lookup shows. While the lookup runs, the chosen one
     * waits for its own answer (a Test result opened from the Directory keeps Test even when
     * Production answers first); a finished lookup without it shows another.
     */
    static PeppolEnvironment shownEnvironment(PeppolEnvironment selected,
        Map<PeppolEnvironment, PeppolLookupResult> results, boolean running) {
        if (running || results.isEmpty() || results.containsKey(selected)) {
            return selected;
        }
        return results.keySet().iterator().next();
    }

    /** True once a finished lookup found the participant registered in neither network. */
    static boolean notRegisteredAnywhere(boolean running, Map<PeppolEnvironment, PeppolLookupResult> results) {
        if (running || results.size() != PeppolEnvironment.values().length) {
            return false;
        }
        return results.values().stream().allMatch(result -> result.status() == PeppolStatus.NOT_REGISTERED);
    }

    /**
     * Under an identifier registered nowhere: a link that searches the Directory for its
     * value, which can find the participant under another identifier scheme.
     */
    private Node directorySuggestion(PeppolParticipantId participantId) {
        String value = participantId.value().strip();
        Hyperlink link = new Hyperlink(Messages.text("directory.query", value));
        link.getStyleClass().add("directory-suggestion-link");
        link.setAccessibleHelp(Messages.text("the.participant.may.be.registered.under.another.format", value));
        FocusKeeper.tag(link, "directory-suggestion");
        link.setOnAction(event -> searchText.accept(value));
        Label note = new Label(Messages.text("registered.in.neither.network.under.this.identifier"));
        note.setWrapText(true);
        note.setMinWidth(0);
        note.getStyleClass().add("utility-message");
        FlowPane line = new FlowPane(6, 2, note, link);
        line.setAlignment(Pos.CENTER_LEFT);
        line.getStyleClass().add("directory-suggestion");
        return line;
    }

    private Node backLink() {
        Hyperlink link = new Hyperlink(Messages.text("directory.results.for.format", DirectoryResults.quoted(searchQuery)));
        link.setGraphic(DesktopUi.zoomedSize(new StackPane(DesktopUi.zoomedIcon(DesktopUi.PREVIOUS_ICON,
            DesktopUi.ICON_INLINE, "directory-back-glyph")), 14, 14));
        link.getStyleClass().add("directory-back-link");
        link.setAccessibleText(Messages.text("back.to.the.directory.results.for.format", searchQuery.text()));
        FocusKeeper.tag(link, "directory-back");
        link.setOnAction(event -> backToSearch());
        return link;
    }

    private void renderSearchResults() {
        List<Node> children = participantLookupResults.getChildren();
        resultHeading = searchLine(searchQuery, searchChecked);
        children.add(resultHeading);
        children.add(DirectoryResults.sourceNote());
        children.add(DirectoryResults.tiles(searchResults, selectedSearchEnvironment, searchRunning, environment -> {
            selectedSearchEnvironment = environment;
            renderParticipantLookupResults();
        }));
        PeppolEnvironment environment = selectedSearchEnvironment;
        PeppolDirectorySearchResult result = searchResults.get(environment);
        if (result == null) {
            children.add(stateBox(searchRunning
                ? Messages.text("environment.searching", Messages.environment(environment))
                : Messages.text("environment.idle", Messages.environment(environment)), null));
            return;
        }
        switch (result.status()) {
            case FAILED -> children.add(stateBox(Messages.text("environment.failed", Messages.environment(environment))
                + (result.message().isBlank() ? "" : "\n" + result.message()), "directory-state-failed"));
            case RATE_LIMITED -> children.add(stateBox(Messages.text("environment.retry", Messages.environment(environment),
                DirectoryResults.waitAdvice(result.retryAfterSeconds())),
                "directory-state-wait"));
            case FOUND -> renderMatches(environment);
        }
    }

    private void renderMatches(PeppolEnvironment environment) {
        List<Node> children = participantLookupResults.getChildren();
        List<PeppolDirectoryMatch> matches = searchMatches.getOrDefault(environment, List.of());
        if (matches.isEmpty()) {
            String where = searchQuery.countryCode().isEmpty() ? ""
                : Messages.text("country.filter", java.util.Objects.requireNonNullElse(
                    CountryNames.name(searchQuery.countryCode()), searchQuery.countryCode()));
            VBox box = new VBox(8);
            Label none = new Label(Messages.text("environment.none", Messages.environment(environment),
                DirectoryResults.quoted(searchQuery), where, searchQuery.billingInvoicesOnly()
                    ? Messages.text("and.receives.billing.invoices") : "."));
            none.setWrapText(true);
            none.getStyleClass().add("directory-state-title");
            Label hint = new Label(Messages.text("not.every.peppol.participant.publishes.its.details"));
            hint.setWrapText(true);
            hint.getStyleClass().add("utility-message");
            box.getChildren().addAll(none, hint);
            if (!searchQuery.countryCode().isEmpty() || searchQuery.billingInvoicesOnly()) {
                // One filter fewer, on the search named above (not on what the field holds now): the country
                // first, keeping the invoice filter; then the invoice filter.
                boolean country = !searchQuery.countryCode().isEmpty();
                PeppolDirectoryQuery wider = new PeppolDirectoryQuery(searchQuery.text(), "",
                    country && searchQuery.billingInvoicesOnly(), 0);
                Button widen = new Button(country ? Messages.text("search.all.countries") : Messages.text("search.without.the.invoice.filter"));
                widen.setAccessibleHelp(Messages.text("searches.the.peppol.directory.again.for.format", searchQuery.text())
                    + (country ? Messages.text("in.every.country") : Messages.text("without.the.invoice.filter")));
                FocusKeeper.tag(widen, "directory-widen");
                widen.setOnAction(event -> widenSearch.accept(wider));
                box.getChildren().add(widen);
            }
            box.getStyleClass().add("directory-state");
            children.add(box);
            return;
        }
        VBox list = new VBox();
        list.setMinWidth(0);
        list.getStyleClass().add("directory-result-list");
        for (int index = 0; index < matches.size(); index++) {
            list.getChildren().add(DirectoryResults.row(matches.get(index), index, openResult));
        }
        children.add(list);
        shownList = list;
        shownEnvironment = environment;
        shownFooter = new VBox(participantLookupResults.getSpacing());
        shownFooter.setMinWidth(0);
        children.add(shownFooter);
        fillFooter(environment);
    }

    /** Under the shown rows: the count, "Show 20 more", a failed page's message and the 1,000 limit. */
    private void fillFooter(PeppolEnvironment environment) {
        PeppolDirectorySearchResult result = searchResults.get(environment);
        int shown = searchMatches.getOrDefault(environment, List.of()).size();
        int pages = searchPages.getOrDefault(environment, 0);
        List<Node> children = shownFooter.getChildren();
        children.clear();
        shownMore = null;
        Label count = new Label(Messages.text("showing.format", DirectoryResults.count(shown), DirectoryResults.results(result.totalCount())));
        count.setMinWidth(0);
        count.getStyleClass().add("directory-count");
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        HBox footer = new HBox(8, count, spacer);
        footer.setAlignment(Pos.CENTER_LEFT);
        footer.getStyleClass().add("directory-footer");
        boolean more = DirectoryResults.hasMore(result, pages);
        if (more) {
            int next = DirectoryResults.nextPageSize(result, pages);
            boolean loading = loadingMore.contains(environment);
            Button button = new Button(loading ? Messages.text("loading.status") : Messages.text("show.format", next));
            button.setMinWidth(Region.USE_PREF_SIZE);
            button.setAccessibleHelp(loading
                ? Messages.text("environment.loading", Messages.environment(environment))
                : Messages.text("environment.next", next, Messages.environment(environment)));
            FocusKeeper.tag(button, "directory-more");
            button.setOnAction(event -> loadMore(environment));
            footer.getChildren().add(button);
            shownMore = button;
        }
        children.add(footer);
        String moreProblem = moreProblems.get(environment);
        if (moreProblem != null) {
            Label problemLabel = new Label(moreProblem);
            problemLabel.setWrapText(true);
            problemLabel.getStyleClass().addAll("utility-message", "utility-message-error", "directory-more-problem");
            children.add(problemLabel);
        }
        if (!more && pages > PeppolDirectoryQuery.MAX_PAGE_INDEX
            && result.totalCount() > PeppolDirectoryQuery.MAX_RESULTS) {
            Label limit = new Label(Messages.text("the.peppol.directory.serves.the.first.format", DirectoryResults.count(PeppolDirectoryQuery.MAX_RESULTS)));
            limit.setWrapText(true);
            limit.getStyleClass().add("utility-message");
            children.add(limit);
        }
    }

    /** A Directory state line; {@code styleClass} marks a failure or a wait, null a pending search. */
    private static Node stateBox(String text, String styleClass) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMinWidth(0);
        label.setMaxWidth(Double.MAX_VALUE);
        label.getStyleClass().add("directory-state");
        if (styleClass != null) {
            label.getStyleClass().add(styleClass);
        }
        return label;
    }

    /** The title line of a Directory search: the text, its filters, and when it was searched. */
    static Node searchLine(PeppolDirectoryQuery query, String checked) {
        Label title = new Label(Messages.text("directory.results.for.format", DirectoryResults.quoted(query)));
        title.setMinWidth(0);
        title.getStyleClass().add("utility-results-title");
        FlowPane line = headingLine(title);
        line.setAlignment(Pos.CENTER_LEFT);
        StringBuilder accessible = new StringBuilder(Messages.text("peppol.directory.results.for")).append(query.text());
        String filters = DirectoryResults.filters(query);
        if (!filters.isBlank()) {
            line.getChildren().add(statusLabel(filters, filters));
            accessible.append(", ").append(filters);
        }
        String status = checked == null || checked.isBlank() ? Messages.text("status.checking") : checked;
        line.getChildren().add(statusLabel(status, Messages.text("status.searched", "00:00")));
        accessible.append(", ").append(status);
        line.getStyleClass().add("lookup-result-heading");
        line.setAccessibleRole(javafx.scene.AccessibleRole.TEXT);
        line.setAccessibleText(accessible.toString());
        return line;
    }
}
