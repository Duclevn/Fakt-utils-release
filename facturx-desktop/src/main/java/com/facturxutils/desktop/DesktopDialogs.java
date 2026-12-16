package com.facturxutils.desktop;

import static com.facturxutils.desktop.DesktopUi.ERROR_ICON;
import static com.facturxutils.desktop.DesktopUi.INFO_ICON;
import static com.facturxutils.desktop.DesktopUi.WARNING_ICON;
import static com.facturxutils.desktop.DesktopUi.zoomedIcon;
import static com.facturxutils.desktop.DesktopUi.zoomedSize;

import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.WeakHashMap;
import javafx.beans.binding.Bindings;
import javafx.beans.value.ChangeListener;
import javafx.beans.value.ObservableValue;
import javafx.geometry.Pos;
import javafx.scene.Node;
import javafx.scene.Scene;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import javafx.scene.control.DialogPane;
import javafx.scene.control.Label;
import javafx.scene.control.TextArea;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.scene.layout.VBox;
import javafx.stage.Window;

/**
 * Shared construction rules for the workbench dialogs: every dialog has the
 * main window as owner, a risky choice is never the Enter-default button, and
 * failures lead with a one-sentence cause and next step while the raw
 * exception text stays under an expandable "Technical details" section.
 *
 * <p>Every dialog built by {@link #alert} shares one template: a white pane with a 22px
 * status icon at the left, a bold header over the content, and a button bar on Bench. The
 * buttons have three roles. The safe or constructive choice is filled Steel Blue, a risky
 * choice (see {@link #riskyButton}) is an outlined button in the error colour, and Cancel
 * or Close is the plain outlined button.
 */
final class DesktopDialogs {
    private static final int SUMMARY_LIMIT = 200;
    private static final String DEFAULT_NEXT_STEP =
        "Review the technical details if you need them, then try again.";
    private static final String INTERNAL_ERROR_SUMMARY =
        "Fakt-utils ran into an internal error and could not finish.";

    /** The risky buttons built by {@link #riskyButton}; the template gives them their own look. */
    private static final Set<ButtonType> RISKY =
        Collections.synchronizedSet(Collections.newSetFromMap(new WeakHashMap<>()));
    private static final String BODY_KEY = "peppol-utils.dialog.body";
    private static final String OUTER_KEY = "peppol-utils.dialog.outer";

    private DesktopDialogs() {
    }

    /** Failure text split into what a user needs first and what a developer needs second. */
    record ErrorText(String summary, String nextStep, String technical) {
    }

    /** A button that overwrites, discards or cancels running work; it is never the Enter-default. */
    static ButtonType riskyButton(String text) {
        ButtonType risky = new ButtonType(text, ButtonBar.ButtonData.OTHER);
        RISKY.add(risky);
        return risky;
    }

    /** Whether the button was built by {@link #riskyButton}. */
    static boolean isRisky(ButtonType button) {
        return RISKY.contains(button);
    }

    static ButtonType cancelButton(String text) {
        return new ButtonType(text, ButtonBar.ButtonData.CANCEL_CLOSE);
    }

    /** The safe Enter-default among the given buttons: the first cancel button, or none. */
    static ButtonType safeDefault(List<ButtonType> buttons) {
        return buttons.stream()
            .filter(button -> button.getButtonData().isCancelButton())
            .findFirst()
            .orElse(null);
    }

    /**
     * Whether a button of this type would be the Enter-default if left alone;
     * used to assert that risky choices are built with {@link #riskyButton}.
     */
    static boolean isDefaultByType(ButtonType button) {
        return button.getButtonData().isDefaultButton();
    }

