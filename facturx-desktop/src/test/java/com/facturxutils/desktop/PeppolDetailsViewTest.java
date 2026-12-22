package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.facturxutils.core.PeppolEndpointMetadataStatus;
import com.facturxutils.core.PeppolInvoiceSupport;
import com.facturxutils.core.PeppolProcessEndpointSupport;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Pane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class PeppolDetailsViewTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    @Test
    void documentTooltipAddsTheFullIdentifierBelowTheName() {
        String identifier = "busdox-docid-qns::urn:oasis:names:specification:ubl:schema:xsd:Invoice-2::Invoice##"
            + "urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0::2.1";

        assertEquals("XRechnung UBL Invoice V3.0\n" + identifier,
            PeppolDetailsView.documentTooltip("XRechnung UBL Invoice V3.0", identifier));
        assertEquals("Other document", PeppolDetailsView.documentTooltip("Other document", ""));
    }

    @Test
    void theFourTabsStayOnOneLineInThePanelAtEveryZoom() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        for (double zoom : new double[] {1.0, 1.25}) {
            CompletableFuture<double[]> done = new CompletableFuture<>();
            double zoomed = zoom;
            Platform.runLater(() -> {
                try {
                    PeppolDetailsView view = new PeppolDetailsView(new com.facturxutils.core.PeppolService(),
                        () -> "", () -> "", node -> { });
                    Pane tabs = view.peppolDetailsTabs(null, PeppolDetailsTab.OVERVIEW, tab -> { });
                    // The panel is 387 px wide at zoom 1, less its gutters.
                    double available = 340 * zoomed;
                    StackPane column = new StackPane(tabs);
                    column.setStyle("-fx-font-size: " + (12.0 * zoomed) + "px;");
                    column.setMinWidth(available);
                    column.setPrefWidth(available);
                    column.setMaxWidth(available);
                    Scene scene = new Scene(column, available, 120);
                    scene.getStylesheets().add(
                        FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
                    column.applyCss();
                    column.layout();
                    column.applyCss();
                    column.layout();
                    double top = tabs.getChildren().get(0).getLayoutY();
                    double sameRow = tabs.getChildren().stream()
                        .filter(child -> Math.abs(child.getLayoutY() - top) < 0.5).count();
                    done.complete(new double[] {sameRow, tabs.getChildren().size(), tabs.prefWidth(-1), available,
                        tabs instanceof HBox ? 1 : 0});
                } catch (Throwable failure) {
                    done.completeExceptionally(failure);
                }
            });
            double[] measured = done.get(60, TimeUnit.SECONDS);
            assertEquals(1, measured[4], "a row that cannot wrap");
            assertEquals(measured[1], measured[0], "all tabs on one line at zoom " + zoom);
            assertTrue(measured[2] <= measured[3],
                "the row (" + measured[2] + ") fits the panel (" + measured[3] + ") at zoom " + zoom);
        }
    }

    @Test
    void keepsPrimarySummaryCheckingStateSeparateFromParticipantNotCheckedState() {
        assertEquals(Messages.text("checking"), PeppolDetailsView.formatPeppolRegistration(null, true));
        assertEquals(Messages.text("not.checked"), PeppolDetailsView.formatPeppolRegistration(null, false));
    }

    @Test
    void explainsTruncatedEndpointMetadataWithoutConflatingItWithMissingOrFailed() {
        String truncated = PeppolDetailsView.endpointMetadataMessage(
            PeppolEndpointMetadataStatus.TRUNCATED);

        assertEquals(Messages.text("endpoint.metadata.was.not.fetched.because.the"), truncated);
        assertNotEquals(truncated, PeppolDetailsView.endpointMetadataMessage(
            PeppolEndpointMetadataStatus.MISSING));
        assertNotEquals(truncated, PeppolDetailsView.endpointMetadataMessage(
            PeppolEndpointMetadataStatus.FAILED));
    }

    @Test
    void namesSupportStatesInPlainWordsForScreenReaders() {
        // The status icon is drawn beside the text; a glyph in the text would be
        // read aloud as "heavy check mark" and can render as a missing glyph.
        for (PeppolInvoiceSupport support : PeppolInvoiceSupport.values()) {
            assertPlainWords(PeppolDetailsView.formatPeppolDocumentSupport(support));
        }
        for (PeppolProcessEndpointSupport support : PeppolProcessEndpointSupport.values()) {
            assertPlainWords(PeppolDetailsView.formatPeppolEndpointSupport(support));
        }
        assertEquals("Published by SMP",
            PeppolDetailsView.formatPeppolDocumentSupport(PeppolInvoiceSupport.SUPPORTED));
    }

    private static void assertPlainWords(String text) {
        assertTrue(Character.isLetter(text.codePointAt(0)), text);
        assertTrue(text.codePoints().allMatch(point -> point < 0x2000), text);
    }

    @Test
    void theCountsOnTheTabsGiveWayBeforeTheNamesWhenThePanelIsNarrow() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        CompletableFuture<boolean[]> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                PeppolDetailsView.TabStrip strip = new PeppolDetailsView.TabStrip(10);
                for (String name : new String[] {Messages.text("overview"), "SMP & AP", Messages.text("business.card"), Messages.text("documents.tab")}) {
                    javafx.scene.control.ToggleButton button = new javafx.scene.control.ToggleButton(name);
                    button.setUserData(PeppolDetailsTab.values()[strip.getChildren().size()]);
                    javafx.scene.control.Label badge = new javafx.scene.control.Label("12");
                    button.setGraphic(badge);
                    button.setContentDisplay(javafx.scene.control.ContentDisplay.RIGHT);
                    strip.getChildren().add(button);
                    strip.counted.add(new PeppolDetailsView.Counted(button, badge));
                }
                StackPane root = new StackPane(strip);
                new Scene(root, 900, 80);
                root.applyCss();
                root.layout();
                boolean wide = strip.countsShown();
                double full = strip.prefWidth(-1);
                root.setMinWidth(full - 40);
                root.setMaxWidth(full - 40);
                root.resize(full - 40, 80);
                for (int pass = 0; pass < 3; pass++) {
                    root.applyCss();
                    root.layout();
                }
                boolean narrow = strip.countsShown();
                boolean badgesGone = strip.counted.stream().allMatch(entry -> entry.button().getGraphic() == null);
                root.resize(280, 80);
                root.layout();
                assertEquals(Messages.text("card"), strip.counted.get(2).button().getText());
                assertEquals(Messages.text("documents"), strip.counted.get(3).button().getText());
                root.resize(full + 40, 80);
                for (int pass = 0; pass < 3; pass++) {
                    root.applyCss();
                    root.layout();
                }
                assertEquals(Messages.text("business.card"), strip.counted.get(2).button().getText());
                done.complete(new boolean[] {wide, narrow, badgesGone, strip.countsShown()});
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        boolean[] result = done.get(60, TimeUnit.SECONDS);
        assertTrue(result[0], "counts shown when the row fits");
        assertFalse(result[1], "counts hidden when it does not");
        assertTrue(result[2], "the badges are taken off the buttons, not just hidden");
        assertTrue(result[3], "counts come back when the panel widens");
    }

    @Test
    void aDocumentNameGivesWayRestFirstAndNeverOverflows() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        CompletableFuture<double[]> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                javafx.scene.control.Label main = new javafx.scene.control.Label("UBL Credit Note");
                javafx.scene.control.Label rest = new javafx.scene.control.Label("Peppol BIS Billing 3.0 CreditNote");
                PeppolDetailsView.DocumentName name = new PeppolDetailsView.DocumentName(main, rest);
                HBox row = new HBox(name);
                StackPane root = new StackPane(row);
                new Scene(root, 900, 40);
                root.applyCss();
                root.layout();
                double mainPref = main.prefWidth(-1);
                double restPref = rest.prefWidth(-1);
                // Room for the main part and only part of the rest.
                double narrow = mainPref + 8 + restPref / 2;
                name.resize(narrow, name.prefHeight(-1));
                name.layout();
                double mainAtNarrow = name.mainWidth();
                double restAtNarrow = name.remainderWidth();
                // Less room than the main part alone.
                double tiny = mainPref / 2;
                name.resize(tiny, name.prefHeight(-1));
                name.layout();
                done.complete(new double[] {mainPref, mainAtNarrow, restAtNarrow, narrow,
                    name.mainWidth(), name.remainderWidth(), tiny, name.minWidth(-1)});
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        double[] r = done.get(60, TimeUnit.SECONDS);
        assertEquals(r[0], r[1], 1.0, "the main part stays whole while the rest gives way");
        assertTrue(r[1] + 8 + r[2] <= r[3] + 1.0, "the name stays inside its width");
        assertTrue(r[2] > 0, "part of the rest still shows");
        assertTrue(r[4] <= r[6] + 0.5, "the main part shrinks when there is less room than it needs");
        assertEquals(0, r[5], 0.01, "the rest is gone first");
        assertEquals(0, r[7], 0.01, "the name never holds the row open");
    }
}
