import com.facturxutils.desktop.FacturxDesktopLauncher;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.geometry.*;
import javafx.scene.*;
import javafx.scene.control.*;
import javafx.scene.input.*;
import javafx.scene.robot.Robot;
import javafx.stage.*;
import org.fxmisc.richtext.CodeArea;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.*;
import static javafx.scene.input.KeyCode.*;

public class DesktopCheck {
    static Stage stage;
    static Robot robot;
    static final boolean nativeInput = Boolean.getBoolean("test.nativeInput");
    static final boolean mac = System.getProperty("os.name").startsWith("Mac");
    static final KeyCode shortcut = mac ? COMMAND : CONTROL;
    static final Path output = Path.of("evidence");

    static <T> T fx(Callable<T> action) throws Exception {
        var future = new FutureTask<T>(action);
        Platform.runLater(future);
        return future.get(10, TimeUnit.SECONDS);
    }

    static void post(Runnable action) throws Exception {
        Platform.runLater(action);
        Thread.sleep(400);
    }

    static void expect(String description, BooleanSupplier condition) throws Exception {
        for (int i = 0; i < 100; i++) {
            if (fx(condition::getAsBoolean)) {
                System.out.println("PASS " + description);
                return;
            }
            Thread.sleep(150);
        }
        throw new AssertionError(description);
    }

    static boolean visible(Node item) {
        for (Node n = item; n != null; n = n.getParent()) if (!n.isVisible()) return false;
        return item != null && item.getScene() != null && item.getScene().getWindow().isShowing();
    }

    static Node node(String selector) {
        return stage.getScene().getRoot().lookupAll(selector).stream()
            .filter(DesktopCheck::visible).findFirst().orElse(null);
    }

    static ButtonBase button(String name) {
        for (Window w : List.copyOf(Window.getWindows())) {
            if (!w.isShowing() || w.getScene() == null) continue;
            // The XML toolbar behind the modal has the same accessible name.
            if ("Save changes".equals(name) && (w == stage || !w.isFocused())) continue;
            for (var n : w.getScene().getRoot().lookupAll("*")) {
                if (n instanceof ButtonBase b && visible(b) && !b.isDisabled()
                    && (name.equals(b.getAccessibleText()) || name.equals(b.getText()))) return b;
            }
        }
        return null;
    }

    static String text(String selector) {
        return node(selector) instanceof Labeled l ? l.getText() : "";
    }

    static CodeArea editor() { return (CodeArea) node(".xml-editor"); }
    static ScrollPane pdf() { return (ScrollPane) node(".pdf-page-scroll"); }

    static void shot(String label) throws Exception {
        Thread.sleep(650);
        var file = output.resolve(label + ".png");
        var p = (mac ? new ProcessBuilder("/usr/sbin/screencapture", "-x", file.toString())
            : new ProcessBuilder("scrot", "-o", file.toString())).inheritIO().start();
        if (!p.waitFor(10, TimeUnit.SECONDS) || p.exitValue() != 0 || Files.size(file) < 5000)
            throw new AssertionError("No screenshot for " + label);
        System.out.println("CAPTURE " + label);
    }

    static void key(KeyCode code, boolean command, boolean shift) throws Exception {
        if (nativeInput) {
            fx(() -> {
                if (command) robot.keyPress(shortcut);
                if (shift) robot.keyPress(SHIFT);
                robot.keyType(code);
                if (shift) robot.keyRelease(SHIFT);
                if (command) robot.keyRelease(shortcut);
                return null;
            });
        } else {
            // Keep input in our own scene when the runner denies system-wide input.
            post(() -> {
                Node target = stage.getScene().getFocusOwner();
                if (target == null) target = stage.getScene().getRoot();
                for (var type : List.of(KeyEvent.KEY_PRESSED, KeyEvent.KEY_RELEASED))
                    Event.fireEvent(target, new KeyEvent(type, "", code.getName(), code, shift, command && !mac, false, command && mac));
            });
        }
        Thread.sleep(300);
    }

    static void cmd(KeyCode code) throws Exception { key(code, true, false); }
    static void escape() throws Exception { key(ESCAPE, false, false); }

    static void paste(String value) throws Exception {
        fx(() -> {
            var clip = new ClipboardContent();
            clip.putString(value);
            return Clipboard.getSystemClipboard().setContent(clip);
        });
        cmd(V);
    }