    static Alert alert(
        Window owner,
        Alert.AlertType type,
        String title,
        String header,
        String content,
        ButtonType... buttons
    ) {
        Alert alert = new Alert(type, "", buttons);
        DialogPane pane = alert.getDialogPane();
        pane.getStyleClass().add("app-dialog");
        if (owner != null) {
            alert.initOwner(owner);
            if (owner.getScene() != null) {
                // Follow platform palette changes even while a modal dialog is already open.
                Bindings.bindContent(pane.getStylesheets(), owner.getScene().getStylesheets());
                if (owner.getScene().getRoot() != null) {
                    pane.setStyle(owner.getScene().getRoot().getStyle());
                }
            }
        }
        installFocusRing(pane);
        alert.setTitle(title);
        // No Modena header panel and no stock graphic: the header is the first line of the content.
        alert.setHeaderText(null);
        boolean risky = false;
        for (ButtonType button : buttons) {
            risky |= isRisky(button);
        }
        String icon = switch (type) {
            case ERROR -> ERROR_ICON;
            case WARNING -> WARNING_ICON;
            case NONE -> null;
            default -> risky ? WARNING_ICON : INFO_ICON;
        };
        // The icon is laid out with the text, not as the DialogPane graphic: it sits in a row with the
        // header, centred on it, and the content below starts under the header's first letter.
        alert.setGraphic(null);
        StackPane glyph = null;
        if (icon != null) {
            String tone = icon.equals(ERROR_ICON) ? "error" : icon.equals(WARNING_ICON) ? "warning" : "info";
            glyph = zoomedSize(
                new StackPane(zoomedIcon(icon, 22.0 / 24.0, "app-dialog-icon-" + tone)), 22, 22);
            glyph.setAlignment(Pos.CENTER);
        }
        VBox details = new VBox(8);
        details.setMinWidth(0);
        HBox.setHgrow(details, Priority.ALWAYS);
        if (content != null && !content.isBlank()) {
            details.getChildren().add(paragraph(content));
        }
        VBox body = new VBox(8);
        body.getStyleClass().add("app-dialog-body");
        // 450px at 100%: long text wraps at a steady width instead of widening the dialog.
        body.prefWidthProperty().bind(DesktopUi.interfaceZoom().multiply(450));
        if (header != null && !header.isBlank()) {
            Label headerLabel = new Label(header);
            headerLabel.setWrapText(true);
            headerLabel.setMinWidth(0);
            headerLabel.setMinHeight(Region.USE_PREF_SIZE);
            headerLabel.setMaxWidth(Double.MAX_VALUE);
            headerLabel.getStyleClass().add("app-dialog-header");
            HBox.setHgrow(headerLabel, Priority.ALWAYS);
            HBox headerRow = glyph == null ? new HBox(headerLabel) : new HBox(12, glyph, headerLabel);
            headerRow.setAlignment(Pos.CENTER_LEFT);
            body.getChildren().add(headerRow);
            // The content keeps the header's indent: an empty column as wide as the icon.
            HBox detailsRow = glyph == null ? new HBox(details) : new HBox(12, zoomedSize(new Region(), 22, 0), details);
            detailsRow.visibleProperty().bind(Bindings.isNotEmpty(details.getChildren()));
            detailsRow.managedProperty().bind(detailsRow.visibleProperty());
            body.getChildren().add(detailsRow);
        } else {
            HBox row = glyph == null ? new HBox(details) : new HBox(12, glyph, details);
            row.setAlignment(Pos.TOP_LEFT);
            body.getChildren().add(row);
        }
        pane.getProperties().put(BODY_KEY, details);
        pane.getProperties().put(OUTER_KEY, body);
        pane.setContent(body);
        styleButtons(alert);
        return alert;
    }

    /** The keyboard focus ring, the same as in the main window, once the dialog has its scene. */
    private static void installFocusRing(DialogPane pane) {
        if (pane.getScene() != null) {
            FocusRing.install(pane.getScene());
            WheelGlide.install(pane.getScene());
            return;
        }
        pane.sceneProperty().addListener(new ChangeListener<Scene>() {
            @Override
            public void changed(ObservableValue<? extends Scene> observable, Scene was, Scene now) {
                if (now != null) {
                    pane.sceneProperty().removeListener(this);
                    FocusRing.install(now);
                    WheelGlide.install(now);
                }
            }
        });
    }

