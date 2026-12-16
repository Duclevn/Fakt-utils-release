package com.facturxutils.desktop;

import java.util.function.Supplier;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;

/**
 * Keeps keyboard focus across a panel that clears and rebuilds its nodes.
 * Rebuilt controls are tagged with a stable key; {@link #beforeRebuild()}
 * remembers the key of the focused control and {@link #afterRebuild()} focuses
 * the equivalent new control.
 *
 * <p>Two JavaFX behaviours shape this. A focused node that is removed stays the
 * scene's focus owner, detached, so a detached owner still counts as "in the
 * panel". And a focused control that becomes disabled (a lookup button while
 * its lookup runs) loses focus at the next pulse to whatever control follows
 * it, which may be outside the panel. Until the target is enabled again, focus
 * is therefore parked on the panel itself, or on its shown progress indicator
 * when one is given. The key survives later rebuilds, and
 * the user can still Tab away; focusing another tagged control in the panel
 * replaces the key, and leaving the panel forgets it.
 */
final class FocusKeeper {
    private static final String KEY_PROPERTY = "facturx.focus-key";

    /** What {@link #afterRebuild()} does with a remembered key. */
    enum Step {
        /** Focus the rebuilt control. */
        FOCUS_TARGET,
        /** Hold focus on the panel: the control is disabled or gone, but focus was in the panel. */
        PARK_ON_PANEL,
        /** Focus moved out of the panel, so leave it where it is. */
        FORGET
    }

    private final Supplier<Node> root;
    private final Supplier<Node> waitNode;
    private String pendingKey;

    FocusKeeper(Supplier<Node> root) {
        this(root, () -> null);
    }

    /**
     * {@code waitNode} (a named progress indicator) holds parked focus instead
     * of the panel while it is shown, because a screen reader reads a plain
     * layout pane as an unnamed pane.
     */
    FocusKeeper(Supplier<Node> root, Supplier<Node> waitNode) {
        this.root = root;
        this.waitNode = waitNode;
    }

    /** Marks a control so it can be found again after its panel is rebuilt. */
    static <T extends Node> T tag(T node, String key) {
        node.getProperties().put(KEY_PROPERTY, key);
        return node;
    }

    /** Call before the panel's nodes are removed. */
    void beforeRebuild() {
        Node panel = root.get();
        if (panel == null || panel.getScene() == null) {
            return;
        }
        pendingKey = keyToKeep(pendingKey, panel.getScene().getFocusOwner(), panel);
    }

    /** Call after the panel's nodes are back; focuses the tagged control if there is one to focus. */
    void afterRebuild() {
        Node panel = root.get();
        if (pendingKey == null || panel == null) {
            return;
        }
        Scene scene = panel.getScene();
        if (scene == null) {
            pendingKey = null;
            return;
        }
        Node target = find(panel, pendingKey);
        switch (step(focusLeftPanel(scene.getFocusOwner(), panel), target)) {
            case FOCUS_TARGET -> {
                target.requestFocus();
                pendingKey = null;
            }
            case PARK_ON_PANEL -> {
                // A disabled target keeps its key for the next rebuild; a vanished one does not.
                if (target == null) {
                    pendingKey = null;
                }
                Node wait = waitNode.get();
                Node holder = wait != null && wait.isVisible() && wait.getScene() == scene
                    && isWithin(wait, panel) ? wait : panel;
                if (scene.getFocusOwner() != holder) {
                    holder.requestFocus();
                }
            }
            case FORGET -> pendingKey = null;
        }
    }

    /**
     * The key to remember before a rebuild: the focused control's own key when it is
     * a tagged control in the panel (the user's latest choice), otherwise the key
     * already remembered (focus is parked on the panel, or on an untagged node).
     */
    static String keyToKeep(String pendingKey, Node owner, Node panel) {
        if (owner != null && isWithin(owner, panel) && keyOf(owner) instanceof String key) {
            return key;
        }
        return pendingKey;
    }

    /** Whether focus is on a live node outside the panel. A removed (detached) owner was in the panel. */
    static boolean focusLeftPanel(Node owner, Node panel) {
        return owner != null && owner.getScene() != null && !isWithin(owner, panel);
    }

    static Step step(boolean focusLeftPanel, Node target) {
        if (focusLeftPanel) {
            return Step.FORGET;
        }
        if (target == null || target.isDisabled()) {
            return Step.PARK_ON_PANEL;
        }
        return Step.FOCUS_TARGET;
    }

    static boolean isWithin(Node node, Node ancestor) {
        return DesktopUi.isInside(node, ancestor);
    }

    static Node find(Node node, String key) {
        if (key.equals(keyOf(node))) {
            return node;
        }
        if (node instanceof Parent parent) {
            for (Node child : parent.getChildrenUnmodifiable()) {
                Node found = find(child, key);
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }

    private static Object keyOf(Node node) {
        return node.getProperties().get(KEY_PROPERTY);
    }
}
