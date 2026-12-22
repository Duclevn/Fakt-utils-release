package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

class LookupPageTest {
    @Test
    void aParticipantIdIsLookedUpAndOtherTextSearched() {
        assertFalse(LookupPage.isSearchText("0208:0105477107"));
        assertFalse(LookupPage.isSearchText("iso6523-actorid-upis::0208:0105477107"));
        assertFalse(LookupPage.isSearchText("  "));
        assertTrue(LookupPage.isSearchText("Acme GmbH"));
        assertTrue(LookupPage.isSearchText("BE0123456789"));
    }

    @Test
    void aFilterChangeSearchesAgainOnlyTheShownSearchsOwnText() {
        // The field still holds the shown search (white space as the query sends it): search again.
        assertEquals("Acme GmbH", LookupPage.filterRerunText("Acme GmbH", "Acme GmbH"));
        assertEquals("Acme GmbH", LookupPage.filterRerunText("Acme GmbH", "  Acme   GmbH "));
        // A party's name put in the field by "Search Directory", or an unfinished edit: nothing is sent.
        assertNull(LookupPage.filterRerunText("Acme GmbH", "Seller Company SARL"));
        assertNull(LookupPage.filterRerunText("Acme GmbH", "Acme Gm"));
        // No Directory results on the screen, or an ID in the field: nothing is sent.
        assertNull(LookupPage.filterRerunText(null, "Acme GmbH"));
        assertNull(LookupPage.filterRerunText("Acme GmbH", "0208:0105477107"));
        assertNull(LookupPage.filterRerunText("Acme GmbH", ""));
        assertNull(LookupPage.filterRerunText("Acme GmbH", "x".repeat(300)));
    }

    @Test
    void theCountryChipFitsItsValueAndACopyIsShownAtTheFootOfThePanel() throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(() -> {
            for (String theme : new String[] {null, "peppol-utils-dark.css", "peppol-utils-high-contrast.css"}) {
                Label inResults = new Label("result");
                LookupPage page = new LookupPage(new VBox(inResults), text -> { }, () -> { }, () -> { });
                page.setIdentifier("Acme");
                Scene scene = new Scene((Parent) page.node(), 548, 640);
                scene.getStylesheets().add(FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
                if (theme != null) {
                    scene.getStylesheets().add(FacturxDesktopApp.class.getResource(theme).toExternalForm());
                }
                layout(page);
                assertEquals(Messages.LANGUAGE.equals("en") ? "Search Peppol lookup panel" : Messages.text("search.peppol.lookup.panel"), page.node().lookup(".lookup-page-field").getAccessibleText());

                // The country chip is as wide as "All countries", not as the longest country name.
                Region country = (Region) page.node().lookup(".lookup-filter-country");
                double allCountries = country.getWidth();
                assertTrue(allCountries > 60 && allCountries < 160, theme + ": " + allCountries);
                page.setFilters("DE", false);
                layout(page);
                assertNotEquals(allCountries, country.getWidth(), String.valueOf(theme));

                // A copy below the panel shows its note at the foot of the panel; outside it, nothing.
                assertFalse(page.copiedNoteShowing());
                assertTrue(CopyFeedback.announce(inResults, "0208:0506731067"));
                layout(page);
                assertTrue(page.copiedNoteShowing());
                assertEquals(Messages.LANGUAGE.equals("en") ? "Copied 0208:0506731067" : Messages.text("copied.value", "0208:0506731067"), page.copiedNoteText());
                // Its box, without the shadow around it.
                Region note = (Region) page.node().lookup(".lookup-copied-note");
                double left = note.getLayoutX();
                double top = note.getLayoutY();
                assertTrue(note.getWidth() > 100 && left >= 16 && left + note.getWidth() <= 532
                    && top + note.getHeight() <= 624 && top > 500,
                    theme + ": " + left + "," + top + " " + note.getWidth() + "x" + note.getHeight());
                assertFalse(CopyFeedback.announce(new Label("outside"), "x"));
            }
            return null;
        });
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }

    private static void layout(LookupPage page) {
        Parent root = (Parent) page.node();
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
    }
}
