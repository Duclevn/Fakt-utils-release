package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class UnsavedTextTest {
    private String text = "";
    private int textReads;
    private final UnsavedText unsaved = new UnsavedText(() -> text.length(), () -> {
        textReads++;
        return text;
    });

    @Test
    void textEqualToTheSavedTextIsSaved() {
        text = "<Invoice/>";
        unsaved.setSaved("<Invoice/>");

        assertFalse(unsaved.differs());
    }

    @Test
    void aDifferentLengthIsUnsavedWithoutReadingTheText() {
        unsaved.setSaved("<Invoice/>");
        text = "<Invoice/> ";
        unsaved.edited();

        assertTrue(unsaved.differs());
        assertEquals(0, textReads);
    }

    @Test
    void sameLengthButDifferentTextIsUnsaved() {
        unsaved.setSaved("<Invoice/>");
        text = "<Involce/>";
        unsaved.edited();

        assertTrue(unsaved.differs());
    }

    @Test
    void theAnswerIsKeptUntilTheNextEdit() {
        text = "<Invoice/>";
        unsaved.setSaved("<Invoice/>");

        unsaved.differs();
        unsaved.differs();
        unsaved.differs();

        assertEquals(1, textReads);
    }

    @Test
    void undoingBackToTheSavedTextReadsAsSavedAgain() {
        unsaved.setSaved("<Invoice/>");
        text = "<Invoice/>x";
        unsaved.edited();
        assertTrue(unsaved.differs());

        text = "<Invoice/>";
        unsaved.edited();

        assertFalse(unsaved.differs());
    }

    @Test
    void savingTheCurrentTextClearsTheUnsavedState() {
        unsaved.setSaved("<Invoice/>");
        text = "<Invoice>1</Invoice>";
        unsaved.edited();
        assertTrue(unsaved.differs());

        unsaved.setSaved(text);

        assertFalse(unsaved.differs());
        assertEquals("<Invoice>1</Invoice>", unsaved.saved());
    }

    @Test
    void aNullSavedTextIsEmpty() {
        unsaved.setSaved(null);

        assertFalse(unsaved.differs());
    }
}