    /** A content paragraph under the header, in the template's content style. */
    static Label paragraph(String text) {
        Label label = new Label(text);
        label.setWrapText(true);
        label.setMaxWidth(Double.MAX_VALUE);
        // A wrapped label may otherwise be laid out one line short at 125 % or 150 % (a Full HD laptop),
        // where the font's fractional widths wrap the text one word earlier than measured: the last
        // line then ends in an ellipsis. Its minimum height is its preferred height for the given width.
        label.setMinHeight(Region.USE_PREF_SIZE);
        label.getStyleClass().add("app-dialog-content");
        return label;
    }

    /**
     * Replaces what stands under the header of a dialog from {@link #alert}: a custom node in
     * place of the content text. The header and the template stay.
     */
    static void setBody(Alert alert, Node content) {
        DialogPane pane = alert.getDialogPane();
        if (pane.getProperties().get(BODY_KEY) instanceof VBox body) {
            if (content instanceof Region region && region.getPrefWidth() > 0
                && pane.getProperties().get(OUTER_KEY) instanceof VBox outer) {
                // A custom body keeps the width it asks for.
                outer.prefWidthProperty().unbind();
                outer.setPrefWidth(Region.USE_COMPUTED_SIZE);
            }
            body.getChildren().removeIf(child -> child.getStyleClass().contains("app-dialog-content"));
            body.getChildren().add(content);
        } else {
            pane.setContent(content);
        }
    }

    /** "Closing Fakt-utils" becomes "Save changes before closing Fakt-utils?". */
    static String unsavedChangesTitle(String action) {
        String text = action == null ? "" : action.strip();
        if (text.isEmpty()) {
            return "Save changes first?";
        }
        return "Save changes before " + Character.toLowerCase(text.charAt(0)) + text.substring(1) + "?";
    }

    /**
     * One short sentence naming the unsaved documents, and that discarding them cannot be undone.
     * With several documents it adds that Save writes one document at a time.
     */
    static String unsavedChangesBody(List<String> documents) {
        if (documents.isEmpty()) {
            return "Discarding unsaved changes cannot be undone.";
        }
        String names;
        if (documents.size() == 1) {
            names = documents.getFirst();
        } else {
            names = String.join(", ", documents.subList(0, documents.size() - 1))
                + " and " + documents.getLast();
        }
        String subject = Character.toUpperCase(names.charAt(0)) + names.substring(1);
        String body = subject + (documents.size() == 1 ? " has" : " have")
            + " unsaved changes. Discarding them cannot be undone.";
        if (documents.size() > 1) {
            body += " Saving covers one document at a time: save one now, then repeat this action for the rest.";
        }
        return body;
    }

    /** Gives each button its role: constructive is filled, risky is outlined in red, Cancel and Close stay plain. */
    static void styleButtons(Alert alert) {
        DialogPane pane = alert.getDialogPane();
        for (ButtonType type : alert.getButtonTypes()) {
            if (!(pane.lookupButton(type) instanceof Button button)) {
                continue;
            }
            String role = isRisky(type) ? "dialog-risky-action"
                : type.getButtonData().isCancelButton() ? null : "primary-action";
            if (role != null && !button.getStyleClass().contains(role)) {
                button.getStyleClass().add(role);
            }
        }
    }

    /**
     * Makes Cancel / Keep working the Enter-default and removes the default
     * flag from every other button, including an OK_DONE one added by the
     * dialog itself. Call after the final button set is known.
     */
    static void useSafeDefault(Alert alert) {
        ButtonType safe = safeDefault(alert.getButtonTypes());
        DialogPane pane = alert.getDialogPane();
        for (ButtonType type : alert.getButtonTypes()) {
            if (pane.lookupButton(type) instanceof Button button) {
                button.setDefaultButton(type.equals(safe));
            }
        }
    }

