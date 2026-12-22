package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class XmlFoldingTest {
    /** Lines 0 to 8; Party is 1 to 5, Address 3 to 4. */
    private static final String XML = """
        <Invoice>
          <Party>
            <ID>1</ID>
            <Address>
              <City>Paris</City>
            </Address>
          </Party>
          <Note>end</Note>
        </Invoice>""";

    private AccessibleCodeArea editor;
    private XmlFolding folding;
    private int edits;

    @BeforeAll
    static void startToolkit() throws Exception {
        FxToolkit.require();
    }

    private static <T> T onFx(Callable<T> action) throws Exception {
        FutureTask<T> task = new FutureTask<>(action);
        Platform.runLater(task);
        return task.get(60, TimeUnit.SECONDS);
    }

    private void open(String xml) {
        editor = new AccessibleCodeArea("Invoice XML");
        editor.getStyleClass().add("xml-editor");
        editor.replaceText(xml);
        editor.forgetUndoHistory();
        editor.moveTo(0);
        folding = XmlFolding.of(editor);
        editor.setParagraphGraphicFactory(folding.gutter());
        folding.setRanges(XmlFoldRanges.of(xml));
        Scene scene = new Scene(new StackPane(editor), 800, 600);
        scene.getStylesheets().add(getClass().getResource("peppol-utils.css").toExternalForm());
        layout();
        edits = 0;
        editor.plainTextChanges().subscribe(change -> edits++);
    }

    private void layout() {
        editor.getScene().getRoot().applyCss();
        editor.getScene().getRoot().layout();
    }

    /** The lines that show, by their 0-based numbers. */
    private String shown() {
        for (int line = 0; line < editor.getParagraphs().size(); line++) {
            assertEquals(folding.isHidden(line), editor.isFolded(line), "line " + line);
        }
        return IntStream.range(0, editor.getParagraphs().size()).filter(line -> !folding.isHidden(line))
            .mapToObj(String::valueOf).collect(Collectors.joining(" "));
    }

    private void press(KeyCode code, boolean shift) {
        Event.fireEvent(editor, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, false, false, false));
    }

    @Test
    void incrementalColouringMatchesAFullPassIncludingUndoAndMultilineMarkup() throws Exception {
        onFx(() -> {
            open(XML);
            var changes = new XmlSyntaxHighlighter.Edits();
            editor.plainTextChanges().subscribe(changes::changed);
            checkStyles(changes, false);
            int city = editor.getText().indexOf("Paris");
            editor.replaceText(city, city + 5, " ");
            checkStyles(changes, true);
            editor.replaceText(city, city, "Lyon");
            editor.replaceText(city, city + 1, "B");
            checkStyles(changes, true);
            editor.undo();
            checkStyles(changes, true);
            editor.replaceText(city - 1, city - 1, " code='123'");
            checkStyles(changes, true);
            editor.replaceText(city, city + 4, "country");
            checkStyles(changes, true);
            editor.replaceText(city, city, "<!-- <x>\n -->");
            checkStyles(changes, false);
            editor.undo();
            checkStyles(changes, false);
            editor.replaceText(city, city, "<![CDATA[<tag>]]>");
            checkStyles(changes, false);
            return null;
        });
    }

    private void checkStyles(XmlSyntaxHighlighter.Edits changes, boolean partial) {
        String text = editor.getText();
        var next = XmlSyntaxHighlighter.highlight(text, changes.pending());
        assertEquals(partial, next.offset() > 0);
        int caret = editor.getCaretPosition();
        XmlSyntaxHighlighter.apply(editor, changes, next);
        assertEquals(caret, editor.getCaretPosition());
        assertEquals(text, editor.getText());
        org.junit.jupiter.api.Assertions.assertNull(XmlSyntaxHighlighter.changedRange(
            editor.getStyleSpans(0, text.length()), XmlSyntaxHighlighter.compute(text),
            index -> text.charAt(index) == '\n'));
    }

    @Test
    void collapsingHidesLinesWithoutTouchingTheTextOrTheUndoHistory() throws Exception {
        onFx(() -> {
            open(XML);
            folding.toggle(3);
            assertEquals("0 1 2 3 5 6 7 8", shown());
            folding.toggle(1);
            assertEquals("0 1 6 7 8", shown());
            layout();
            layout();
            // The mark stands right after the text of the line that stays.
            var more = editor.lookup(".xml-fold-more");
            assertTrue(more.isVisible());
            var text = editor.getCharacterBoundsOnScreen(editor.getAbsolutePosition(1, 0),
                editor.getAbsolutePosition(1, editor.getParagraphLength(1)));
            text.ifPresent(bounds -> assertEquals(bounds.getMaxX() + 6,
                more.localToScreen(more.getBoundsInLocal()).getMinX(), 2));
            assertEquals(XML, editor.getText());
            assertEquals(0, edits);
            assertFalse(editor.isUndoAvailable());
            // Syntax colours applied meanwhile leave the lines hidden.
            XmlSyntaxHighlighter.apply(editor, new XmlSyntaxHighlighter.Edits(), XmlSyntaxHighlighter.highlight(XML, null));
            assertEquals("0 1 6 7 8", shown());
            // The element inside is still collapsed when the outer one opens.
            folding.toggle(1);
            assertEquals("0 1 2 3 5 6 7 8", shown());
            folding.expandAll();
            assertEquals("0 1 2 3 4 5 6 7 8", shown());
            folding.collapseAll();
            assertEquals("0 1 6 7 8", shown());
            return null;
        });
    }

    @Test
    void theCaretLeavesAHiddenLineAndTheArrowsStepOverIt() throws Exception {
        onFx(() -> {
            open(XML);
            editor.moveTo(4, 3);
            assertTrue(folding.collapseAtCaret());
            assertEquals("0 1 2 3 5 6 7 8", shown());
            assertEquals(3, editor.getCurrentParagraph());
            assertTrue(folding.collapseAtCaret());
            assertEquals("0 1 6 7 8", shown());
            assertEquals(1, editor.getCurrentParagraph());
            press(KeyCode.DOWN, false);
            assertEquals(6, editor.getCurrentParagraph());
            press(KeyCode.UP, true);
            assertEquals(1, editor.getCurrentParagraph());
            assertTrue(editor.getSelectedText().contains("Paris"));
            editor.moveTo(1, editor.getParagraphLength(1));
            press(KeyCode.RIGHT, false);
            assertEquals(6, editor.getCurrentParagraph());
            assertEquals(0, editor.getCaretColumn());
            press(KeyCode.LEFT, false);
            assertEquals(1, editor.getCurrentParagraph());
            assertTrue(folding.expandAtCaret());
            assertEquals("0 1 2 3 5 6 7 8", shown());
            return null;
        });
    }

    @Test
    void whateverPutsTheCaretInsideExpandsIt() throws Exception {
        onFx(() -> {
            open(XML);
            folding.collapseAll();
            int match = XML.indexOf("Paris");
            editor.selectRange(match, match + 5);
            return null;
        });
        onFx(() -> {
            assertEquals("0 1 2 3 4 5 6 7 8", shown());
            assertEquals("Paris", editor.getSelectedText());
            return null;
        });
    }

    @Test
    void editsMoveCollapsedPartsAndExpandThoseTheyJoin() throws Exception {
        onFx(() -> {
            open(XML);
            folding.toggle(3);
            // A new line above, then typing on the collapsed line itself.
            editor.insertText(0, editor.getParagraphLength(0), "\n  <New/>");
            assertEquals("0 1 2 3 4 6 7 8 9", shown());
            editor.insertText(4, editor.getParagraphLength(4) - 1, " a=\"1\"");
            assertEquals("0 1 2 3 4 6 7 8 9", shown());
            // Delete at the end of the collapsed line joins it with the first hidden one.
            int end = editor.getAbsolutePosition(4, editor.getParagraphLength(4));
            editor.deleteText(end, end + 1);
            assertEquals("0 1 2 3 4 5 6 7 8", shown());
            // Another document starts expanded.
            folding.setRanges(XmlFoldRanges.of(editor.getText()));
            folding.collapseAll();
            assertTrue(folding.hiddenLines() > 0);
            editor.replaceText(XML);
            assertEquals("0 1 2 3 4 5 6 7 8", shown());
            return null;
        });
    }

    @Test
    void theArrowsFollowTheirLinesWhenLinesComeAndGo() throws Exception {
        onFx(() -> {
            open(XML);
            assertEquals("1 2 4", arrows());
            editor.insertText(editor.getAbsolutePosition(2, 0), "    <!-- new -->\n");
            assertEquals("1 2 5", arrows());
            editor.undo();
            assertEquals("1 2 4", arrows());
            editor.redo();
            folding.setRanges(XmlFoldRanges.of(editor.getText()));
            assertEquals("1 2 5", arrows());
            return null;
        });
    }

    /** The line numbers beside an arrow, as drawn. */
    private String arrows() {
        layout();
        return editor.lookupAll(".xml-gutter").stream().filter(row -> row.lookup(".xml-fold-glyph") != null)
            .map(row -> Integer.valueOf(((Label) row.lookup(".lineno")).getText().strip())).sorted()
            .map(String::valueOf).collect(Collectors.joining(" "));
    }

    @Test
    void aLongElementStaysOpenAndSoDoesOneTooManyNearby() throws Exception {
        int max = XmlFolding.MAX_HIDDEN;
        // Two parts of 2,000 lines beside each other are too many; far apart both collapse.
        assertEquals(Map.of(1, 2001), XmlFolding.withinLimit(new TreeMap<>(Map.of(1, 2001, 2003, 4003))));
        assertEquals(Map.of(1, 2001, 2203, 4203),
            XmlFolding.withinLimit(new TreeMap<>(Map.of(1, 2001, 2203, 4203))));
        // A part inside a collapsed one hides nothing more.
        assertEquals(Map.of(1, max, 2, max - 1), XmlFolding.withinLimit(new TreeMap<>(Map.of(1, max, 2, max - 1))));
        onFx(() -> {
            String half = "<A>\n" + "<b/>\n".repeat(max - 10) + "</A>\n";
            open("<Invoice>\n" + half + half + "</Invoice>");
            StringBuilder refused = new StringBuilder();
            folding.setOnRefused(refused::append);
            folding.toggle(0);
            assertEquals(0, folding.hiddenLines());
            folding.toggle(1);
            assertEquals(max - 10, folding.hiddenLines());
            assertEquals("", refused.toString());
            folding.toggle(max - 10 + 2 + 1);
            assertEquals(XmlFolding.TOO_MANY, refused.toString());
            assertEquals(max - 10, folding.hiddenLines());
            return null;
        });
    }
}
