package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.locks.LockSupport;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class AccessibleCodeAreaClipboardTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private static void ctrl(AccessibleCodeArea area, KeyCode code) {
        Event.fireEvent(area, new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, true, false, false));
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

    @Test
    void ctrlCPutsTheSelectedTextOnTheClipboardAsPlainText() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea area = new AccessibleCodeArea("XML");
            area.replaceText("<a>one</a>\n<b>two</b>");
            area.selectRange(3, 6);
            // This is the machine's clipboard: another program can hold it, or copy something, at that moment.
            for (int attempt = 0; attempt < 5; attempt++) {
                ctrl(area, KeyCode.C);
                if ("one".equals(Clipboard.getSystemClipboard().getString())) {
                    return;
                }
                LockSupport.parkNanos(200_000_000L);
            }
            ctrl(area, KeyCode.C);
            assertEquals("one", Clipboard.getSystemClipboard().getString());
        });
    }

    @Test
    void ctrlVReplacesTheSelectionWithTheClipboardText() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea area = new AccessibleCodeArea("XML");
            area.replaceText("<a>one</a>");
            area.selectRange(3, 6);
            ClipboardContent content = new ClipboardContent();
            content.putString("1\r\n2");
            Clipboard.getSystemClipboard().setContent(content);
            ctrl(area, KeyCode.V);
            assertEquals("<a>1\n2</a>", area.getText());
        });
    }

    @Test
    void ctrlXCutsTheSelection() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea area = new AccessibleCodeArea("XML");
            area.replaceText("<a>one</a>");
            area.selectRange(3, 6);
            ctrl(area, KeyCode.X);
            assertEquals("<a></a>", area.getText());
            assertEquals("one", Clipboard.getSystemClipboard().getString());
        });
    }

    @Test
    void undoAfterLoadingADocumentNeverBringsBackThePreviousDocument() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea area = new AccessibleCodeArea("XML");
            area.loadDocument("<a>first invoice</a>");
            area.loadDocument("<b>second invoice</b>");
            area.undo();
            area.undo();
            assertEquals("<b>second invoice</b>", area.getText());
        });
    }

    @Test
    void editsAfterLoadingStayUndoable() throws Exception {
        onFxThread(() -> {
            AccessibleCodeArea area = new AccessibleCodeArea("XML");
            area.loadDocument("<a>one</a>");
            area.insertText(3, "x");
            area.getUndoManager().preventMerge();
            area.undo();
            assertEquals("<a>one</a>", area.getText());
        });
    }
}