    static void expandableTechnicalDetails(Alert alert, String technical) {
        if (technical == null || technical.isBlank()) {
            return;
        }
        TextArea details = new TextArea(technical);
        details.setEditable(false);
        details.setWrapText(true);
        details.setPrefRowCount(10);
        details.setMaxWidth(Double.MAX_VALUE);
        details.setMaxHeight(Double.MAX_VALUE);
        details.getStyleClass().add("validation-dialog-details");
        DialogPane pane = alert.getDialogPane();
        pane.setExpandableContent(details);
        pane.setExpanded(false);
        alert.setResizable(true);
        // 520px at 100% zoom; em so it follows the interface zoom (see peppol-utils.css).
        pane.getStyleClass().add("expandable-error-dialog");
    }

    static ErrorText describe(String title, Throwable failure) {
        StringBuilder technical = new StringBuilder();
        Throwable current = failure;
        int depth = 0;
        while (current != null && depth++ < 6) {
            if (technical.length() > 0) {
                technical.append(System.lineSeparator()).append("Caused by: ");
            }
            technical.append(current.getClass().getName());
            String message = current.getMessage();
            if (message != null && !message.isBlank()) {
                technical.append(": ").append(message);
            }
            current = current.getCause() == current ? null : current.getCause();
        }
        String summary = isInternalError(failure)
            ? INTERNAL_ERROR_SUMMARY
            : summaryOf(failure == null ? null : failure.getMessage());
        return new ErrorText(summary, nextStepFor(title), technical.toString());
    }

    /**
     * A programming fault, whose message names Java classes rather than
     * anything the user can act on. Operational failures, including worker
     * errors rebuilt as IllegalStateException, keep their own message.
     */
    static boolean isInternalError(Throwable failure) {
        return failure instanceof NullPointerException
            || failure instanceof ClassCastException
            || failure instanceof IndexOutOfBoundsException
            || failure instanceof ArithmeticException
            || failure instanceof UnsupportedOperationException;
    }

    static ErrorText describe(String title, String message) {
        return new ErrorText(summaryOf(message), nextStepFor(title), message == null ? "" : message);
    }

    /** First sentence or line of the raw message, bounded; never blank. */
    static String summaryOf(String message) {
        if (message == null || message.isBlank()) {
            return "The operation did not complete.";
        }
        String text = message.strip();
        int newline = text.indexOf('\n');
        if (newline >= 0) {
            text = text.substring(0, newline).strip();
        }
        int sentenceEnd = text.indexOf(". ");
        if (sentenceEnd > 0) {
            text = text.substring(0, sentenceEnd + 1);
        }
        if (text.length() > SUMMARY_LIMIT) {
            text = text.substring(0, SUMMARY_LIMIT - 1).stripTrailing() + "…";
        }
        return text;
    }

    static String nextStepFor(String title) {
        String normalized = title == null ? "" : title.toLowerCase(java.util.Locale.ROOT);
        if (normalized.contains("open")) {
            return "Check that the file is a readable Factur-X PDF or CII/UBL XML invoice, then open it again.";
        }
        if (normalized.contains("save") || normalized.contains("repair")) {
            return "Check that the target folder is writable and the file is not open in another program, "
                + "then save again or choose another location.";
        }
        if (normalized.contains("validation") || normalized.contains("validate")) {
            return "Try validating again. If it keeps failing, the technical details explain why.";
        }
        if (normalized.contains("visualize")) {
            return "Try again. If it keeps failing, keep working in the XML tab or review the Validation "
                + "results, and report the technical details.";
        }
        if (normalized.contains("link")) {
            return "Open the address from your browser instead.";
        }
        return DEFAULT_NEXT_STEP;
    }
}
