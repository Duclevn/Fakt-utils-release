package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.prefs.Preferences;
import javafx.beans.property.DoubleProperty;
import javafx.beans.property.SimpleDoubleProperty;
import org.junit.jupiter.api.Test;

class XmlEditorZoomControlsTest {
    @Test
    void editorTextAt100PercentUsesNinetyPercentOfThePreviousBase() {
        assertEquals(14 * 0.9, 12 * XmlEditorZoomControls.BASE_SIZE_EM * XmlEditorZoomControls.DEFAULT_ZOOM, 0.001);
    }

    @Test
    void theChosenTextSizeComesBackAndABrokenOneDoesNot() throws Exception {
        Preferences preferences = Preferences.userRoot().node("peppol-utils-test-" + System.nanoTime());
        try {
            assertEquals(1.0, started(preferences).get());

            DoubleProperty chosen = started(preferences);
            chosen.set(chosen.get() + XmlEditorZoomControls.ZOOM_STEP);
            chosen.set(chosen.get() + XmlEditorZoomControls.ZOOM_STEP);
            assertEquals(1.2, started(preferences).get());

            preferences.put("xml-editor-zoom", "NaN");
            assertEquals(1.0, started(preferences).get());
            preferences.put("xml-editor-zoom", "40");
            assertEquals(2.0, started(preferences).get());
        } finally {
            preferences.removeNode();
        }
    }

    private static DoubleProperty started(Preferences preferences) {
        DoubleProperty zoom = new SimpleDoubleProperty(XmlEditorZoomControls.DEFAULT_ZOOM);
        XmlEditorZoomControls.remember(zoom, preferences);
        return zoom;
    }
}
