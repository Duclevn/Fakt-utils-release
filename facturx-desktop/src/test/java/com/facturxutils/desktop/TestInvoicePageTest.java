package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.core.TestInvoice;
import com.facturxutils.core.TestInvoice.Adjustment;
import com.facturxutils.core.TestInvoice.Country;
import com.facturxutils.core.TestInvoice.Format;
import com.facturxutils.core.TestInvoice.Process;
import java.awt.image.BufferedImage;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListCell;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.image.PixelFormat;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.paint.Color;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class TestInvoicePageTest {
    private final List<TestInvoice> created = new ArrayList<>();
    private TestInvoicePage page;
    private StackPane root;
    private Scene scene;

    @BeforeAll
    static void toolkit() throws Exception {
        FxToolkit.require();
    }

    @Test
    void startsWithTwoSampleLinesAndNothingElse() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            assertEquals(Country.FRANCE, box("Country").getValue());
            assertEquals(Format.FACTURX_EN16931, box("Format").getValue());
            assertEquals(Process.S1, box("Process (BT-23)").getValue());
            assertEquals("Consulting day", field("Line 1 description").getText());
            assertEquals("Training manual", field("Line 2 description").getText());
            assertNull(named("Discount 1 amount"));
            assertTrue(shows("1,211.35 EUR"));
            assertTrue(shows("Test Seller SARL"));

            button("Create and open").fire();
            assertEquals(Country.FRANCE.sampleLines(), created.getFirst().lines());
            assertEquals(List.of(), created.getFirst().adjustments());
            return null;
        });
    }

    @Test
    void countrySetsCompaniesCurrencyRatesAndFormats() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            button("Add discount").fire();
            for (Country country : Country.values()) {
                this.<Country>box("Country").setValue(country);
                assertEquals(country.formats(), box("Format").getItems());
                assertEquals(country.vatRates(), box("Line 1 VAT rate").getItems());
                assertEquals(country.vatRates().getFirst(), box("Line 1 VAT rate").getValue());
                assertEquals(country.vatRates().getFirst(), box("Discount 1 VAT rate").getValue());
                assertTrue(shows(country.seller().name()) && shows(country.buyer().address(country)), country.label());
                assertTrue(shows("Net price (" + country.currency() + ")"));
                for (Format format : country.formats()) {
                    this.<Format>box("Format").setValue(format);
                    for (boolean creditNote : List.of(false, true)) {
                        radio(creditNote ? "Credit note" : "Invoice").setSelected(true);
                        assertEquals(TestInvoice.processes(country, format, creditNote), box("Process (BT-23)").getItems());
                        button("Create and open").fire();
                        assertEquals(format, created.getLast().format());
                        assertEquals(creditNote, created.getLast().creditNote());
                    }
                }
            }
            assertEquals(34, created.size());
            return null;
        });
    }

    @Test
    void discountsAndChargesFollowTheirLine() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            button("Add discount").fire();
            this.<Integer>box("Discount 1 applies to").setValue(1);
            assertTrue(box("Discount 1 VAT rate").isDisabled());
            assertEquals(new BigDecimal("5.5"), box("Discount 1 VAT rate").getValue());
            this.<BigDecimal>box("Line 2 VAT rate").setValue(new BigDecimal("10"));
            assertEquals(new BigDecimal("10"), box("Discount 1 VAT rate").getValue());
            button("Add charge").fire();
            this.<Integer>box("Freight charge 2 applies to").setValue(0);

            // Without line 1 its charge is gone, and the discount of line 2 is on what is now line 1.
            button("Remove Line 1").fire();
            assertNull(named("Freight charge 2 amount"));
            assertEquals(0, box("Discount 1 applies to").getValue());
            assertFalse(named("Line 1 description") == null);
            button("Create and open").fire();
            assertEquals(List.of(new Adjustment(false, 0, new BigDecimal("50.00"), null)), created.getLast().adjustments());

            field("Discount 1 amount").setText("999");
            assertTrue(shows("A discount is larger than its line"));
            assertTrue(button("Create and open").isDisabled());
            this.<Integer>box("Discount 1 applies to").setValue(Adjustment.WHOLE_INVOICE);
            assertFalse(box("Discount 1 VAT rate").isDisabled());
            assertTrue(shows("The discount is larger than the lines at 20 % VAT"));
            button("Remove Discount 1").fire();
            assertFalse(button("Create and open").isDisabled());
            for (int i = 0; i < 4; i++) {
                button("Add line").fire();
                button("Add charge").fire();
            }
            button("Add charge").fire();
            assertTrue(button("Add line").isDisabled() && button("Add discount").isDisabled());
            return null;
        });
    }

    @Test
    void marksEveryFieldThatCannotBeUsed() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            radio("Credit note").setSelected(true);
            for (String name : List.of("Invoice number", "Issue date", "Preceding invoice", "Its date",
                "Line 1 description", "Line 1 quantity", "Line 2 net price")) {
                TextField field = field(name);
                String text = field.getText();
                field.setText("Line 1 description".equals(name) ? " " : "1,5 x");
                assertTrue(field.getPseudoClassStates().contains(PseudoClass.getPseudoClass("invalid")), name);
                assertTrue(button("Create and open").isDisabled(), name);
                field.setText(text);
                assertFalse(field.getPseudoClassStates().contains(PseudoClass.getPseudoClass("invalid")), name);
                assertFalse(button("Create and open").isDisabled(), name);
            }
            return null;
        });
    }

    /** Neither the type, the country nor a wrong amount moves what the user is working on. */
    @Test
    void nothingMovesWhenTheTypeTheCountryOrAnAmountChanges() throws Exception {
        onFx(() -> {
            for (int width : List.of(700, 1000, 1180)) {
                open(DesktopTheme.LIGHT, width, 900, 1, false);
                List<Node> watched = List.of(field("Invoice number"), field("Issue date"), field("Line 1 description"),
                    button("Add line"));
                List<Double> places = places(watched);
                double createTop = top(button("Create and open"));
                radio("Credit note").setSelected(true);
                assertTrue(field("Preceding invoice").getParent().isVisible());
                assertTrue(field("Preceding invoice").getWidth() >= 70, width + ": " + field("Preceding invoice").getWidth());
                assertEquals(places, places(watched), "credit note at " + width);
                assertEquals(createTop, top(button("Create and open")), "credit note at " + width);
                radio("Invoice").setSelected(true);
                assertFalse(field("Preceding invoice").getParent().isVisible());
                assertEquals(places, places(watched), "invoice at " + width);
                field("Line 1 quantity").setText("x");
                assertEquals(places, places(watched), "wrong quantity at " + width);
                assertEquals(createTop, top(button("Create and open")), "wrong quantity at " + width);
                assertTrue(shows("VAT 20 % on —"), "no amount of the last valid entry stays");
                field("Line 1 quantity").setText("2");
                for (Country country : Country.values()) {
                    this.<Country>box("Country").setValue(country);
                    assertEquals(places.get(2), places(watched).get(2), country + " at " + width);
                    if (width != 1000) {
                        // In the narrowest second column a long address takes two lines.
                        assertEquals(createTop, top(button("Create and open")), country + " at " + width);
                    }
                    assertEquals(country.note().isEmpty(), !shows(country.note()), country.label());
                }
            }
            return null;
        });
    }

    private List<Double> places(List<Node> nodes) {
        layOut();
        return nodes.stream().map(TestInvoicePageTest::top).toList();
    }

    private static double top(Node node) {
        return Math.round(node.localToScene(node.getLayoutBounds()).getMinY() * 10) / 10.0;
    }

    /** A paid invoice shows what was paid; nothing is cut off in any theme, zoom or width. */
    @Test
    void fitsEveryThemeWidthAndZoom() throws Exception {
        onFx(() -> {
            try {
                for (DesktopTheme theme : DesktopTheme.values()) {
                    for (int width : List.of(640, 1180)) {
                        open(theme, width, width == 640 ? 1000 : 680, 1, false);
                        this.<Process>box("Process (BT-23)").setValue(Process.S2);
                        button("Add discount").fire();
                        button("Add charge").fire();
                        assertTrue(shows("Amount due") && shows("0.00 EUR"));
                        ComboBox<?> country = box("Country");
                        country.pseudoClassStateChanged(PseudoClass.getPseudoClass("focused"), true);
                        country.pseudoClassStateChanged(PseudoClass.getPseudoClass("showing"), true);
                        layOut();
                        // A clicked list has a thin edge, never a thick one.
                        assertEquals(1, country.getBorder().getStrokes().getFirst().getWidths().getTop());
                        assertNothingCut(theme + " " + width);
                        snapshot(theme.label + "-" + width);
                    }
                }
                for (double zoom : List.of(0.8, 1.6)) {
                    open(DesktopTheme.LIGHT, 1180, 900, zoom, zoom > 1);
                    this.<Country>box("Country").setValue(Country.POLAND);
                    layOut();
                    assertNothingCut("zoom " + zoom);
                    snapshot("zoom-" + zoom);
                }
            } finally {
                DesktopUi.setInterfaceZoom(1);
                ChristmasDecor.setActive(false);
            }
            return null;
        });
    }

    @Test
    void narrowFormRetainsEditsAndShowsDateHelpBesideTheField() throws Exception {
        onFx(() -> {
            try {
                open(DesktopTheme.LIGHT, 680, 500, 1.6, false);
                field("Issue date").setText("12/12/2026");
                field("Line 1 description").setText("Updated work");
                button("Add discount").fire();
                button("Add charge").fire();
                layOut();
                assertTrue(field("Issue date").getWidth() > 180);
                assertTrue(field("Line 1 description").getWidth() > 240);
                assertTrue(field("Issue date").getAccessibleHelp().contains("YYYY-MM-DD"));
                assertTrue(shows("Use YYYY-MM-DD (2000–2099)"));
                assertTrue(button("Create and open").isDisabled());
                assertTrue(button("Go to field").isVisible());
                button("Go to field").fire();
                assertEquals(field("Issue date"), scene.getFocusOwner());
                assertNothingCut("narrow at 160%");
                root.resize(1800, 1000);
                layOut();
                assertEquals("Updated work", field("Line 1 description").getText());
                field("Issue date").setText("2026-12-12");
                assertFalse(button("Create and open").isDisabled());
                assertFalse(shows("Use YYYY-MM-DD (2000–2099)"));
            } finally {
                DesktopUi.setInterfaceZoom(1);
            }
            return null;
        });
    }

    /** The layout keeps following the width of a window that has been open for a while. */
    @Test
    void followsTheWidthAfterAGarbageCollection() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 900, 1, false);
            Node side = root.lookupAll(".test-invoice-card").stream()
                .filter(card -> GridPane.getColumnIndex(card) == 1).findFirst().orElseThrow();
            collectGarbage();
            root.resize(640, 1000);
            layOut();
            assertEquals(0, GridPane.getColumnIndex(side));
            return null;
        });
    }

    static void collectGarbage() throws InterruptedException {
        var probe = new java.lang.ref.WeakReference<>(new Object());
        for (int attempt = 0; attempt < 50 && probe.get() != null; attempt++) {
            System.gc();
            Thread.sleep(10);
        }
        assertNull(probe.get());
    }

    private void assertNothingCut(String where) {
        for (Node node : root.lookupAll(".label")) {
            if (node instanceof Label label && label.isVisible() && label.getParent().isVisible()
                && !label.getStyleClass().contains("about-text")) {
                assertFalse(label.isTextTruncated(), where + ": " + label.getText());
            }
        }
        for (Node node : root.lookupAll(".combo-box > .list-cell")) {
            ListCell<?> cell = (ListCell<?>) node;
            // A long process ID may end in an ellipsis; a choice of words may not.
            assertTrue(!cell.isTextTruncated() || cell.getText().contains("urn:"), where + ": " + cell.getText());
        }
        for (Node card : root.lookupAll(".test-invoice-card")) {
            double right = card.localToScene(card.getLayoutBounds()).getMaxX();
            for (Node node : card.lookupAll("*")) {
                if (node instanceof Region && node.isVisible() && node.isManaged()) {
                    assertTrue(node.localToScene(node.getLayoutBounds()).getMaxX() <= right + 1, where + ": " + node);
                }
            }
        }
    }

    private void open(DesktopTheme theme, int width, int height, double zoom, boolean highContrast) {
        DesktopUi.setInterfaceZoom(zoom);
        ChristmasDecor.setActive(theme == DesktopTheme.CHRISTMAS && !highContrast);
        page = new TestInvoicePage(created::add, () -> { });
        root = new StackPane(page.node());
        root.setStyle("-fx-font-size: " + 12 * zoom + "px;");
        scene = new Scene(root, width, height);
        scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
        HighContrastMode.apply(scene.getStylesheets(),
            highContrast ? Color.BLACK : HighContrastMode.MODENA_DEFAULT_BASE, theme);
        layOut();
    }

    private void layOut() {
        for (int pass = 0; pass < 3; pass++) {
            root.applyCss();
            root.layout();
        }
    }

    /** The control a label names, as a screen reader and UI Automation find it. */
    private Node named(String name) {
        layOut();
        return root.lookupAll(".label").stream().map(Label.class::cast)
            .filter(label -> name.equals(label.getText()) && label.getLabelFor() != null)
            .map(Label::getLabelFor).findFirst().orElse(null);
    }

    @SuppressWarnings("unchecked")
    private <T> ComboBox<T> box(String name) {
        return (ComboBox<T>) named(name);
    }

    private TextField field(String name) {
        return (TextField) named(name);
    }

    private RadioButton radio(String text) {
        layOut();
        return root.lookupAll(".radio-button").stream().map(RadioButton.class::cast)
            .filter(button -> text.equals(button.getText())).findFirst().orElseThrow();
    }

    private Button button(String name) {
        layOut();
        return root.lookupAll(".button").stream().filter(Button.class::isInstance).map(Button.class::cast)
            .filter(button -> name.equals(button.getAccessibleText() == null ? button.getText() : button.getAccessibleText()))
            .findFirst().orElseThrow(() -> new AssertionError(name));
    }

    private boolean shows(String text) {
        layOut();
        return root.lookupAll(".label").stream().filter(Node::isVisible)
            .anyMatch(node -> node instanceof Label label && text.equals(label.getText()));
    }

    /** Supply -Dstart.shots=&lt;directory&gt; to keep pictures for review. */
    private void snapshot(String name) throws Exception {
        String folder = System.getProperty("start.shots");
        if (folder == null) {
            return;
        }
        var image = scene.snapshot(null);
        int width = (int) image.getWidth();
        int height = (int) image.getHeight();
        int[] pixels = new int[width * height];
        image.getPixelReader().getPixels(0, 0, width, height, PixelFormat.getIntArgbInstance(), pixels, 0, width);
        BufferedImage png = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);
        png.setRGB(0, 0, width, height, pixels, 0, width);
        ImageIO.write(png, "png", Files.createDirectories(Path.of(folder)).resolve("test-invoice-" + name + ".png").toFile());
    }

    private static void onFx(Callable<Void> work) throws Exception {
        FutureTask<Void> task = new FutureTask<>(work);
        Platform.runLater(task);
        task.get(60, TimeUnit.SECONDS);
    }
}
