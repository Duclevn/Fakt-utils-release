package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class XmlFindBarReplaceTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private static void onFxThread(Runnable body) throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                body.run();
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        done.get(60, TimeUnit.SECONDS);
    }

    private static final String XML = "<a>Cat</a><b>cat and CAT</b>";

    @Test
    void theFirstReplaceSelectsAMatchAndTheNextOneReplacesIt() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText(XML);
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("cat", "dog");

            bar.replaceCurrent();
            assertEquals(XML, editor.getText(), "the first press only selects the next match");
            assertEquals("Cat", editor.getSelectedText());

            bar.replaceCurrent();
            assertEquals("<a>dog</a><b>cat and CAT</b>", editor.getText());
            assertEquals("cat", editor.getSelectedText(), "and the next match is already selected");

            bar.replaceCurrent();
            bar.replaceCurrent();
            bar.replaceCurrent();
            assertEquals("<a>dog</a><b>dog and dog</b>", editor.getText());
        });
    }

    @Test
    void aReplacementThatContainsTheQueryIsNotReplacedAgain() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText("cat cat");
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("cat", "cats");
            bar.replaceCurrent();
            bar.replaceCurrent();
            bar.replaceCurrent();
            assertEquals("cats cats", editor.getText());
        });
    }

    @Test
    void replaceAllChangesEveryMatchAndOneUndoRestoresThem() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText(XML);
            editor.getUndoManager().forgetHistory();
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("cat", "x");

            bar.replaceAll();
            assertEquals("<a>x</a><b>x and x</b>", editor.getText());
            assertEquals(Messages.text("find.replaced", 3), bar.statusText());

            editor.undo();
            assertEquals(XML, editor.getText(), "one Ctrl+Z undoes the whole Replace all");
        });
    }

    @Test
    void replaceAllWithAnEmptyReplacementDeletesTheMatches() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText("<a>-x-x-</a>");
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("x", "");
            bar.replaceAll();
            assertEquals("<a>---</a>", editor.getText());
        });
    }

    @Test
    void aReadOnlyEditorIsNeverChanged() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText(XML);
            editor.setEditable(false);
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("cat", "dog");
            bar.replaceCurrent();
            bar.replaceAll();
            assertEquals(XML, editor.getText());
        });
    }

    @Test
    void withoutAQueryNothingIsReplaced() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea editor = new AccessibleCodeArea("XML");
            editor.replaceText(XML);
            XmlFindBar bar = new XmlFindBar(editor);
            bar.setTexts("", "dog");
            bar.replaceCurrent();
            bar.replaceAll();
            assertEquals(XML, editor.getText());
        });
    }
}
