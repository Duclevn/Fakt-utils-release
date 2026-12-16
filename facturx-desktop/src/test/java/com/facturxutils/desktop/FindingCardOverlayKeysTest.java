package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.VBox;
import org.fxmisc.richtext.CodeArea;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class FindingCardOverlayKeysTest {
    private static boolean toolkit;

    @BeforeAll
    static void startToolkit() throws InterruptedException {
        toolkit = FxToolkit.start();
    }

    private static KeyEvent key(KeyCode code, boolean shortcut) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, shortcut, false, false);
    }

    @Test
    void theCardHandlesEscAndCtrlCAndLetsEveryOtherKeyReachTheWindow() throws Exception {
        assumeTrue(toolkit, "needs a JavaFX toolkit");
        CompletableFuture<Void> done = new CompletableFuture<>();
        Platform.runLater(() -> {
            try {
                FindingCardOverlay overlay = new FindingCardOverlay(new CodeArea("a\nb"));
                int[] calls = new int[2];
                overlay.setOnClose(() -> calls[0]++);
                overlay.setOnCopy(() -> calls[1]++);
                Button inside = new Button("x");
                VBox card = new VBox(inside);
                java.util.List<KeyCode> reachedTheWindow = new java.util.ArrayList<>();
                // The overlay's own parent stands for the window around it: an event consumed in the card
                // never gets there.
                javafx.scene.layout.StackPane window = new javafx.scene.layout.StackPane(overlay);
                window.addEventHandler(KeyEvent.KEY_PRESSED, event -> reachedTheWindow.add(event.getCode()));
                overlay.show(card, 0, 0, false);

                javafx.event.Event.fireEvent(inside, key(KeyCode.ESCAPE, false));
                javafx.event.Event.fireEvent(inside, key(KeyCode.C, true));
                javafx.event.Event.fireEvent(inside, key(KeyCode.S, true));
                javafx.event.Event.fireEvent(inside, key(KeyCode.F8, false));

                assertEquals(1, calls[0], "Esc closes the card");
                assertEquals(1, calls[1], "Ctrl+C copies the finding");
                assertEquals(java.util.List.of(KeyCode.S, KeyCode.F8), reachedTheWindow,
                    "Ctrl+S and F8 go on to the window; Esc and Ctrl+C stay in the card");
                done.complete(null);
            } catch (Throwable failure) {
                done.completeExceptionally(failure);
            }
        });
        done.get(60, TimeUnit.SECONDS);
    }
}
