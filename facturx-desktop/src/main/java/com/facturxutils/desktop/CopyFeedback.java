package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.copyToClipboard;
import static com.facturxutils.desktop.DesktopUi.statusIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import javafx.animation.PauseTransition;
import javafx.css.PseudoClass;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;

/**
 * The copy buttons of the Peppol lookup and what they show once they have copied: the
 * icon turns into a check mark for a moment, the tooltip and the accessible name say
 * Copied, and the lookup panel, the {@link Host} above the button, shows a short note
 * with the copied value at its foot. All methods run on the JavaFX application thread.
 */
final class CopyFeedback {
    /** The node property under which a {@link Host} waits for the copy buttons below it. */
    static final String HOST = "peppol-utils.copy-feedback-host";
    static final Duration SHOWN = Duration.seconds(1.5);
    private static final PseudoClass COPIED = PseudoClass.getPseudoClass("copied");

    /** A node that shows what a copy button below it has copied. */
    interface Host {
        void copied(String value);
    }

    private CopyFeedback() {
    }

    /**
     * An icon-only button that copies {@code value}. The tooltip and the accessible name
     * read {@code tooltipText} and {@code accessibleText} at rest and Copied for a moment
     * after a copy.
     */
    static Button button(String value, String tooltipText, String accessibleText, double size) {
        StackPane copyIcon = icon(DesktopUi.COPY_ICON, "peppol-copy-icon");
        StackPane doneIcon = icon(DesktopUi.DONE_ICON, "peppol-copied-icon");
        Button button = new Button();
        button.setGraphic(copyIcon);
        button.setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
        zoomedSize(button, size, size);
        Tooltip tooltip = new Tooltip(tooltipText);
        button.setTooltip(tooltip);
        button.setAccessibleText(accessibleText);
        button.getStyleClass().add("peppol-copy-button");
        PauseTransition restore = new PauseTransition(SHOWN);
        restore.setOnFinished(event -> {
            tooltip.setText(tooltipText);
            button.setAccessibleText(accessibleText);
            button.setGraphic(copyIcon);
            button.pseudoClassStateChanged(COPIED, false);
        });
        button.setOnAction(event -> {
            copyToClipboard(value);
            tooltip.setText(Messages.text("copied"));
            button.setAccessibleText(Messages.text("copied.value", value));
            button.setGraphic(doneIcon);
            button.pseudoClassStateChanged(COPIED, true);
            restore.playFromStart();
            announce(button, value);
        });
        return button;
    }

    /** Hands the copied value to the nearest {@link Host} above the node; false when there is none. */
    static boolean announce(Node source, String value) {
        for (Node node = source; node != null; node = node.getParent()) {
            if (node.getProperties().get(HOST) instanceof Host host) {
                host.copied(value);
                return true;
            }
        }
        return false;
    }

    private static StackPane icon(String path, String styleClass) {
        StackPane icon = zoomedSize(new StackPane(statusIcon(path, styleClass)), 14, 14);
        icon.setMouseTransparent(true);
        return icon;
    }
}
