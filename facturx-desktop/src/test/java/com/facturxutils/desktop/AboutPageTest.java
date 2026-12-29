package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AboutPageTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    @Test
    void distributionIncludesLicenseAndNotices() throws Exception {
        for (String name : List.of("LICENSE", "NOTICE", "THIRD-PARTY-NOTICES.txt")) {
            try (var file = AboutPage.class.getResourceAsStream("/META-INF/legal/" + name)) {
                assertNotNull(file, name);
                assertTrue(file.read() != -1, name);
            }
        }
    }

    @Test
    void theRuntimeLineSaysHowThisBuildRunsAndWhichJavaFxItCarries() {
        assertEquals("Native executable, JavaFX 25.0.5.1", AboutPage.runtimeLine(true, "25.0.5.1", "25.0.5.1"));
        assertEquals("Java 25.0.4.1, JavaFX 25.0.5.1", AboutPage.runtimeLine(false, "25.0.4.1", "25.0.5.1"));
        assertEquals("Native executable", AboutPage.runtimeLine(true, "", null));
        assertEquals("Java 25", AboutPage.runtimeLine(false, "25", " "));
        assertFalse(AboutPage.currentRuntimeLine().isBlank());
    }

    @Test
    void aWideWindowShowsTwoColumnsAndANarrowOneShowsThreeTabs() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        boolean wide = onFxThread(() -> pageIn(1290).twoColumns());
        boolean narrow = onFxThread(() -> pageIn(900).twoColumns());

        assertTrue(wide);
        assertFalse(narrow);
        String changeLog = Messages.text("change.log");
        String libraries = Messages.text("libraries");
        assertEquals(List.of(changeLog, libraries), onFxThread(() -> tabNames(pageIn(1290))));
        assertEquals(List.of(Messages.text("about"), changeLog, libraries), onFxThread(() -> tabNames(pageIn(900))));
        assertEquals(List.of(changeLog, libraries), onFxThread(() -> {
            AboutPage page = pageIn(900);
            page.node().resize(1290, 700);
            page.node().layout();
            page.node().resize(900, 700);
            page.node().layout();
            page.node().resize(1290, 700);
            return tabNames(page);
        }), "the tabs follow the width");
    }

    @Test
    void theChangeLogShowsEveryVersionAndChange() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<String> shown = onFxThread(() -> {
            List<String> texts = new ArrayList<>();
            for (Node label : tabs(pageIn(1290)).getTabs().getFirst().getContent().lookupAll(".label")) {
                texts.add(((javafx.scene.control.Label) label).getText());
            }
            return texts;
        });
        for (ChangeLog.Release release : ChangeLog.load()) {
            assertTrue(shown.contains(release.version()), release.version());
            for (ChangeLog.Change change : release.changes()) {
                assertTrue(shown.contains(change.title()) && shown.contains(change.description()), change.title());
            }
        }
    }

    private static TabPane tabs(AboutPage page) {
        return (TabPane) page.node().lookup(".about-tabs");
    }

    private static List<String> tabNames(AboutPage page) {
        return tabs(page).getTabs().stream().map(Tab::getText).toList();
    }

    @Test
    void closeAndTheLinksOnlyActWhenUsedAndNothingOpensByItself() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<String> opened = new ArrayList<>();
        int[] closed = new int[1];
        onFxThread(() -> {
            AboutPage page = new AboutPage("Fakt-utils", null, "1.9.0", "Native executable",
                opened::add, () -> closed[0]++);
            Scene scene = new Scene(new StackPane(page.node()), 1290, 700);
            scene.getStylesheets().add(
                FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
            page.node().applyCss();
            page.node().layout();
            assertTrue(opened.isEmpty(), "opening the page opens no link");
            Button close = (Button) page.node().lookup(".button");
            assertNotNull(close);
            assertEquals(Messages.text("close.about"), close.getAccessibleText());
            close.fire();
            Hyperlink link = (Hyperlink) page.node().lookup(".about-link");
            link.fire();
            return null;
        });

        assertEquals(1, closed[0]);
        assertEquals(1, opened.size());
        assertEquals("https://fakt-utils.com/", opened.getFirst(), "the first link is the home page");
    }

    @Test
    void theAboutSectionsKeepTheirWording() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        List<String> titles = onFxThread(() -> {
            AboutPage page = pageIn(1290);
            List<String> found = new ArrayList<>();
            for (Node title : page.node().lookupAll(".about-section-title")) {
                found.add(((javafx.scene.control.Label) title).getText());
            }
            return found;
        });

        assertTrue(titles.containsAll(List.of("What this app does", "Author", "License", "How it was made",
            "Quick start", "Privacy and network use", "Built with")), titles.toString());
    }

    @Test
    void onlyTheLibrariesOnTheScreenHaveRows() throws Exception {
        assumeTrue(toolkit, "no JavaFX toolkit on this machine");
        int[] counts = onFxThread(() -> {
            AboutPage page = pageIn(1290);
            tabs(page).getSelectionModel().select(1);
            for (int pass = 0; pass < 2; pass++) {
                page.node().applyCss();
                page.node().layout();
            }
            var list = (javafx.scene.control.ListView<?>) page.node().lookup(".about-dependency-list");
            return list == null ? null
                : new int[] {list.getItems().size(), page.node().lookupAll(".about-dependency-row").size()};
        });
        assumeTrue(counts != null, "this build has no dependency list");
        assertTrue(counts[1] > 3 && (counts[0] < 40 || counts[1] < counts[0] / 2), counts[1] + " rows for " + counts[0]);
    }

    private static AboutPage pageIn(double width) {
        AboutPage page = new AboutPage("Fakt-utils", null, "1.9.0", "Native executable",
            url -> { }, () -> { });
        StackPane root = new StackPane(page.node());
        Scene scene = new Scene(root, width, 700);
        scene.getStylesheets().add(FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
        root.applyCss();
        root.layout();
        root.applyCss();
        root.layout();
        return page;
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
