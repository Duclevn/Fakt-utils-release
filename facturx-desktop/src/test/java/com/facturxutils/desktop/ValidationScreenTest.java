package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.facturxutils.core.Severity;
import com.facturxutils.core.ValidationLayer;
import com.facturxutils.core.ValidationProfile;
import com.facturxutils.core.ValidationReport;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import javafx.application.Platform;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ListView;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.event.Event;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class ValidationScreenTest {
    private static final String XML = String.join("\n",
        "<?xml version=\"1.0\"?>",
        "<rsm:CrossIndustryInvoice xmlns:rsm=\"urn:rsm\" xmlns:ram=\"urn:ram\">",
        "  <rsm:ExchangedDocument>",
        "    <ram:ID>INV-1</ram:ID>",
        "  </rsm:ExchangedDocument>",
        "</rsm:CrossIndustryInvoice>");
    private static final String ID_PATH = "/rsm:CrossIndustryInvoice/rsm:ExchangedDocument/ram:ID";

    private static boolean toolkit;

    /** What the screen told its owner while a test drove it. */
    private static final class Calls {
        final List<FindingCard.View> shown = new ArrayList<>();
        int hidden;
        final List<String> statuses = new ArrayList<>();
        javafx.scene.Parent pane;
    }

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private static ValidationReport singleSetReport() {
        ValidationReport report = new ValidationReport();
        report.add(Severity.WARNING, ValidationLayer.PHIVE, "BR-W", "A warning", ID_PATH);
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-E", "An error", ID_PATH);
        report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-NOPLACE", "No element reported", "");
        return report;
    }

    private static ValidationReport severalSetsReport() {
        ValidationReport report = singleSetReport();
        report.add(Severity.ERROR, ValidationLayer.FR_CTC, "BR-FR-1", "A France CTC error", ID_PATH);
        return report;
    }

    private static ValidationScreen screen(Calls calls) {
        ValidationScreen screen = new ValidationScreen(new Button("Validate"), new Button("Repair"),
            () -> { }, () -> { }, calls.statuses::add);
        screen.setOnFindingShown(calls.shown::add);
        screen.setOnFindingHidden(() -> calls.hidden++);
        javafx.scene.Parent pane = (javafx.scene.Parent) screen.pane();
        calls.pane = pane;
        Scene scene = new Scene(pane, 1100, 240);
        scene.getStylesheets().add(FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm());
        pane.applyCss();
        pane.layout();
        return screen;
    }

    @SuppressWarnings("unchecked")
    private static ListView<Object> table(Calls calls) {
        return (ListView<Object>) calls.pane.lookup(".validation-list");
    }

    private static void press(ListView<?> list, KeyCode code) {
        Event.fireEvent(list, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false));
    }

    @Test
    void lookupDividerStopsBeforeEitherInvoiceCardIsSqueezed() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            double originalZoom = DesktopUi.interfaceZoom().get();
            try {
                for (double zoom : new double[]{1, 1.25, 1.5, 2}) {
                    DesktopUi.setInterfaceZoom(zoom);
                    InvoiceOverview overview = new InvoiceOverview(endpoint -> {});
                    overview.setCardWidth(320 * zoom);
                    overview.update(null, "Factur-X", List.of(), List.of());
                    ValidationScreen screen = new ValidationScreen(new Button(), new Button(),
                        () -> {}, () -> {}, text -> {});
                    var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
                    drawer.setBody(new javafx.scene.layout.Region());
                    screen.setReport(severalSetsReport(), ValidationProfile.DEFAULT);
                    drawer.expand();
                    var slot = new javafx.scene.layout.StackPane(drawer.node());
                    javafx.scene.layout.HBox.setHgrow(slot, javafx.scene.layout.Priority.ALWAYS);
                    var row = new javafx.scene.layout.HBox(DesktopUi.ZONE_GAP, overview.node(), slot);
                    row.setPadding(new javafx.geometry.Insets(8, 1, 8, 8));
                    var main = new javafx.scene.layout.StackPane(row);
                    FacturxDesktopApp.constrainInvoiceColumns(main, slot, true, zoom);
                    var lookup = new javafx.scene.layout.Region();
                    lookup.setMinWidth(348 * zoom);
                    var split = new javafx.scene.control.SplitPane(main, lookup);
                    split.getStyleClass().add("work-area-split");
                    Scene scene = new Scene(split, 1100 * zoom, 620);
                    for (String theme : List.of("light", "dark", "dimmed", "christmas")) {
                        scene.getStylesheets().setAll(FacturxDesktopApp.class.getResource("peppol-utils.css").toExternalForm(),
                            FacturxDesktopApp.class.getResource("peppol-utils-" + theme + ".css").toExternalForm());
                        split.applyCss();
                        // A narrow window must be able to cross the breakpoint while lookup is still open.
                        assertTrue(split.minWidth(-1) <= FacturxDesktopApp.invoiceColumnsMinWidth(zoom));
                        for (double position : new double[]{1, 0}) {
                            split.setDividerPositions(position);
                            split.layout();
                            assertTrue(slot.getWidth() >= 440 * zoom, theme + " document " + slot.getWidth());
                            assertTrue(overview.node().getLayoutBounds().getWidth() >= 240 * zoom);
                            assertTrue(slot.getLayoutX() + slot.getWidth() <= main.getWidth());
                            assertTrue(lookup.getWidth() >= 348 * zoom);
                        }
                    }
                }
            } finally {
                DesktopUi.setInterfaceZoom(originalZoom);
            }
            return null;
        });
    }

    @Test
    void drawerGrowsTheRulePickerAndFoldsCopyThenSetsBeforeWrapping() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            ValidationScreen screen = new ValidationScreen(new Button(), new Button(), () -> {}, () -> {}, text -> {});
            var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
            var root = (javafx.scene.layout.Region) drawer.node();
            drawer.setBody(new javafx.scene.layout.Region());
            var report = new ValidationReport();
            report.add(Severity.WARNING, ValidationLayer.PHIVE, "BR-W", "A warning", ID_PATH);
            report.add(Severity.WARNING, ValidationLayer.FR_CTC, "BR-FR", "A French warning", ID_PATH);
            String longRule = "OpenPeppol UBL Credit Note Self-Billing (2026.11) (aka BIS Self-Billing 3.1.0)";
            report.add(Severity.INFO, ValidationLayer.PHIVE, "RULE-SET-VERSIONS",
                "Default version: 2026.5. Registered versions, newest first: 2026.11 = " + longRule
                    + "; 2026.5 = OpenPeppol UBL Credit Note Self-Billing (2026.5) (aka BIS Self-Billing 3.0.2).",
                "invoice.xml", "eu.peppol.bis3:creditnote-self-billing:2026.11");
            screen.setReport(report, ValidationProfile.FRANCE_CTC);
            drawer.show(screen.verdict(), "12:00", "", true);
            drawer.expand();
            int wide = Messages.LANGUAGE.equals("en") ? 1200 : 1400;
            Scene scene = new Scene(root, wide, 600);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            var stages = new java.util.LinkedHashSet<Integer>();
            double wideWidth = 0;
            for (int width = wide; width >= 440; width -= 2) {
                root.resize(width, 600);
                root.applyCss();
                root.layout();
                var header = (FoldingToolbar) root.lookup(".validation-drawer-bar");
                stages.add(header.stage());
                var box = (javafx.scene.control.ComboBox<?>) header.lookup(".drawer-version-box");
                var more = (javafx.scene.control.MenuButton) header.lookup(".drawer-more");
                assertTrue(box.isVisible() && box.getParent().isManaged());
                assertEquals(Messages.LANGUAGE.equals("en") ? "Rule set (newer)" : Messages.text("rule.set.newer"), box.getAccessibleText());
                var label = (javafx.scene.control.Label) header.lookup(".drawer-version-label");
                assertTrue(label.isVisible() && label.isManaged());
                assertEquals(Messages.LANGUAGE.equals("en") ? "Rule set (newer)" : Messages.text("rule.set.newer"), label.getText());
                assertEquals(box, label.getLabelFor());
                assertEquals(Messages.LANGUAGE.equals("en") ? "Choose which version of the validation rules to check against\n" + longRule + " (latest)"
                    : Messages.text("choose.which.version.of.the.validation.rules.format", longRule + Messages.text("latest")), box.getTooltip().getText());
                assertEquals(longRule, box.getButtonCell().getText());
                assertTrue(header.lookupAll(".toggle-button").isEmpty());
                assertEquals(header.stage() > 0, more.getItems().stream()
                    .anyMatch(item -> Messages.text("copy.report").equals(item.getText())));
                assertEquals(header.stage() == 2, more.getItems().stream()
                    .anyMatch(item -> Messages.text("filter.validation.results.by.validation.set").equals(item.getText())));
                var rule = box.localToScene(box.getLayoutBounds());
                var actions = more.localToScene(more.getLayoutBounds());
                var result = (javafx.scene.control.Label) header.lookup(".drawer-result");
                assertEquals(Messages.LANGUAGE.equals("en") ? "Validation results: passed with 2 warnings"
                    : screen.verdict().resultText(), result.getText());
                assertEquals(result.getText(), result.getAccessibleText());
                assertFalse(result.isFocusTraversable());
                assertTrue(result.isMouseTransparent());
                var resultBounds = result.localToScene(result.getLayoutBounds());
                var labelBounds = label.localToScene(label.getLayoutBounds());
                assertTrue(rule.getMaxX() <= actions.getMinX());
                assertTrue(labelBounds.getMinX() >= 0);
                assertTrue(labelBounds.getMinX() >= resultBounds.getMaxX() + 5
                    || rule.getMinY() >= resultBounds.getMaxY(), "overlap at " + width);
                assertTrue(box.getButtonCell().isWrapText());
                if (width == wide) {
                    wideWidth = box.getWidth();
                    assertTrue(labelBounds.getMinX() > resultBounds.getMaxX() + 100);
                } else if (width == 440) {
                    assertTrue(box.getWidth() < wideWidth);
                    assertTrue(rule.getMinY() >= actions.getMaxY());
                    assertTrue(box.getButtonCell().getHeight() >= box.getButtonCell().prefHeight(box.getButtonCell().getWidth()));
                }
                if (width == 440) {
                    more.getOnShowing().handle(new javafx.event.Event(javafx.scene.control.MenuButton.ON_SHOWING));
                    var sets = (javafx.scene.control.Menu) more.getItems().get(1);
                    assertEquals(3, sets.getItems().size());
                    sets.getItems().getLast().fire();
                    assertTrue(rule.getWidth() >= box.minWidth(-1));
                    assertTrue(rule.getMaxY() <= header.localToScene(header.getLayoutBounds()).getMaxY());
                } else if (width == wide) {
                    assertTrue(rule.getMinY() < actions.getMaxY(), "single row when wide");
                }
            }
            assertEquals(List.of(0, 1, 2), List.copyOf(stages));
            // Even below the document minimum, keep the full release on a second line.
            root.resize(370, 600);
            root.layout();
            var wrapped = (javafx.scene.control.ComboBox<?>) root.lookup(".drawer-version-box");
            var actions = root.lookup(".drawer-more");
            assertTrue(wrapped.localToScene(wrapped.getLayoutBounds()).getMinY()
                >= actions.localToScene(actions.getLayoutBounds()).getMaxY());
            assertTrue(wrapped.getWidth() <= wrapped.prefWidth(-1));
            drawer.collapse();
            drawer.expand();
            root.layout();
            var box = (javafx.scene.control.ComboBox<?>) root.lookup(".drawer-version-box");
            assertTrue(box.isVisible());
            var chosen = new ArrayList<String>();
            screen.setOnRuleSetVersionChosen(chosen::add);
            box.getSelectionModel().selectLast();
            assertEquals(List.of(""), chosen, "choosing the default requests it for the next run");
            var singleVersion = singleSetReport();
            singleVersion.add(Severity.INFO, ValidationLayer.PHIVE, "RULE-SET-VERSIONS",
                "Default version: 1.0. Registered versions, newest first: 1.0 = Only release.",
                "invoice.xml", "test:invoice:1.0");
            screen.setReport(singleVersion, ValidationProfile.DEFAULT);
            root.layout();
            assertFalse(screen.versionListShown());
            assertFalse(box.isManaged() || box.isVisible());
            return null;
        });
    }

    /** A passed invoice says which rules it meets, whether or not there is another version to choose. */
    @Test
    void aRuleSetWithOneVersionIsNamedInPlainText() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            ValidationScreen screen = new ValidationScreen(new Button(), new Button(), () -> {}, () -> {}, text -> {});
            var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
            drawer.setBody(new javafx.scene.layout.Region());
            var root = (javafx.scene.layout.Region) drawer.node();
            Scene scene = new Scene(root, 1000, 600);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            for (String name : List.of("ebInterface 6.1", "A rule set with a name that is far too long for one line of a narrow document")) {
                var passed = new ValidationReport();
                passed.add(Severity.INFO, ValidationLayer.PHIVE, "RULE-SET-VERSIONS",
                    "Default version: 6.1. Registered versions, newest first: 6.1 = " + name + ".",
                    "invoice.xml", "at.ebinterface:invoice:6.1");
                screen.setReport(passed, ValidationProfile.DEFAULT);
                assertTrue(screen.rulesNamed());
                assertFalse(screen.versionListShown());
                drawer.show(screen.verdict(), "12:00", "", screen.rulesNamed());
                for (boolean expanded : List.of(false, true)) {
                    if (expanded) {
                        drawer.expand();
                    } else {
                        drawer.collapse();
                    }
                    for (int width : List.of(1000, 440)) {
                        root.resize(width, 600);
                        root.applyCss();
                        root.layout();
                        var label = (javafx.scene.control.Label) root.lookup(".drawer-version-label");
                        var text = (javafx.scene.control.Label) root.lookup(".drawer-version-name");
                        assertEquals(Messages.text("rule.set"), label.getText());
                        assertEquals(name, text.getText());
                        assertEquals(text, label.getLabelFor());
                        assertTrue(text.isVisible() && text.getParent().isVisible() && text.getWidth() > 20);
                        assertTrue(text.getHeight() >= text.prefHeight(text.getWidth()) - 1, "cut at " + width);
                        var header = root.lookup(".validation-drawer-bar");
                        assertTrue(text.localToScene(text.getLayoutBounds()).getMaxY()
                            <= header.localToScene(header.getLayoutBounds()).getMaxY());
                        var result = root.lookup(".drawer-result");
                        var start = label.localToScene(label.getLayoutBounds());
                        var end = result.localToScene(result.getLayoutBounds());
                        assertTrue(start.getMinX() >= end.getMaxX() || start.getMinY() >= end.getMaxY(), "overlap at " + width);
                        assertFalse(root.lookup(".drawer-version-box").isVisible());
                    }
                }
            }
            screen.setReport(new ValidationReport(), ValidationProfile.DEFAULT);
            assertFalse(screen.rulesNamed());
            return null;
        });
    }

    @Test
    void arrowStaysPutAndOnlyTheLabelMovesWithTheSelectedName() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            var screen = new ValidationScreen(new Button(), new Button(), () -> {}, () -> {}, text -> {});
            var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
            drawer.setBody(new javafx.scene.layout.Region());
            var root = (javafx.scene.layout.Region) drawer.node();
            Scene scene = new Scene(root, 1200, 660);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            String longName = "OpenPeppol UBL Invoice (2026.5) (aka BIS Billing 3.0.22)";
            var report = singleSetReport();
            report.add(Severity.INFO, ValidationLayer.PHIVE, "RULE-SET-VERSIONS",
                "Default version: 2.0. Registered versions, newest first: 2.0 = " + longName
                    + "; 1.0 = EN 16931 UBL.", "invoice.xml", "test:invoice:2.0");
            screen.setReport(report, ValidationProfile.DEFAULT);
            drawer.show(screen.verdict(), "12:00", "", true);
            drawer.expand();
            root.applyCss();
            root.layout();
            var box = (javafx.scene.control.ComboBox<?>) root.lookup(".drawer-version-box");
            var label = root.lookup(".drawer-version-label");
            var arrow = box.lookup(".arrow");
            double anchoredX = arrow.localToScene(arrow.getLayoutBounds()).getMinX();
            double start = label.localToScene(label.getLayoutBounds()).getMinX();
            assertEquals(longName, box.getButtonCell().getText());
            box.getSelectionModel().selectLast();
            for (boolean collapsed : List.of(false, true)) {
                if (collapsed) {
                    drawer.collapse();
                }
                root.applyCss();
                root.layout();
                assertEquals("EN 16931 UBL", box.getButtonCell().getText());
                assertTrue(label.localToScene(label.getLayoutBounds()).getMinX() > start + 100);
                assertEquals(anchoredX, arrow.localToScene(arrow.getLayoutBounds()).getMinX(), 1);
                var ink = box.getButtonCell().lookup(".text");
                double gap = anchoredX - ink.localToScene(ink.getLayoutBounds()).getMaxX();
                assertTrue(gap >= 3 && gap <= 10, "arrow gap " + gap);
            }
            return null;
        });
    }

    @Test
    void drawerFitsUpToFiveRowsAndKeepsTheLastOneClearOfTheCorner() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            var screen = new ValidationScreen(new Button(), new Button(), () -> {}, () -> {}, text -> {});
            var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
            var body = new javafx.scene.layout.Region();
            drawer.setBody(body);
            var root = (javafx.scene.layout.Region) drawer.node();
            Scene scene = new Scene(root, 1000, 660);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            drawer.expand();
            for (int count : List.of(0, 1, 2, 3, 5, 40)) {
                var report = new ValidationReport();
                for (int i = 0; i < count; i++) {
                    report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-" + i, "Error " + i, ID_PATH);
                }
                screen.setReport(report, ValidationProfile.DEFAULT);
                drawer.show(screen.verdict(), "12:00", "", false);
                root.applyCss();
                root.layout();
                var list = (ListView<?>) root.lookup(".validation-list");
                var panel = (javafx.scene.layout.Region) root.lookup(".validation-drawer-panel");
                assertEquals(body.getHeight(), panel.getLayoutY(), 0.5);
                if (count == 0) {
                    assertTrue(panel.getHeight() <= 80);
                    assertTrue(list.getPlaceholder().lookup(".drawer-passed") != null);
                    continue;
                }
                assertEquals(ValidationScreen.ROW_HEIGHT * Math.min(count, 5), list.getHeight(), 1);
                if (count > 5) {
                    list.scrollTo(count - 1);
                    root.layout();
                    var scroll = list.lookup(".scroll-bar:vertical");
                    assertTrue(scroll.isVisible());
                    assertTrue(scroll.localToScene(scroll.getLayoutBounds()).getMaxY() <= root.getHeight() - 16);
                    var grip = root.lookup(".drawer-grip");
                    assertTrue(grip.isVisible());
                    assertEquals(root.getWidth(), grip.getLayoutBounds().getWidth());
                    assertTrue(grip.getLayoutBounds().getHeight() >= 8);
                    double before = panel.getHeight();
                    grip.fireEvent(dragEvent(javafx.scene.input.MouseEvent.MOUSE_PRESSED, 300));
                    grip.fireEvent(dragEvent(javafx.scene.input.MouseEvent.MOUSE_DRAGGED, 220));
                    grip.fireEvent(dragEvent(javafx.scene.input.MouseEvent.MOUSE_RELEASED, 220));
                    root.layout();
                    assertEquals(before + 80, panel.getHeight(), 1);
                    var maximize = (Button) panel.lookupAll(".button").stream()
                        .filter(node -> Messages.text("maximize").equals(node.getAccessibleText())).findFirst().orElseThrow();
                    maximize.fire();
                    root.layout();
                    assertFalse(body.isVisible());
                    assertEquals(root.getHeight(), panel.getHeight());
                    maximize.fire();
                    root.layout();
                    assertTrue(body.isVisible());
                    assertEquals(before + 80, panel.getHeight(), 1);
                }
            }
            return null;
        });
    }

    private static javafx.scene.input.MouseEvent dragEvent(
        javafx.event.EventType<javafx.scene.input.MouseEvent> type, double screenY) {
        return new javafx.scene.input.MouseEvent(type, 0, 0, 100, screenY, javafx.scene.input.MouseButton.PRIMARY, 1,
            false, false, false, false, true, false, false, false, false, false, null);
    }

    @Test
    void selectedRuleKeepsItsRevisionAndCancellingRestoresTheResult() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            ValidationScreen screen = new ValidationScreen(new Button(), new Button(), () -> {}, () -> {}, text -> {});
            var drawer = new ValidationDrawer(screen::pane, screen::toolbar, () -> {}, new Button().disableProperty());
            drawer.setBody(new javafx.scene.layout.Region());
            String name = "XRechnung CII 3.0.2 (rules v2.6.0)";
            var report = singleSetReport();
            report.add(Severity.INFO, ValidationLayer.PHIVE, "RULE-SET-VERSIONS",
                "Default version: 2.6.0. Registered versions, newest first: 2.6.0 = " + name
                    + "; 2.5.0 = XRechnung CII 3.0.2 (rules v2.5.0).", "invoice.xml", "de.xrechnung:cii:2.6.0");
            screen.setReport(report, ValidationProfile.DEFAULT);
            drawer.show(screen.verdict(), "12:00", "", true);
            drawer.expand();
            var root = (javafx.scene.layout.Region) drawer.node();
            Scene scene = new Scene(root, 600, 400);
            scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
            root.applyCss();
            root.layout();
            var box = (javafx.scene.control.ComboBox<?>) root.lookup(".drawer-version-box");
            assertEquals(name, box.getButtonCell().getText());
            assertTrue(box.getButtonCell().isWrapText());
            assertEquals(Messages.text("choose.which.version.of.the.validation.rules.format", name + Messages.text("latest")), box.getTooltip().getText());
            var verdict = (javafx.scene.control.Label) root.lookup(".drawer-result");
            String completed = verdict.getAccessibleText();
            drawer.setValidating(true);
            assertEquals(Messages.text("validation.progress"), verdict.getAccessibleText());
            drawer.collapse();
            assertEquals(Messages.text("validation.progress"), verdict.getAccessibleText());
            drawer.setValidating(false);
            assertEquals(completed, verdict.getAccessibleText());
            return null;
        });
    }

    @Test
    void oneSetShowsOneLinePerFindingWithNoGroupHeader() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);

            assertEquals(3, table(calls).getItems().size());
            return null;
        });
    }

    @Test
    void severalSetsGroupTheirFindingsUnderOneHeaderPerSet() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(severalSetsReport(), ValidationProfile.DEFAULT);

            // 4 findings and 2 sets.
            assertEquals(6, table(calls).getItems().size());
            return null;
        });
    }

    @Test
    void explicitFindingActivationRestoresTheDetachedTableBeforeShowingItsCard() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            var scene = calls.pane.getScene();
            var lookup = new javafx.scene.layout.StackPane();
            scene.setRoot(lookup);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            assertNull(calls.pane.getScene());
            screen.setOnFindingActivated(() -> {
                scene.setRoot(calls.pane);
                screen.focusTable();
            });
            screen.setOnFindingShown(view -> assertEquals(scene, calls.pane.getScene()));
            screen.activateRelative(1);
            assertTrue(screen.tableHasFocus());
            return null;
        });
    }

    @Test
    void aRunSelectsNothingAndOpensNothing() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);

            assertNull(table(calls).getSelectionModel().getSelectedItem(), "no row looks selected before the user acts");
            assertTrue(calls.shown.isEmpty());
            assertTrue(screen.activeView().isEmpty());
            return null;
        });
    }

    @Test
    void aFindingWithNoPlaceInTheXmlShowsADashInElementAndLine() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            ValidationReport report = new ValidationReport();
            report.add(Severity.ERROR, ValidationLayer.KALTBLUT, "PDFA-1", "Font not embedded", "invoice.pdf");
            screen.setReport(report, ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);
            table.applyCss();
            table.layout();

            List<String> elements = table.lookupAll(".issue-element").stream()
                .map(node -> ((javafx.scene.control.Label) node).getText()).toList();
            List<String> lines = table.lookupAll(".issue-line").stream()
                .map(node -> ((javafx.scene.control.Label) node).getText()).toList();
            assertTrue(elements.contains("—"), elements.toString());
            assertTrue(lines.contains("—"), lines.toString());
            assertFalse(elements.contains("invoice.pdf"), "the source file is not an element");
            return null;
        });
    }

    @Test
    void anAttributeFindingNamesTheTermAndTheAttributeInTheElementColumn() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            ValidationReport report = new ValidationReport();
            report.add(Severity.ERROR, ValidationLayer.PHIVE, "BR-CL-25", "Endpoint identifier scheme not valid",
                "/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID", "EN16931 UBL",
                new com.facturxutils.core.ValidationIssueDetails("", "@schemeID = $code-list", "fatal"), "");
            screen.setReport(report, ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);
            table.applyCss();
            table.layout();

            List<String> elements = table.lookupAll(".issue-element").stream()
                .map(node -> ((javafx.scene.control.Label) node).getText()).toList();
            assertTrue(elements.contains("BT-34 Seller electronic address · @schemeID"), elements.toString());
            return null;
        });
    }

    @Test
    void scrollingToARowMovesAsLittleAsPossibleAndKeepsATallRowOnScreen() {
        assertEquals(0, ValidationScreen.scrollToReveal(10, 38, 200), "already fully visible");
        assertEquals(-12, ValidationScreen.scrollToReveal(-12, 16, 200), "half hidden under the header");
        assertEquals(14, ValidationScreen.scrollToReveal(180, 214, 200), "half hidden at the bottom");
        assertEquals(60, ValidationScreen.scrollToReveal(60, 400, 200), "taller than the table: its top edge");
        assertEquals(200, ValidationScreen.scrollToReveal(60, 400, 200, true), "or its bottom edge, after opening details");
    }

    @Test
    void theArrowKeysSelectAFindingAndShowItAtOnce() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);

            press(table, KeyCode.HOME);
            assertEquals(1, calls.shown.size());
            FindingCard.View first = calls.shown.getFirst();
            // Blocking first: the error with a place comes before the warning.
            assertEquals("BR-E", first.issue().code());
            assertEquals(1, first.index());
            assertEquals(3, first.total());

            // The next finding, an error without an element, has no place in the XML: nothing new is shown there.
            press(table, KeyCode.DOWN);
            assertEquals(1, calls.shown.size());
            press(table, KeyCode.DOWN);
            assertEquals("BR-W", calls.shown.getLast().issue().code());
            assertEquals(3, calls.shown.getLast().index());
            return null;
        });
    }

    @Test
    void f8StepsThroughTheFindingsAndWraps() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);

            screen.activateRelative(1);
            assertEquals("BR-E", calls.shown.getLast().issue().code());
            screen.activateRelative(-1);
            assertEquals("BR-W", calls.shown.getLast().issue().code(), "wraps to the last finding");
            screen.activateRelative(1);
            assertEquals("BR-E", calls.shown.getLast().issue().code(), "and back to the first");
            return null;
        });
    }

    @Test
    void f8AndShiftF8InTheTableStepThroughTheFindings() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);

            Event.fireEvent(table, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F8, false, false, false, false));
            assertEquals("BR-E", calls.shown.getLast().issue().code());
            Event.fireEvent(table, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", KeyCode.F8, true, false, false, false));
            assertEquals("BR-W", calls.shown.getLast().issue().code(), "Shift+F8 steps back and wraps");
            return null;
        });
    }

    @Test
    void aFindingWithoutAnXmlPlaceExpandsInPlaceAndTheXmlDoesNotMove() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);

            press(table, KeyCode.HOME);
            calls.shown.clear();
            press(table, KeyCode.DOWN);

            assertTrue(calls.shown.isEmpty(), "no XML card for a finding without a place");
            assertTrue(calls.hidden > 0, "any card in the XML is taken away");
            assertTrue(screen.activeView().isEmpty());
            table.applyCss();
            table.layout();
            assertTrue(table.lookupAll(".finding-card-row").size() >= 1, "the card sits under its row");
            return null;
        });
    }

    @Test
    void escapeClosesTheFindingOnShow() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);

            press(table, KeyCode.HOME);
            int hiddenBefore = calls.hidden;
            press(table, KeyCode.ESCAPE);

            assertEquals(hiddenBefore + 1, calls.hidden);
            assertFalse(screen.activeView().isPresent());
            return null;
        });
    }

    @Test
    void aNewRunReplacesTheResultsAndClosesTheCard() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            press(table(calls), KeyCode.HOME);
            int hiddenBefore = calls.hidden;

            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);

            assertEquals(hiddenBefore + 1, calls.hidden);
            assertTrue(screen.activeView().isEmpty());
            return null;
        });
    }

    @Test
    void anOutOfDateRunKeepsTheCardOpenWithTheNoteInItsData() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            press(table(calls), KeyCode.HOME);
            assertFalse(calls.shown.getLast().outdated());

            assertEquals("Summary", screen.forClipboard("Summary"));
            screen.markOutdated("the XML was edited");
            assertEquals(Messages.text("out.of.date.format", "the XML was edited", System.lineSeparator(), "Summary"),
                screen.forClipboard("Summary"));

            assertTrue(calls.shown.getLast().outdated(), "the card is refreshed with the out-of-date note");
            assertTrue(screen.activeView().isPresent());
            return null;
        });
    }

    @Test
    void everyRowKeepsSeverityRuleMessageAndLineInItsAccessibleText() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ListView<Object> table = table(calls);
            table.applyCss();
            table.layout();

            boolean found = table.lookupAll(".list-cell").stream()
                .map(node -> node.getAccessibleText())
                .anyMatch(text -> text != null && text.startsWith(Messages.text("error") + ", BR-E. An error") && text.endsWith(Messages.text("finding.line", 4).substring(2)));
            assertTrue(found, "a row reads severity, code, message and line");
            return null;
        });
    }

    @Test
    void eachDocumentGetsItsOwnReportBackWhenItIsSelectedAgain() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            Calls calls = new Calls();
            ValidationScreen screen = screen(calls);
            // The opened invoice was validated and then edited.
            screen.setLocations(new ValidationLocations(XML));
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            screen.markOutdated("XML changed");
            ValidationScreen.Snapshot source = screen.snapshot();

            // A converted output is selected: it has not been validated.
            screen.restore(ValidationScreen.Snapshot.NOT_RUN, ValidationProfile.DEFAULT);
            assertEquals(ValidationStateModel.State.NOT_RUN, screen.verdict().state());
            assertTrue(screen.reportedIssues().isEmpty(), "no finding of the invoice shows for the output");

            // Back on the invoice: its own report, still out of date.
            screen.restore(source, ValidationProfile.DEFAULT);
            assertEquals(ValidationStateModel.State.RESULT, screen.verdict().state());
            assertTrue(screen.isOutdated());
            assertEquals(3, screen.reportedIssues().size());
            assertTrue(screen.locations() != null, "the findings still point into the invoice's XML");
            return null;
        });
    }

    @Test
    void restoringAnAutoReportUnderFranceCtcRequiresValidationAgain() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        onFxThread(() -> {
            ValidationScreen screen = screen(new Calls());
            screen.setReport(singleSetReport(), ValidationProfile.DEFAULT);
            ValidationScreen.Snapshot source = screen.snapshot();
            screen.setReport(severalSetsReport(), ValidationProfile.FRANCE_CTC);
            screen.restore(source, ValidationProfile.FRANCE_CTC);
            assertEquals(Messages.text("validation.profile.changed"), screen.snapshot().outdatedReason());
            assertEquals(3, screen.reportedIssues().size());
            screen.setReport(severalSetsReport(), ValidationProfile.FRANCE_CTC);
            assertFalse(screen.isOutdated());
            return null;
        });
    }

    @Test
    void aKeptReportIsMarkedOutOfDateOnceWithTheFirstReason() {
        ValidationScreen.Snapshot kept = ValidationScreen.Snapshot.result(
            singleSetReport(), ValidationProfile.DEFAULT, new ValidationLocations(XML));
        ValidationScreen.Snapshot edited = kept.outdated("XML changed").outdated("validation profile changed");
        assertEquals("XML changed", edited.outdatedReason());
        assertNull(ValidationScreen.Snapshot.NOT_RUN.outdated("XML changed").outdatedReason(),
            "nothing to mark when no report was kept");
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
        return result.get(60, TimeUnit.SECONDS);
    }
}
