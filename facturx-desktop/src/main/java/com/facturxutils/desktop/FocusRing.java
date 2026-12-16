package com.facturxutils.desktop;

import javafx.application.Platform;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.TouchEvent;
import javafx.stage.Window;

/**
 * Shows the 2px focus ring only where the user went with a navigation key (Tab, arrows, F6, Alt into the menus).
 * The stylesheet draws rings on {@code :focus-ring} instead of {@code :focused}; JavaFX's own
 * {@code :focus-visible} is always cleared by {@code requestFocus()}, which many navigation handlers call.
 *
 * <p>A focus change while a navigation key is being handled keeps the ring and takes it along. Any other focus
 * change was made by the app for a command, such as the move to the verdict when a validation ends: the focus moves
 * as before, for screen readers and the next Tab, but without a ring. Enter or Space on a control that keeps the
 * focus leaves its ring alone. Text fields keep {@code :focused}, because a clicked field still needs to show where
 * typing goes.
 */
final class FocusRing {
    static final PseudoClass FOCUS_RING = PseudoClass.getPseudoClass("focus-ring");
    /**
     * Set on the scene's root while the user works from the keyboard. The menu bar marks the menu it
     * moves to as hovered, not focused, so its keyboard position can only be styled through this.
     * Moving the mouse clears it until the next key: a menu under the pointer must not look focused.
     */
    static final PseudoClass KEYBOARD_MODALITY = PseudoClass.getPseudoClass("keyboard-modality");

    private boolean keyboard;
    private boolean navigating;
    private boolean pointing;
    private double pointerX = Double.NaN;
    private double pointerY = Double.NaN;
    private Node marked;

    /** Tracks the scene's input modality and focus owner from now on. */
    static void install(Scene scene) {
        FocusRing ring = new FocusRing();
        scene.getProperties().put(FocusRing.class, ring);
        Runnable refresh = () -> {
            ring.update(scene.getFocusOwner(), isWindowFocused(scene.getWindow()));
            if (scene.getRoot() != null) {
                scene.getRoot().pseudoClassStateChanged(KEYBOARD_MODALITY, ring.menuRing());
            }
        };
        var dispatcher = scene.getEventDispatcher();
        scene.setEventDispatcher((event, tail) -> {
            if (!(event instanceof KeyEvent key)) {
                return dispatcher.dispatchEvent(event, tail);
            }
            boolean previous = ring.navigating;
            try {
                if (key.getEventType() == KeyEvent.KEY_PRESSED) {
                    ring.keyPressed(key);
                    refresh.run();
                }
                // Menus can take focus on Alt release. Releasing a key after a command
                // must not bring a ring back.
                ring.navigating = ring.keyboard && isNavigation(key);
                return dispatcher.dispatchEvent(event, tail);
            } finally {
                ring.navigating = previous;
            }
        });
        scene.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            ring.pointerPressed();
            refresh.run();
        });
        scene.addEventFilter(MouseEvent.MOUSE_MOVED, event -> {
            if (ring.pointerMoved(event.getScreenX(), event.getScreenY())) {
                refresh.run();
            }
        });
        scene.addEventFilter(TouchEvent.TOUCH_PRESSED, event -> {
            ring.pointerPressed();
            refresh.run();
        });
        scene.focusOwnerProperty().addListener((obs, was, now) -> {
            ring.focusMoved();
            refresh.run();
        });
        scene.windowProperty().addListener((obs, was, now) -> {
            if (now != null) {
                now.focusedProperty().addListener((focusObs, wasFocused, focused) -> refresh.run());
            }
            refresh.run();
        });
        if (scene.getWindow() != null) {
            scene.getWindow().focusedProperty().addListener((obs, was, focused) -> refresh.run());
        }
    }

    /** Runs {@code action} later; a focus move in it counts as part of the navigation key being handled now, if any. */
    static void runLater(Scene scene, Runnable action) {
        FocusRing ring = (FocusRing) scene.getProperties().get(FocusRing.class);
        if (ring == null || !ring.navigating) {
            Platform.runLater(action);
            return;
        }
        Platform.runLater(() -> {
            // Replacing the focused control may have ended the ring in between.
            ring.keyboard = true;
            ring.navigating = true;
            try {
                action.run();
            } finally {
                ring.navigating = false;
            }
        });
    }

    void keyPressed(KeyEvent event) {
        if (isNavigation(event)) {
            pointing = false;
            keyboard = true;
        }
    }

    /**
     * The focus went to another control. Outside a navigation key the app moved it (a command ran, a page closed, a
     * validation ended), and the control it is on now gets no ring until the next navigation key.
     */
    void focusMoved() {
        if (!navigating) {
            keyboard = false;
        }
    }

    private static boolean isNavigation(KeyEvent event) {
        KeyCode code = event.getCode();
        return code.isNavigationKey() || code.isArrowKey() || code == KeyCode.TAB
            || code == KeyCode.F6 || code == KeyCode.F8 || code == KeyCode.F10
            || code == KeyCode.CONTEXT_MENU
            || code == KeyCode.ALT || (event.isAltDown() && code.isLetterKey());
    }

    void pointerPressed() {
        keyboard = false;
    }

    /**
     * True when the move ends the menu bar's ring. JavaFX also reports moves of a resting pointer when the
     * scene under it changes; those do not count.
     */
    boolean pointerMoved(double screenX, double screenY) {
        boolean moved = !Double.isNaN(pointerX) && (screenX != pointerX || screenY != pointerY);
        pointerX = screenX;
        pointerY = screenY;
        boolean ends = moved && menuRing();
        pointing |= moved;
        return ends;
    }

    /** Whether the menu that the menu bar marks as hovered is the keyboard's. */
    boolean menuRing() {
        return keyboard && !pointing;
    }

    /** Moves the ring to {@code owner}, or clears it when the ring should not show. */
    void update(Node owner, boolean windowFocused) {
        Node target = keyboard && windowFocused ? owner : null;
        if (marked != null && marked != target) {
            marked.pseudoClassStateChanged(FOCUS_RING, false);
            marked = null;
        }
        if (target != null && marked == null) {
            target.pseudoClassStateChanged(FOCUS_RING, true);
            marked = target;
        }
    }

    private static boolean isWindowFocused(Window window) {
        return window != null && window.isFocused();
    }
}
