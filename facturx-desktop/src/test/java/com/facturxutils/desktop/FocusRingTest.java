package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.Pane;
import javafx.scene.layout.Region;
import org.junit.jupiter.api.Test;

class FocusRingTest {
    @Test
    void aClickedControlShowsNoRing() {
        FocusRing ring = new FocusRing();
        Region button = new Region();

        ring.pointerPressed();
        ring.update(button, true);

        assertFalse(hasRing(button));
    }

    @Test
    void aKeyPressShowsTheRingOnTheFocusOwner() {
        FocusRing ring = new FocusRing();
        Region button = new Region();

        ring.pointerPressed();
        ring.update(button, true);
        press(ring, KeyCode.TAB);
        ring.update(button, true);

        assertTrue(hasRing(button));
    }

    @Test
    void focusMovedByACommandShowsNoRingUntilTheNextNavigationKey() {
        FocusRing ring = new FocusRing();
        Region validate = new Region();
        Region verdict = new Region();

        press(ring, KeyCode.DOWN);
        ring.update(validate, true);
        assertTrue(hasRing(validate));
        // Enter alone does not hide where the user is.
        press(ring, KeyCode.ENTER);
        ring.update(validate, true);
        assertTrue(hasRing(validate));
        ring.focusMoved();
        ring.update(verdict, true);

        assertFalse(hasRing(validate));
        assertFalse(hasRing(verdict));
        press(ring, KeyCode.TAB);
        ring.update(verdict, true);
        assertTrue(hasRing(verdict));
    }

    @Test
    void aPointerPressClearsTheRing() {
        FocusRing ring = new FocusRing();
        Region button = new Region();

        press(ring, KeyCode.TAB);
        ring.update(button, true);
        ring.pointerPressed();
        ring.update(button, true);

        assertFalse(hasRing(button));
    }

    @Test
    void aModifierOnItsOwnDoesNotShowTheRing() {
        FocusRing ring = new FocusRing();
        Region button = new Region();

        press(ring, KeyCode.CONTROL);
        press(ring, KeyCode.SHIFT);
        ring.update(button, true);

        assertFalse(hasRing(button));
    }

    @Test
    void altOnItsOwnAndF6ShowTheRing() {
        // Alt alone enters the menu bar and F6 moves between panes; both are keyboard work.
        for (KeyCode code : new KeyCode[] {KeyCode.ALT, KeyCode.F6}) {
            FocusRing ring = new FocusRing();
            Region button = new Region();
            ring.pointerPressed();
            press(ring, code);
            ring.update(button, true);
            assertTrue(hasRing(button), code.toString());
        }
    }

    @Test
    void anInactiveWindowShowsNoRing() {
        FocusRing ring = new FocusRing();
        Region button = new Region();

        press(ring, KeyCode.TAB);
        ring.update(button, false);
        assertFalse(hasRing(button));

        ring.update(button, true);
        assertTrue(hasRing(button));
    }

    @Test
    void screenCaptureKeysLeaveAPointerSelectionUnmarked() {
        FocusRing ring = new FocusRing();
        Region row = new Region();
        press(ring, KeyCode.PRINTSCREEN);
        press(ring, KeyCode.WINDOWS);
        press(ring, KeyCode.SHIFT);
        ring.keyPressed(key(KeyCode.S, true, false, true));
        // Windows may intercept its modifier before JavaFX sees the letter.
        ring.keyPressed(key(KeyCode.S, true, false, false));
        ring.update(row, true);
        assertFalse(hasRing(row));
    }

    @Test
    void aShortcutThatMovesTheFocusShowsNoRing() {
        FocusRing ring = new FocusRing();
        Region field = new Region();
        press(ring, KeyCode.TAB);
        ring.keyPressed(key(KeyCode.L, false, true, false));
        ring.focusMoved();
        ring.update(field, true);
        assertFalse(hasRing(field));
    }

    @Test
    void movingTheMouseEndsTheMenuRingUntilTheNextKey() {
        FocusRing ring = new FocusRing();
        ring.pointerMoved(10, 10);
        press(ring, KeyCode.F10);
        assertTrue(ring.menuRing());
        // The scene changed under a resting pointer.
        assertFalse(ring.pointerMoved(10, 10));
        assertTrue(ring.menuRing());

        assertTrue(ring.pointerMoved(11, 10));
        assertFalse(ring.menuRing());
        Region button = new Region();
        ring.update(button, true);
        assertTrue(hasRing(button), "the focused control keeps its own ring");

        press(ring, KeyCode.RIGHT);
        assertTrue(ring.menuRing());
    }

    @Test
    void aFocusMoveThatANavigationKeyPutsOffKeepsTheRing() throws Exception {
        FxToolkit.require();
        for (KeyCode code : new KeyCode[] {KeyCode.F8, KeyCode.F5}) {
            FutureTask<Scene> pressed = new FutureTask<>(() -> {
                Button previous = new Button("Previous card");
                Button next = new Button("Next card");
                Pane root = new Pane(previous, next);
                Scene scene = new Scene(root);
                FocusRing.install(scene);
                previous.requestFocus();
                previous.setOnKeyPressed(event -> {
                    FocusRing.runLater(scene, next::requestFocus);
                    // The rebuilt card takes the focused button away before the new one gets the focus.
                    Platform.runLater(root::requestFocus);
                    FocusRing.runLater(scene, next::requestFocus);
                });
                Event.fireEvent(previous, key(code, false, false, false));
                return scene;
            });
            Platform.runLater(pressed);
            Scene scene = pressed.get(20, TimeUnit.SECONDS);
            FutureTask<Boolean> ring = new FutureTask<>(() -> {
                assertEquals("Next card", ((Button) scene.getFocusOwner()).getText());
                return scene.getRoot().getPseudoClassStates().contains(FocusRing.KEYBOARD_MODALITY);
            });
            Platform.runLater(ring);
            assertEquals(code == KeyCode.F8, ring.get(20, TimeUnit.SECONDS), code.toString());
        }
    }

    private static void press(FocusRing ring, KeyCode code) {
        ring.keyPressed(key(code, false, false, false));
    }

    private static KeyEvent key(KeyCode code, boolean shift, boolean control, boolean meta) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, shift, control, false, meta);
    }

    private static boolean hasRing(Node node) {
        return node.getPseudoClassStates().contains(FocusRing.FOCUS_RING);
    }
}
