package com.facturxutils.desktop;

/**
 * When the XML editors accept typing. Every editor is read-only while a
 * background operation runs, so that what the operation reads or writes cannot
 * differ from what the user sees afterwards.
 */
final class EditorEditability {
    private EditorEditability() {
    }

    /** The invoice's own XML editor. */
    static boolean mainEditor(boolean busy, boolean engineReady, boolean hasDocument) {
        return !busy && engineReady && hasDocument;
    }

    /** An editor of a generated or converted document tab. */
    static boolean generatedEditor(boolean busy) {
        return !busy;
    }
}