    static void click(Supplier<Node> target) throws Exception {
        Node n = fx(target::get);
        if (n == null) throw new AssertionError("Missing click target");
        if (nativeInput) {
            fx(() -> {
                var b = n.localToScreen(n.getLayoutBounds());
                robot.mouseMove(b.getCenterX(), b.getCenterY());
                return null;
            });
            Thread.sleep(120);
            fx(() -> { robot.mouseClick(MouseButton.PRIMARY); return null; });
        } else {
            post(() -> {
                if (n instanceof ButtonBase button) {
                    button.fire();
                } else {
                    Event.fireEvent(n, new MouseEvent(MouseEvent.MOUSE_PRESSED, 5, 5, 5, 5,
                        MouseButton.PRIMARY, 1, false, false, false, false, true, false, false,
                        false, false, true, new PickResult(n, 5, 5)));
                }
            });
        }
        Thread.sleep(400);
    }

    static void click(String title) throws Exception {
        expect("Enabled control " + title, () -> button(title) != null);
        click(() -> button(title));
    }

    static void palette(String command, boolean capture) throws Exception {
        key(P, true, true);
        expect("Cmd+Shift+P", () -> node(".command-palette-field") instanceof TextField f && f.isFocused());
        if (capture) shot("10-command-palette");
        paste(command);
        expect("Command " + command, () -> node(".command-palette-field") instanceof TextField f
            && command.equals(f.getText()) && stage.getScene().getRoot().lookupAll(".command-palette-title")
                .stream().anyMatch(n -> visible(n) && n instanceof Label l && command.equals(l.getText())));
        key(ENTER, false, false);
        expect("Palette closed", () -> node(".command-palette-field") == null);
    }

    static void views() throws Exception {
        int number = 11;
        for (var theme : List.of("Dark", "Dimmed", "Christmas", "Light")) {
            palette("Theme: " + theme, number == 11);
            expect("Theme " + theme, () -> button(theme + " theme") != null);
            shot(number++ + "-" + theme);
        }
        double width = fx(stage::getWidth);
        double height = fx(stage::getHeight);
        post(() -> { stage.setWidth(760); stage.setHeight(540); });
        expect("Narrow window", () -> stage.getWidth() < width && stage.getHeight() < height && pdf() != null);
        shot("15-narrow");
        cmd(L);
        expect("Cmd+L opens lookup in place of the document", () -> node(".lookup-page-field") != null && pdf() == null);
        shot("16-lookup-offline");
        click("Close Peppol lookup");
        expect("Return to preview", () -> pdf() != null);
        post(() -> { stage.setWidth(width); stage.setHeight(height); });
        expect("Restore window", () -> Math.abs(stage.getWidth() - width) < 2 && Math.abs(stage.getHeight() - height) < 2);
        shot("17-restored");
        for (String title : List.of("Peppol code lists", "About Fakt-utils")) {
            palette(title, false);
            expect(title, () -> title.equals(text(".about-page-title")));
            shot(title.startsWith("Peppol") ? "18-code-lists" : "19-about");
            escape();
            expect("Esc returns to invoice", () -> node(".about-page-title") == null);
        }
        cmd(N);
        expect("Cmd+N", () -> node(".test-invoice-page") != null);
        shot("20-new-test-invoice");
        click("Credit note");
        expect("Credit note selected", () -> button("Credit note") instanceof RadioButton b && b.isSelected());
        shot("21-credit-note");
    }

    static void validate(String label) throws Exception {
        click(() -> node(".validate-split"));
        expect("Clean validation", () -> text(".drawer-result").endsWith("passed"));
        shot(label);
    }

    static void edit(Path file) throws Exception {
        validate("30-valid-xml");
        click("XML");
        expect("XML tab", () -> editor() != null && editor().getText().contains("DEMO-001"));
        shot("31-xml");
        cmd(F);
        expect("Cmd+F", () -> node(".xml-search-bar") != null);
        paste("DEMO-001");
        expect("One matching invoice number", () -> "DEMO-001".equals(editor().getSelectedText())
            && "1 / 1".equals(text(".xml-search-status")));
        shot("32-find");
        escape();
        expect("Focus returned to selection", () -> editor().isFocused() && "DEMO-001".equals(editor().getSelectedText()));
        paste("MAC-002");
        expect("Edit marks report stale", () -> editor().getText().contains("MAC-002")
            && button("Validate again") != null && button("XML, unsaved changes") != null);
        shot("33-unsaved");
        cmd(Z);
        expect("Cmd+Z restores invoice", () -> editor().getText().contains("DEMO-001")
            && !editor().getText().contains("MAC-002"));
        shot("34-undo");
        key(Z, true, true);
        expect("Cmd+Shift+Z reapplies edit", () -> editor().getText().contains("MAC-002"));
        click("Validate again");
        expect("Validate again", () -> text(".drawer-result").endsWith("passed"));
        shot("35-revalidated");
        cmd(S);
        expect("Cmd+S requests confirmation", () -> button("Save changes") != null);
        shot("36-confirm-save");
        click("Save changes");
        expect("File contents and saved state", () -> {
            try {
                String xml = Files.readString(file);
                return xml.contains(">MAC-002<") && !xml.contains("DEMO-001")
                    && editor() != null && editor().getText().contains(">MAC-002<")
                    && button("XML, unsaved changes") == null && text(".status-message").contains("Saved Edit.xml");
            } catch (Exception e) { return false; }
        });
        shot("37-saved");
        click("Copy");
        expect("Copy whole XML", () -> editor().getText().equals(Clipboard.getSystemClipboard().getString()));
        shot("38-copy");
    }

