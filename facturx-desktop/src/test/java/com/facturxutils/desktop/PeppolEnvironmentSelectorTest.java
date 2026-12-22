package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.facturxutils.core.PeppolBillingCapability;
import com.facturxutils.core.PeppolDirectorySearchResult;
import com.facturxutils.core.PeppolDirectoryStatus;
import com.facturxutils.core.PeppolEnvironment;
import com.facturxutils.core.PeppolLookupResult;
import com.facturxutils.core.PeppolService;
import com.facturxutils.core.PeppolStatus;
import java.time.Instant;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import javafx.scene.text.Text;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PeppolEnvironmentSelectorTest {
    private static final String REASON =
        "Peppol lookup failed: Failed to contact the SMP server: org.apache.hc.client5.http.HttpHostConnectException";
    /** The lookup column of a 1290 px window at 200 % text scaling is 387 px wide. */
    private static final double LOOKUP_COLUMN = 387;

    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    @Test
    void aFailedLookupShowsTheShortStateOnly() {
        PeppolLookupResult failed = new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.LOOKUP_FAILED, PeppolBillingCapability.UNKNOWN, Instant.EPOCH, REASON);

        String state = PeppolEnvironmentSelector.stateLabel(failed, false);

        assertEquals(Messages.text("lookup.failed"), state);
        assertFalse(state.contains("SMP"));
        // The full reason stays available to the result body and the tooltip.
        assertEquals(Messages.text("lookup.failed") + " — " + REASON,
            PeppolDetailsView.formatPeppolRegistration(failed, false));
    }

    @Test
    void theStateWordsAreTheShortRegistrationStates() {
        PeppolLookupResult registered = new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.REGISTERED, PeppolBillingCapability.SUPPORTED, Instant.EPOCH, "");
        PeppolLookupResult unregistered = new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, Instant.EPOCH, "");

        assertEquals(Messages.text("registered"), PeppolEnvironmentSelector.stateLabel(registered, false));
        assertEquals(Messages.text("not.registered"), PeppolEnvironmentSelector.stateLabel(unregistered, false));
        assertEquals(Messages.text("checking"), PeppolEnvironmentSelector.stateLabel(null, true));
        assertEquals(Messages.text("not.checked"), PeppolEnvironmentSelector.stateLabel(null, false));
    }

    @Test
    void bothOptionsShowTheirFullNameAtTheLookupColumnWidth() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<String> shown = onFxThread(() -> shownTexts(LOOKUP_COLUMN));
        List<String> roomy = onFxThread(() -> shownTexts(LOOKUP_COLUMN + 120));

        // 1.8.2 cut these to "Pro..." and "Tes..." because the radio capped its text at prefWidth.
        assertTrue(shown.contains(Messages.text("production")), shown.toString());
        assertTrue(shown.contains(Messages.text("test")), shown.toString());
        assertFalse(shown.stream().anyMatch(text -> text.contains("…")), shown.toString());
        // With room, the short state reads beside the mark.
        assertTrue(roomy.contains(Messages.text("not.registered")), roomy.toString());
        assertTrue(roomy.contains(Messages.text("registered")), roomy.toString());
        assertFalse(roomy.stream().anyMatch(text -> text.contains("…")), roomy.toString());
    }

    @Test
    void theCardsShareTheRowEquallyAndTheWholeCardSelects() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Double> widths = new ArrayList<>();
        List<PeppolEnvironment> chosen = new ArrayList<>();
        boolean[] testSelected = new boolean[1];
        onFxThread(() -> {
            GridPane selector = selectorIn(LOOKUP_COLUMN, PeppolEnvironment.PRODUCTION, chosen);
            for (Node card : selector.getChildren()) {
                widths.add(card.getLayoutBounds().getWidth());
            }
            // A click on the card, away from the radio, chooses that environment.
            Node testCard = selector.getChildren().get(1);
            testCard.getOnMouseClicked().handle(new MouseEvent(MouseEvent.MOUSE_CLICKED,
                0, 0, 0, 0, MouseButton.PRIMARY, 1, false, false, false, false,
                true, false, false, true, false, false, null));
            testSelected[0] = ((RadioButton) testCard.lookup(".peppol-environment-option")).isSelected();
            return null;
        });

        assertEquals(2, widths.size());
        assertEquals(widths.get(0), widths.get(1), 1.0);
        assertTrue(testSelected[0]);
        assertEquals(List.of(PeppolEnvironment.TEST), chosen);
    }

    @Test
    void bothCardsAlwaysShowTheirStateAndStackItWhenTight() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<Double> wideHeights = new ArrayList<>();
        List<Double> narrowHeights = new ArrayList<>();
        List<String> wide = onFxThread(() -> {
            GridPane selector = selectorIn(LOOKUP_COLUMN + 120, PeppolEnvironment.TEST, new ArrayList<>());
            selector.getChildren().forEach(card -> wideHeights.add(card.getLayoutBounds().getHeight()));
            return visibleStateTexts(selector);
        });
        List<String> column = onFxThread(() ->
            visibleStateTexts(selectorIn(LOOKUP_COLUMN, PeppolEnvironment.TEST, new ArrayList<>())));
        List<String> narrow = onFxThread(() -> {
            GridPane selector = selectorIn(150, PeppolEnvironment.TEST, new ArrayList<>());
            selector.getChildren().forEach(card -> narrowHeights.add(card.getLayoutBounds().getHeight()));
            return visibleStateTexts(selector);
        });

        // 1.9.4 hid the state text of a card too narrow for one line, and the Test card could
        // lose it while Production kept it. Now both cards show it at every width.
        List<String> both = List.of(Messages.text("not.registered"), Messages.text("registered"));
        assertEquals(both, wide);
        assertEquals(both, column);
        assertEquals(both, narrow);
        // Wide, the state reads beside the name; narrow, under it, in both cards alike.
        assertEquals(wideHeights.get(0), wideHeights.get(1), 0.5);
        assertEquals(narrowHeights.get(0), narrowHeights.get(1), 0.5);
        assertTrue(narrowHeights.get(0) > wideHeights.get(0) + 8,
            "narrow " + narrowHeights + ", wide " + wideHeights);
    }

    @Test
    void notRegisteredIsAQuietAnswerNotAWarning() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        List<String> marks = onFxThread(() -> {
            GridPane selector = selectorIn(LOOKUP_COLUMN, PeppolEnvironment.TEST, new ArrayList<>());
            List<String> classes = new ArrayList<>();
            for (Node icon : selector.lookupAll(".peppol-registration-icon")) {
                classes.addAll(icon.getStyleClass());
            }
            return classes;
        });
        // Production is not registered, Test is: a grey mark and a green one, and no warning.
        assertTrue(marks.contains("peppol-registration-neutral"), marks.toString());
        assertTrue(marks.contains("peppol-registration-registered"), marks.toString());
        assertFalse(marks.contains("peppol-registration-warning"), marks.toString());
    }

    @Test
    void theResultLineNamesTheIdentifierAndWhenBothNetworksWereChecked() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        Node line = onFxThread(() ->
            ParticipantLookupScreen.resultLine("0225:123456789", Messages.text("status.checked", "15:25")));
        assertEquals(Messages.text("results.for.format", "0225:123456789", Messages.text("status.checked", "15:25")), line.getAccessibleText());
        List<String> texts = new ArrayList<>();
        for (Node label : ((Pane) line).getChildren()) {
            texts.add(((Label) label).getText());
        }
        assertEquals(List.of("0225:123456789", "· " + Messages.text("status.checked", "15:25")), texts);
        // The pending text occupies the time slot from the first frame.
        Node running = onFxThread(() -> ParticipantLookupScreen.resultLine("0225:123456789", ""));
        assertEquals(2, ((Pane) running).getChildren().size());
        assertEquals(Messages.text("results.for.format", "0225:123456789", Messages.text("checking.production.and.test")), running.getAccessibleText());
    }

    @Test
    void aHeadingPartOnItsOwnLineStartsWithoutTheSeparator() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        onFxThread(() -> {
            String checked = Messages.text("status.checked", "15:25");
            var line = (Pane) ParticipantLookupScreen.resultLine("0225:123456789", checked);
            var scene = new Scene(new javafx.scene.layout.VBox(line), 600, 200);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            var status = (Label) line.getChildren().get(1);
            for (var expected : java.util.List.of(java.util.Map.entry(600.0, "· " + checked),
                java.util.Map.entry(150.0, checked), java.util.Map.entry(600.0, "· " + checked))) {
                line.setMaxWidth(expected.getKey());
                scene.getRoot().applyCss();
                scene.getRoot().layout();
                assertEquals(expected.getValue(), status.getText(), "width " + expected.getKey());
            }
            return null;
        });
    }

    @Test
    void lookupHeadingAndNetworkSwitchKeepTheTabsStillAsAnswersArrive() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        onFxThread(() -> {
            var results = new EnumMap<PeppolEnvironment, PeppolLookupResult>(PeppolEnvironment.class);
            var selector = new PeppolEnvironmentSelector(new PeppolService(), () -> "", () -> "");
            var tabs = new Label("Overview");
            var panel = new javafx.scene.layout.VBox(10);
            panel.getStyleClass().add("lookup-page");
            var scene = new Scene(panel, 600, 300);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            for (int width : new int[] {290, 320, 346, 363, 384, 400, 445, 600}) {
                panel.resize(width, 300);
                results.clear();
                double y = 0;
                for (int count = 0; count <= 2; count++) {
                    if (count > 0) {
                        var environment = PeppolEnvironment.values()[count - 1];
                        results.put(environment, new PeppolLookupResult(environment, PeppolStatus.NOT_REGISTERED,
                            PeppolBillingCapability.UNKNOWN, Instant.EPOCH, ""));
                    }
                    Node title = ParticipantLookupScreen.resultLine("9930:de551109944",
                        count == 2 ? Messages.text("status.checked", "11:59") : "");
                    var cards = selector.render(results, PeppolEnvironment.PRODUCTION, unused -> {}, count < 2);
                    panel.getChildren().setAll(title, cards, tabs);
                    for (int pass = 0; pass < 3; pass++) {
                        panel.applyCss();
                        panel.layout();
                    }
                    if (count == 0) {
                        y = tabs.getLayoutY();
                    } else {
                        assertEquals(y, tabs.getLayoutY(), 0.5, "width " + width + ", replies " + count);
                    }
                    var status = (Label) title.lookup(".lookup-result-checked");
                    assertEquals(status.getText(), ((Text) status.lookup(".text")).getText());
                }
            }
            return null;
        });
    }

    @Test
    void directoryResultStatesFitTheNarrowPanel() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        onFxThread(() -> {
            var production = PeppolEnvironment.PRODUCTION;
            var test = PeppolEnvironment.TEST;
            var answers = new EnumMap<PeppolEnvironment, PeppolDirectorySearchResult>(PeppolEnvironment.class);
            answers.put(production, new PeppolDirectorySearchResult(production,
                PeppolDirectoryStatus.FOUND, Instant.EPOCH, 45, 0, List.of(), -1, ""));
            answers.put(test, PeppolDirectorySearchResult.rateLimited(test, Instant.EPOCH, 30));
            var cards = DirectoryResults.tiles(answers, production, false, unused -> {});
            var panel = new javafx.scene.layout.VBox(cards);
            panel.getStyleClass().add("lookup-page");
            var scene = new Scene(panel, 298, 200);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            panel.applyCss();
            panel.resize(298 + panel.getInsets().getLeft() + panel.getInsets().getRight(), 200);
            panel.layout();
            var labels = cards.lookupAll(".peppol-environment-state-text");
            assertEquals(2, labels.size());
            for (Node node : labels) {
                Label label = (Label) node;
                assertEquals(label.getText(), ((Text) label.lookup(".text")).getText());
            }
            return null;
        });
    }

    @Test
    void directorySearchAndItsTimestampUseTheSameSpace() throws Exception {
        assumeTrue(toolkit, "JavaFX toolkit unavailable");
        onFxThread(() -> {
            var query = new com.facturxutils.core.PeppolDirectoryQuery("Example", "BE", true, 0);
            var running = (Pane) ParticipantLookupScreen.searchLine(query, "");
            var finished = (Pane) ParticipantLookupScreen.searchLine(query, Messages.text("status.searched", "10:15"));
            var panel = new javafx.scene.layout.VBox(running, finished);
            var scene = new Scene(panel, 600, 300);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            panel.applyCss();
            for (int width = 280; width < 600; width += 5) {
                assertEquals(running.prefHeight(width), finished.prefHeight(width), 0.5);
            }
            assertTrue(running.getAccessibleText().endsWith(Messages.text("status.checking")));
            assertTrue(finished.getAccessibleText().endsWith(Messages.text("status.searched", "10:15")));
            return null;
        });
    }

    private static List<String> visibleStateTexts(GridPane selector) {
        List<String> texts = new ArrayList<>();
        for (Node label : selector.lookupAll(".peppol-environment-state-text")) {
            if (label instanceof Label state && state.isManaged() && state.isVisible()) {
                texts.add(state.getText());
            }
        }
        return texts;
    }

    private static List<String> shownTexts(double width) {
        GridPane selector = selectorIn(width, PeppolEnvironment.TEST, new ArrayList<>());
        List<String> texts = new ArrayList<>();
        // A Labeled ellipsizes into the Text node of its skin, so read what that node shows.
        for (Node text : selector.lookupAll(".text")) {
            if (text instanceof Text shown) {
                texts.add(shown.getText());
            }
        }
        for (Node label : selector.lookupAll(".peppol-environment-state-text")) {
            if (label instanceof Label state && state.lookup(".text") == null) {
                texts.add(state.getText());
            }
        }
        return texts;
    }

    private static GridPane selectorIn(double width, PeppolEnvironment selected,
        List<PeppolEnvironment> chosen) {
        PeppolEnvironmentSelector selector = new PeppolEnvironmentSelector(
            new PeppolService(), () -> "", () -> "");
        EnumMap<PeppolEnvironment, PeppolLookupResult> results = new EnumMap<>(PeppolEnvironment.class);
        results.put(PeppolEnvironment.PRODUCTION, new PeppolLookupResult(PeppolEnvironment.PRODUCTION,
            PeppolStatus.NOT_REGISTERED, PeppolBillingCapability.UNKNOWN, Instant.EPOCH, ""));
        results.put(PeppolEnvironment.TEST, new PeppolLookupResult(PeppolEnvironment.TEST,
            PeppolStatus.REGISTERED, PeppolBillingCapability.SUPPORTED, Instant.EPOCH, ""));
        GridPane grid = selector.render(results, selected, chosen::add, false);
        Pane column = new StackPane(grid);
        column.getStyleClass().add("lookup-page");
        assertTrue(grid.getStyleClass().contains("environment-segments"));
        column.setPrefWidth(width);
        column.setMaxWidth(width);
        column.setMinWidth(width);
        Scene scene = new Scene(column, width, 120);
        scene.getStylesheets().add(
            FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
        // Two passes let the skins settle their text after the stylesheet fonts apply.
        column.applyCss();
        column.layout();
        column.applyCss();
        column.layout();
        return grid;
    }

    private static <T> T onFxThread(Supplier<T> work) throws Exception {
        CompletableFuture<T> result = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                result.complete(work.get());
            } catch (Throwable failure) {
                result.completeExceptionally(failure);
            }
        });
        return result.get(30, TimeUnit.SECONDS);
    }
}
