package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class EditorEditabilityTest {
    @Test
    void mainEditorIsLockedWhileBusy() {
        assertFalse(EditorEditability.mainEditor(true, true, true));
    }

    @Test
    void mainEditorNeedsAnEngineAndADocument() {
        assertTrue(EditorEditability.mainEditor(false, true, true));
        assertFalse(EditorEditability.mainEditor(false, false, true));
        assertFalse(EditorEditability.mainEditor(false, true, false));
    }

    @Test
    void generatedEditorsAreLockedWhileBusy() {
        assertFalse(EditorEditability.generatedEditor(true));
        assertTrue(EditorEditability.generatedEditor(false));
    }
}
