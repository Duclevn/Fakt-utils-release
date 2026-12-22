package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.InvoiceSummary;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.TextArea;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class InvoiceOverviewLayoutTest {
    @BeforeAll
    static void toolkit() throws Exception {
        FxToolkit.require();
    }

    /** A translated value such as "380 (Handelsrechnung)" wraps between words, never inside one. */
    @Test
    void noWordOfAValueBreaksInTheNarrowestCard() throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> {
            InvoiceOverview overview = new InvoiceOverview(endpoint -> { });
            for (String type : List.of("380", "381", "384", "389", "261", "326", "386", "751", "875", "876", "877")) {
                overview.update(new InvoiceSummary("TEST-1", type, "2026-12-08", "Test Seller SARL", "Test Buyer SAS",
                    "EUR", 1, "0.00", "0.00", "0.00", "", "", "", ""), "Standalone XML", List.of(), List.of());
                StackPane root = layOutNarrow(overview);
                for (var node : root.lookupAll(".overview-value")) {
                    TextArea value = (TextArea) node;
                    assertTrue(InvoiceOverview.WordKeepingRows.longestWord(value) <= value.getWidth(), value.getText());
                }
            }
            return null;
        });
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }

    /** The rows themselves, in every language: a long word moves under its caption, a URN stays beside it. */
    @Test
    void aWordTooLongForItsColumnTakesTheLineBelowTheCaption() throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> {
            var rows = new InvoiceOverview.WordKeepingRows();
            var captions = List.of(new Label("Typ"), new Label("URN"), new Label("Kurz"));
            var values = List.of(new TextArea("380 (Handelsrechnungsgutschrift)"),
                new TextArea("urn:cen.eu:en16931:2017#compliant#urn:xeinkauf.de:kosit:xrechnung_3.0"),
                new TextArea("Rechnung"));
            for (int row = 0; row < 3; row++) {
                captions.get(row).setMinWidth(80);
                captions.get(row).setPrefWidth(80);
                values.get(row).setPrefWidth(0);
                rows.add(captions.get(row), 0, row);
                rows.add(values.get(row), 1, row);
            }
            new Scene(new StackPane(rows), 220, 600);
            rows.getScene().getRoot().applyCss();
            rows.getScene().getRoot().layout();
            assertEquals(0, GridPane.getColumnIndex(values.get(0)));
            assertEquals(2, GridPane.getColumnSpan(values.get(0)));
            assertEquals(1, GridPane.getRowIndex(values.get(0)));
            assertEquals(1, GridPane.getColumnIndex(values.get(1)));
            assertEquals(2, GridPane.getRowIndex(values.get(1)));
            assertEquals(1, GridPane.getColumnIndex(values.get(2)));
            return null;
        });
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }

    private static StackPane layOutNarrow(InvoiceOverview overview) {
        overview.setCardWidth(InvoiceOverview.CARD_MIN_WIDTH);
        StackPane root = new StackPane(overview.node());
        Scene scene = new Scene(root, InvoiceOverview.CARD_MIN_WIDTH, 900);
        scene.getStylesheets().add(InvoiceOverviewLayoutTest.class
            .getResource("/com/facturxutils/desktop/peppol-utils.css").toExternalForm());
        for (int i = 0; i < 3; i++) {
            root.applyCss();
            root.layout();
        }
        return root;
    }

    /** At the card's narrowest width, a party's button must not push the whole content out of the card. */
    @Test
    void theContentNeverGetsWiderThanTheNarrowestCard() throws Exception {
        FutureTask<Void> task = new FutureTask<>(() -> {
            InvoiceOverview overview = new InvoiceOverview(endpoint -> { });
            overview.update(new InvoiceSummary("TEST-1", "380", "2026-12-08", "Test Seller SARL", "Test Buyer SAS",
                "EUR", 1, "0.00", "0.00", "0.00", "", "", "", ""), "Standalone XML", List.of(), List.of());
            overview.setCardWidth(InvoiceOverview.CARD_MIN_WIDTH);
            StackPane root = new StackPane(overview.node());
            Scene scene = new Scene(root, InvoiceOverview.CARD_MIN_WIDTH, 900);
            scene.getStylesheets().add(InvoiceOverviewLayoutTest.class
                .getResource("/com/facturxutils/desktop/peppol-utils.css").toExternalForm());
            for (int i = 0; i < 3; i++) {
                root.applyCss();
                root.layout();
            }
            ScrollPane scroll = (ScrollPane) root.lookup(".overview-scroll");
            Region sheet = (Region) scroll.getContent();
            assertTrue(sheet.getWidth() <= scroll.getViewportBounds().getWidth() + 0.5,
                sheet.getWidth() + " in " + scroll.getViewportBounds().getWidth());
            for (var node : root.lookupAll(".overview-party-lookup")) {
                Button button = (Button) node;
                assertTrue(button.localToScene(button.getBoundsInLocal()).getMaxX() <= InvoiceOverview.CARD_MIN_WIDTH,
                    button.getText());
                assertTrue(button.getWidth() >= button.prefWidth(-1) - 0.5, button.getText());
            }
            return null;
        });
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
