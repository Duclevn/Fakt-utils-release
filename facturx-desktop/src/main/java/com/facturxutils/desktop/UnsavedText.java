package com.facturxutils.desktop;

import java.util.function.IntSupplier;
import java.util.function.Supplier;

/**
 * Whether an editor's text differs from the text that was last saved or
 * loaded. The answer is asked several times per keystroke (the Save command,
 * the status pill, the tab title), and comparing two whole documents each time
 * made typing in a large invoice slow.
 *
 * <p>A different length already answers the question, so the editor's text is
 * only built and compared when the lengths match, and the answer is kept until
 * the next {@link #edited()} or {@link #setSaved}. Undoing back to the saved
 * text therefore still reads as saved.
 */
final class UnsavedText {
    private final IntSupplier currentLength;
    private final Supplier<String> currentText;
    private String saved = "";
    private Boolean differs;

    UnsavedText(IntSupplier currentLength, Supplier<String> currentText) {
        this.currentLength = currentLength;
        this.currentText = currentText;
    }

    /** The editor's text changed; the next {@link #differs()} looks again. */
    void edited() {
        differs = null;
    }

    void setSaved(String text) {
        saved = text == null ? "" : text;
        differs = null;
    }

    String saved() {
        return saved;
    }

    boolean differs() {
        if (differs == null) {
            differs = currentLength.getAsInt() != saved.length() || !currentText.get().equals(saved);
        }
        return differs;
    }
}
