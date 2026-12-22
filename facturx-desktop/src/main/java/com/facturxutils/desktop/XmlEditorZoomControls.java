package com.facturxutils.desktop;

import java.util.prefs.Preferences;
import javafx.beans.property.DoubleProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import org.fxmisc.richtext.CodeArea;

/**
 * The XML editor's text-size stepper: minus, the current size, plus. It uses
 * plain minus and plus signs, because a magnifier beside an editor reads as
 * Find.
 */
final class XmlEditorZoomControls {
    static final double DEFAULT_ZOOM = 1.0;
    /** The editor's text is 12.6px at 100% zoom, on the application's 12px root size. */
    static final double BASE_SIZE_EM = 12.6 / 12.0;
    private static final String PREFERENCE_KEY = "xml-editor-zoom";
    private static final double MIN_ZOOM = 0.75;
    private static final double MAX_ZOOM = 2.0;
    static final double ZOOM_STEP = 0.1;

    private XmlEditorZoomControls() {
    }

    /** Starts with the text size the user last chose and remembers each later choice. */
    static void remember(DoubleProperty zoomProperty, Preferences preferences) {
        try {
            double stored = preferences.getDouble(PREFERENCE_KEY, DEFAULT_ZOOM);
            zoomProperty.set(Double.isFinite(stored) ? clamp(stored) : DEFAULT_ZOOM);
        } catch (SecurityException ignored) {
            // 100% is the default when preferences are unavailable.
        }
        zoomProperty.addListener((observable, previous, zoom) -> {
            try {
                preferences.putDouble(PREFERENCE_KEY, Math.round(clamp(zoom.doubleValue()) * 100) / 100.0);
            } catch (SecurityException ignored) {
                // The size still applies for this session.
            }
        });
    }

    static HBox create(CodeArea editor, DoubleProperty zoomProperty) {
        Button zoomOut = DesktopUi.iconButton(DesktopUi.MINUS_ICON, Messages.text("zoom.out.xml.editor.text"));
        Button zoomIn = DesktopUi.iconButton(DesktopUi.PLUS_ICON, Messages.text("zoom.in.xml.editor.text"));
        Label zoomStatus = new Label();

        zoomOut.setTooltip(new Tooltip(Messages.text("decrease.the.xml.editor.text.size")));
        zoomIn.setTooltip(new Tooltip(Messages.text("increase.the.xml.editor.text.size")));
        zoomStatus.setTooltip(new Tooltip(Messages.text("current.xml.editor.text.size")));
        zoomOut.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        zoomIn.getStyleClass().add(DesktopUi.QUIET_BUTTON);
        zoomStatus.getStyleClass().add("xml-zoom-status");

        zoomOut.setOnAction(event -> zoomProperty.set(clamp(zoomProperty.get() - ZOOM_STEP)));
        zoomIn.setOnAction(event -> zoomProperty.set(clamp(zoomProperty.get() + ZOOM_STEP)));
        zoomProperty.addListener((observable, oldValue, newValue) ->
            update(editor, zoomProperty, zoomOut, zoomIn, zoomStatus));
        update(editor, zoomProperty, zoomOut, zoomIn, zoomStatus);

        HBox controls = new HBox(2, zoomOut, zoomStatus, zoomIn);
        controls.setAlignment(Pos.CENTER_LEFT);
        return controls;
    }

    private static void update(
        CodeArea editor,
        DoubleProperty zoomProperty,
        Button zoomOut,
        Button zoomIn,
        Label zoomStatus
    ) {
        double requestedZoom = zoomProperty.get();
        double boundedZoom = clamp(requestedZoom);
        if (Double.compare(requestedZoom, boundedZoom) != 0) {
            zoomProperty.set(boundedZoom);
            return;
        }
        if (editor != null) {
            // em is relative to the application font size, so the editor zoom
            // multiplies the interface zoom instead of replacing it.
            editor.setStyle("-fx-font-size: " + boundedZoom * BASE_SIZE_EM + "em;");
        }
        String percentage = Math.round(boundedZoom * 100) + "%";
        zoomStatus.setText(percentage);
        zoomStatus.setAccessibleText(Messages.text("xml.editor.text.size.format", percentage));
        zoomOut.setDisable(boundedZoom <= MIN_ZOOM);
        zoomIn.setDisable(boundedZoom >= MAX_ZOOM);
    }

    private static double clamp(double zoom) {
        return Math.max(MIN_ZOOM, Math.min(MAX_ZOOM, zoom));
    }
}
