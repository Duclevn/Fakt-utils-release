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
            assertEquals(Country.FRANCE, box(Messages.text("country")).getValue());
            assertEquals(Format.FACTURX_EN16931, box(Messages.text("format")).getValue());
            assertEquals(Process.S1, box(Messages.text("process.bt.23")).getValue());
            assertEquals("Consulting day", field(Messages.text("field.description.format", Messages.text("line", 1))).getText());
            assertEquals("Training manual", field(Messages.text("field.description.format", Messages.text("line", 2))).getText());
            assertNull(named(Messages.text("field.amount.format", Messages.text("discount", 1))));
            assertTrue(shows("1,211.35 EUR"));
            assertTrue(shows("Test Seller SARL"));

            button(Messages.text("create.and.open")).fire();
            assertEquals(Country.FRANCE.sampleLines(), created.getFirst().lines());
            assertEquals(List.of(), created.getFirst().adjustments());
            return null;
        });
    }

    @Test
    void countrySetsCompaniesCurrencyRatesAndFormats() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            button(Messages.text("add.discount")).fire();
            for (Country country : Country.values()) {
                this.<Country>box(Messages.text("country")).setValue(country);
                assertEquals(country.formats(), box(Messages.text("format")).getItems());
                assertEquals(country.vatRates(), box(Messages.text("vat.rate.format", Messages.text("line", 1))).getItems());
                assertEquals(country.vatRates().getFirst(), box(Messages.text("vat.rate.format", Messages.text("line", 1))).getValue());
                assertEquals(country.vatRates().getFirst(), box(Messages.text("vat.rate.format", Messages.text("discount", 1))).getValue());
                assertTrue(shows(country.seller().name()) && shows(country.buyer().address(country)), country.label());
                assertTrue(shows(Messages.text("net.price.format", country.currency())));
                for (Format format : country.formats()) {
                    this.<Format>box(Messages.text("format")).setValue(format);
                    for (boolean creditNote : List.of(false, true)) {
                        radio(creditNote ? Messages.text("credit.note") : Messages.text("invoice")).setSelected(true);
                        assertEquals(TestInvoice.processes(country, format, creditNote), box(Messages.text("process.bt.23")).getItems());
                        button(Messages.text("create.and.open")).fire();
                        assertEquals(format, created.getLast().format());
                        assertEquals(creditNote, created.getLast().creditNote());
                    }
                }
            }
            assertEquals(52, created.size());
            return null;
        });
    }

    @Test
    void discountsAndChargesFollowTheirLine() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            button(Messages.text("add.discount")).fire();
            this.<Integer>box(Messages.text("applies.to.format", Messages.text("discount", 1))).setValue(1);
            assertTrue(box(Messages.text("vat.rate.format", Messages.text("discount", 1))).isDisabled());
            assertEquals(new BigDecimal("5.5"), box(Messages.text("vat.rate.format", Messages.text("discount", 1))).getValue());
            this.<BigDecimal>box(Messages.text("vat.rate.format", Messages.text("line", 2))).setValue(new BigDecimal("10"));
            assertEquals(new BigDecimal("10"), box(Messages.text("vat.rate.format", Messages.text("discount", 1))).getValue());
            button(Messages.text("add.charge")).fire();
            this.<Integer>box(Messages.text("applies.to.format", Messages.text("freight.charge", 2))).setValue(0);

            // Without line 1 its charge is gone, and the discount of line 2 is on what is now line 1.
            button(Messages.text("remove.row", Messages.text("line", 1))).fire();
            assertNull(named(Messages.text("field.amount.format", Messages.text("freight.charge", 2))));
            assertEquals(0, box(Messages.text("applies.to.format", Messages.text("discount", 1))).getValue());
            assertFalse(named(Messages.text("field.description.format", Messages.text("line", 1))) == null);
            button(Messages.text("create.and.open")).fire();
            assertEquals(List.of(new Adjustment(false, 0, new BigDecimal("50.00"), null)), created.getLast().adjustments());

            field(Messages.text("field.amount.format", Messages.text("discount", 1))).setText("999");
            assertTrue(shows(Messages.text("test.invoice.discount.line")));
            assertTrue(button(Messages.text("create.and.open")).isDisabled());
            this.<Integer>box(Messages.text("applies.to.format", Messages.text("discount", 1))).setValue(Adjustment.WHOLE_INVOICE);
            assertFalse(box(Messages.text("vat.rate.format", Messages.text("discount", 1))).isDisabled());
            assertTrue(shows(Messages.text("test.invoice.discount.rate", "20")));
            button(Messages.text("remove.row", Messages.text("discount", 1))).fire();
            assertFalse(button(Messages.text("create.and.open")).isDisabled());
            for (int i = 0; i < 4; i++) {
                button(Messages.text("add.line")).fire();
                button(Messages.text("add.charge")).fire();
            }
            button(Messages.text("add.charge")).fire();
            assertTrue(button(Messages.text("add.line")).isDisabled() && button(Messages.text("add.discount")).isDisabled());
            return null;
        });
    }

    @Test
    void marksEveryFieldThatCannotBeUsed() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            radio(Messages.text("credit.note")).setSelected(true);
            for (String name : List.of(Messages.text("invoice.number"), Messages.text("issue.date"), Messages.text("preceding.invoice"), Messages.text("its.date"),
                Messages.text("field.description.format", Messages.text("line", 1)), Messages.text("field.quantity.format", Messages.text("line", 1)), Messages.text("row.net.price", Messages.text("line", 2)))) {
                TextField field = field(name);
                String text = field.getText();
                field.setText(Messages.text("field.description.format", Messages.text("line", 1)).equals(name) ? " " : "1,5 x");
                assertTrue(field.getPseudoClassStates().contains(PseudoClass.getPseudoClass("invalid")), name);
                assertTrue(button(Messages.text("create.and.open")).isDisabled(), name);
                field.setText(text);
                assertFalse(field.getPseudoClassStates().contains(PseudoClass.getPseudoClass("invalid")), name);
                assertFalse(button(Messages.text("create.and.open")).isDisabled(), name);
            }
            return null;
        });
    }

    /** FatturaPA and KSeF take less than the other formats, and the form says so in the field's hint. */
    @Test
    void eachFormatHasItsOwnLimits() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            this.<Country>box(Messages.text("country")).setValue(Country.ITALY);
            TextField number = field(Messages.text("invoice.number"));
            String text = number.getText();
            number.setText("INVOICE");
            assertTrue(shows(Messages.text("number.hint.fatturapa")) && shows(Messages.text("invoice.number.fatturapa")));
            assertNothingCut("FatturaPA number");
            this.<Format>box(Messages.text("format")).setValue(Format.PEPPOL_BIS);
            assertFalse(button(Messages.text("create.and.open")).isDisabled());
            this.<Format>box(Messages.text("format")).setValue(Format.FATTURAPA);
            number.setText(text);
            TextField description = field(Messages.text("field.description.format", Messages.text("line", 1)));
            description.setText("Price in €");
            assertTrue(shows(Messages.text("core.TEST_LATIN_DESCRIPTION")));
            assertTrue(button(Messages.text("create.and.open")).isDisabled());
            description.setText("Società");
            assertFalse(button(Messages.text("create.and.open")).isDisabled());

            this.<Country>box(Messages.text("country")).setValue(Country.POLAND);
            field(Messages.text("issue.date")).setText("2049-01-01");
            assertTrue(shows(Messages.text("date.hint", "2017", "2048")));
            assertTrue(button(Messages.text("create.and.open")).isDisabled());
            return null;
        });
    }

    /** Neither the type, the country nor a wrong amount moves what the user is working on. */
    @Test
    void nothingMovesWhenTheTypeTheCountryOrAnAmountChanges() throws Exception {
        onFx(() -> {
            for (int width : List.of(700, 1000, 1180)) {
                open(DesktopTheme.LIGHT, width, 900, 1, false);
                List<Node> watched = List.of(field(Messages.text("invoice.number")), field(Messages.text("issue.date")), field(Messages.text("field.description.format", Messages.text("line", 1))),
                    button(Messages.text("add.line")));
                List<Double> places = places(watched);
                assertNothingCut("width " + width);
                assertNoGapUnderType("width " + width);
                double createTop = top(button(Messages.text("create.and.open")));
                radio(Messages.text("credit.note")).setSelected(true);
                assertTrue(field(Messages.text("preceding.invoice")).getParent().isVisible());
                assertTrue(field(Messages.text("preceding.invoice")).getWidth() >= 70, width + ": " + field(Messages.text("preceding.invoice")).getWidth());
                assertEquals(places, places(watched), "credit note at " + width);
                assertEquals(createTop, top(button(Messages.text("create.and.open"))), "credit note at " + width);
                radio(Messages.text("invoice")).setSelected(true);
                assertFalse(field(Messages.text("preceding.invoice")).getParent().isVisible());
                assertEquals(places, places(watched), "invoice at " + width);
                field(Messages.text("field.quantity.format", Messages.text("line", 1))).setText("x");
                assertEquals(places, places(watched), "wrong quantity at " + width);
                assertEquals(createTop, top(button(Messages.text("create.and.open"))), "wrong quantity at " + width);
                assertTrue(shows(Messages.text("vat.total", "20", "—")), "no amount of the last valid entry stays");
                field(Messages.text("field.quantity.format", Messages.text("line", 1))).setText("2");
                for (Country country : Country.values()) {
                    this.<Country>box(Messages.text("country")).setValue(country);
                    assertEquals(places.get(2), places(watched).get(2), country + " at " + width);
                    if (width != 1000) {
                        // In the narrowest second column a long address takes two lines.
                        assertEquals(createTop, top(button(Messages.text("create.and.open"))), country + " at " + width);
                    }
                    assertEquals(country.note().isEmpty(), !shows(shownNote(country)), country.label());
                }
            }
            return null;
        });
    }

    /** Below 630 the fields stack in one column, where the hidden preceding invoice must leave no gap. */
    @Test
    void noGapIsLeftUnderTheTypeRowAtAnyWidth() throws Exception {
        onFx(() -> {
            for (int width : List.of(500, 640, 700, 800, 1000, 1180, 1400)) {
                open(DesktopTheme.LIGHT, width, 900, 1, false);
                assertNoGapUnderType("width " + width);
                radio(Messages.text("credit.note")).setSelected(true);
                radio(Messages.text("invoice")).setSelected(true);
                assertNoGapUnderType("after a credit note at " + width);
                assertNothingCut("width " + width);
            }
            return null;
        });
    }

    /** The invoice number row follows the Type row after the grid's own row gap. */
    private void assertNoGapUnderType(String where) {
        Region type = (Region) radio(Messages.text("invoice")).getParent();
        GridPane fields = (GridPane) type.getParent();
        double typeBottom = type.getBoundsInParent().getMaxY();
        double next = fields.getChildren().stream()
            .filter(node -> node.isManaged() && node.getBoundsInParent().getMinY() >= typeBottom)
            .mapToDouble(node -> node.getBoundsInParent().getMinY()).min().orElseThrow();
        assertEquals(fields.getVgap(), next - typeBottom, 1.5, where);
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
                        this.<Process>box(Messages.text("process.bt.23")).setValue(Process.S2);
                        button(Messages.text("add.discount")).fire();
                        button(Messages.text("add.charge")).fire();
                        assertTrue(shows(Messages.text("amount.due")) && shows("0.00 EUR"));
                        ComboBox<?> country = box(Messages.text("country"));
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
                    this.<Country>box(Messages.text("country")).setValue(Country.POLAND);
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
                field(Messages.text("issue.date")).setText("12/12/2026");
                field(Messages.text("field.description.format", Messages.text("line", 1))).setText("Updated work");
                button(Messages.text("add.discount")).fire();
                button(Messages.text("add.charge")).fire();
                layOut();
                assertTrue(field(Messages.text("issue.date")).getWidth() > 180);
                assertTrue(field(Messages.text("field.description.format", Messages.text("line", 1))).getWidth() > 240);
                assertTrue(field(Messages.text("issue.date")).getAccessibleHelp().contains(Messages.LANGUAGE.equals("en") ? "YYYY-MM-DD" : Messages.text("date.hint", "2000", "2099")));
                assertTrue(shows(Messages.text("date.hint", "2000", "2099")));
                assertTrue(button(Messages.text("create.and.open")).isDisabled());
                assertTrue(button(Messages.text("go.to.field")).isVisible());
                button(Messages.text("go.to.field")).fire();
                assertEquals(field(Messages.text("issue.date")), scene.getFocusOwner());
                assertNothingCut("narrow at 160%");
                root.resize(1800, 1000);
                layOut();
                assertEquals("Updated work", field(Messages.text("field.description.format", Messages.text("line", 1))).getText());
                field(Messages.text("issue.date")).setText("2026-12-12");
                assertFalse(button(Messages.text("create.and.open")).isDisabled());
                assertFalse(shows(Messages.text("date.hint", "2000", "2099")));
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

    @Test
    void anUnusableRowIsExplainedInTheUiLanguage() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1180, 680, 1, false);
            String line = Messages.text("line", 1);
            var fields = List.of("field.description.format", "field.quantity.format", "row.net.price");
            var problems = List.of("test.invoice.description.range", "test.invoice.quantity.range",
                "test.invoice.price.range");
            for (int index = 0; index < fields.size(); index++) {
                TextField field = field(Messages.text(fields.get(index), line));
                String text = field.getText();
                field.setText("");
                assertTrue(shows(Messages.text(problems.get(index))), problems.get(index));
                field.setText(text);
            }
            button(Messages.text("add.charge")).fire();
            field(Messages.text("field.amount.format", Messages.text("freight.charge", 1))).setText("0");
            assertTrue(shows(Messages.text("test.invoice.adjustment.range")));
            return null;
        });
    }

    @Test
    void translatedFormAt1100() throws Exception {
        onFx(() -> {
            open(DesktopTheme.LIGHT, 1100, 900, 1, false);
            var fields = List.<Node>of(field(Messages.text("invoice.number")), field(Messages.text("issue.date")));
            var before = places(fields);
            radio(Messages.text("credit.note")).setSelected(true);
            layOut();
            assertEquals(before, places(fields));
            assertNothingCut(Messages.LANGUAGE);
            field(Messages.text("field.quantity.format", Messages.text("line", 1))).setText("x");
            assertTrue(shows(Messages.text("vat.total", "20", "—")), Messages.LANGUAGE);
            return null;
        });
    }

    private static String shownNote(Country country) {
        return Messages.LANGUAGE.equals("en") || country.note().isEmpty() ? country.note()
            : Messages.text("domestic", "AEAT");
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