    static void scroll(int direction) throws Exception {
        fx(() -> {
            var view = pdf();
            var b = view.localToScreen(view.getLayoutBounds());
            if (nativeInput) {
                robot.mouseMove(b.getCenterX(), b.getCenterY());
                robot.mouseWheel((mac ? -direction : direction) * 8);
            } else {
                Event.fireEvent(view.getContent(), new ScrollEvent(ScrollEvent.SCROLL, 60, 60,
                    b.getCenterX(), b.getCenterY(), false, false, false, false, false, false,
                    0, -260 * direction, 0, -260 * direction, ScrollEvent.HorizontalTextScrollUnits.NONE, 0,
                    ScrollEvent.VerticalTextScrollUnits.NONE, 0, 0, null));
            }
            return null;
        });
        Thread.sleep(850);
    }

    static void pages() throws Exception {
        click("Original PDF");
        expect("Original PDF tab", () -> pdf() != null);
        shot("40-original-pdf");
        double initial = fx(() -> pdf().getContent().getBoundsInLocal().getHeight());
        click("Zoom in");
        expect("PDF zoom increased", () -> pdf().getContent().getBoundsInLocal().getHeight() > initial);
        shot("41-zoom");
        double top = fx(() -> pdf().getVvalue());
        scroll(1);
        double down = fx(() -> pdf().getVvalue());
        System.out.println("PDF scroll " + top + " to " + down);
        if (down <= top) throw new AssertionError("PDF did not scroll down");
        shot("42-scroll-down");
        click("XML");
        expect("PDF has CII", () -> editor() != null && editor().getText().contains("CrossIndustryInvoice"));
        shot("43-attached-cii");
        click("Original PDF");
        expect("Restored PDF position", () -> pdf() != null && Math.abs(pdf().getVvalue() - down) < 0.02);
        shot("44-scroll-restored");
        scroll(-1);
        expect("PDF scroll up", () -> pdf().getVvalue() < down);
        click("Zoom out");
        expect("PDF zoom restored", () -> Math.abs(pdf().getContent().getBoundsInLocal().getHeight() - initial) < 2);
        validate("45-validated-pdf");
        click("Visualize from XML");
        expect("Embedded XML rendered", () -> pdf() != null && text(".status-message").contains("Rendered"));
        shot("46-rendered-cii");
    }

    static void invalid() throws Exception {
        cmd(ENTER);
        expect("Cmd+Enter finds BR-CO-16", () -> "BR-CO-16".equals(text(".issue-rule")));
        shot("50-amount-error");
        click("Maximize");
        expect("Maximize validation", () -> button("Restore") != null);
        shot("50b-maximized");
        click("Restore");
        expect("Restore validation", () -> button("Maximize") != null);
        click(() -> node(".issue-rule"));
        expect("Finding opens XML detail", () -> editor() != null && node(".finding-card") != null);
        shot("51-error-in-xml");
    }

    static void convert() throws Exception {
        click("Convert");
        expect("Conversion choices", () -> node(".convert-menu") instanceof MenuButton m && m.isShowing());
        shot("60-convert-menu");
        escape();
        expect("Dismiss menu", () -> node(".convert-menu") instanceof MenuButton m && !m.isShowing());
        palette("Convert UBL to CII", false);
        expect("CII output tab", () -> node(".generated-banner") != null && editor() != null
            && editor().getText().contains("CrossIndustryInvoice") && editor().getText().contains("DEMO-001"));
        shot("61-converted-cii");
        palette("Convert CII to UBL", false);
        expect("UBL output tab", () -> node(".generated-banner") != null && editor() != null
            && editor().getText().contains("urn:oasis:names:specification:ubl:schema:xsd:Invoice-2")
            && editor().getText().contains("DEMO-001"));
        shot("62-converted-ubl");
    }

    /**
     * Presses a key in the system print dialog, which is outside the scene, until the app reports the outcome. The
     * JavaFX robot reaches it on some systems only, so the tools of the system follow.
     */
    static void answerPrintDialog(KeyCode code, String name, String outcome) throws Exception {
        for (String way : List.of("robot", "tool", "script")) {
            if ("robot".equals(way)) {
                try {
                    key(code, false, false);
                } catch (TimeoutException blocked) {
                    System.out.println("The dialog holds the JavaFX thread");
                }
            } else {
                new ProcessBuilder(System.getProperty("test.systemKey"), name, way).inheritIO().start().waitFor(30, TimeUnit.SECONDS);
            }
            for (int i = 0; i < 24; i++) {
                Thread.sleep(500);
                try {
                    if (fx(() -> outcome.equals(text(".status-message")))) {
                        System.out.println("PASS " + name + ": " + outcome + " (" + way + ")");
                        return;
                    }
                } catch (TimeoutException blocked) { }
            }
            System.out.println("No effect: " + name + " by " + way);
            shot("72-" + name + "-" + way);
        }
        throw new AssertionError(name + ": " + outcome);
    }

    static void print() throws Exception {
        expect("Print enabled", () -> button("Print") != null);
        cmd(P);
        Thread.sleep(5000);
        shot("70-print-dialog");
        if (java.awt.GraphicsEnvironment.isHeadless()) {
            expect("A headless Java runtime explains why it cannot print", () -> Window.getWindows().stream()
                .filter(Window::isShowing).flatMap(w -> w.getScene().getRoot().lookupAll(".label").stream())
                .anyMatch(n -> n instanceof Label l && l.getText() != null && l.getText().contains("openjdk-25-jre")));
            System.out.println("NO PRINT DIALOG");
            return;
        }
        answerPrintDialog(ESCAPE, "Escape", "Printing cancelled.");
        click("Print");
        Thread.sleep(5000);
        answerPrintDialog(ENTER, "Return", "Sent to printer.");
        shot("71-printed");
    }

    static void language() throws Exception {
        palette("Language: Deutsch", false);
        expect("Restart confirmation", () -> button("Restart now") != null);
        shot("80-language");
        click("Cancel");
        expect("Cancel keeps the window", () -> button("Restart now") == null && pdf() != null);
        palette("Language: Deutsch", false);
        expect("Restart confirmation again", () -> button("Restart now") != null);
        System.out.println("PASS scenario language");
        click("Restart now");
        Thread.sleep(20000);
        throw new AssertionError("The app did not close for the restart");
    }

    static void german() throws Exception {
        expect("The window speaks German", () -> stage.getScene().getRoot().lookupAll(".label").stream()
            .anyMatch(n -> visible(n) && n instanceof Label l && "Übersicht".equals(l.getText())));
        shot("82-german");
    }

    static void run(String scenario, Path file) {
        int status = 1;
        try {
            System.out.println("Input mode: " + (nativeInput ? "Robot" : "JavaFX scene events and control actions"));
            Thread.sleep(2000);
            for (int i = 0; i < 80 && stage == null; i++) {
                try {
                    stage = fx(() -> Window.getWindows().stream().filter(Stage.class::isInstance)
                        .map(Stage.class::cast).filter(s -> s.isShowing() && s.getScene().lookup(".app-root") != null)
                        .findFirst().orElse(null));
                } catch (IllegalStateException starting) { }
                Thread.sleep(250);
            }
            if (stage == null) throw new AssertionError("No app window");
            if (nativeInput) robot = fx(Robot::new);
            expect("Invoice preview loaded", () -> pdf() != null && node(".pdf-page-slot") != null);
            Thread.sleep(2500);
            switch (scenario) {
                case "views" -> views();
                case "edit" -> edit(file);
                case "pages" -> pages();
                case "invalid" -> invalid();
                case "convert" -> convert();
                case "print" -> print();
                case "language" -> language();
                case "german" -> german();
                default -> throw new IllegalArgumentException(scenario);
            }
            System.out.println("PASS scenario " + scenario);
            status = 0;
        } catch (Throwable problem) {
            problem.printStackTrace();
            try { shot("failure-" + scenario); } catch (Exception ignored) {}
        } finally {
            System.exit(status);
        }
    }

    public static void main(String[] args) throws Exception {
        Thread.ofPlatform().daemon().start(() -> run(args[0], Path.of(args[1])));
        FacturxDesktopLauncher.main(new String[] {args[1]});
    }
}
