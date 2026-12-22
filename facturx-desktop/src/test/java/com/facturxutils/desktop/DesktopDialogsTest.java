package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import javafx.scene.control.ButtonBar;
import javafx.scene.control.ButtonType;
import org.junit.jupiter.api.Test;

class DesktopDialogsTest {
    @Test
    void riskyButtonsAreNeverTheEnterDefault() {
        ButtonType overwrite = DesktopDialogs.riskyButton("Save changes");
        ButtonType discard = DesktopDialogs.riskyButton("Discard");

        assertFalse(DesktopDialogs.isDefaultByType(overwrite));
        assertFalse(DesktopDialogs.isDefaultByType(discard));
        assertEquals(ButtonBar.ButtonData.OTHER, overwrite.getButtonData());
    }

    @Test
    void cancelIsTheSafeDefaultWhenOfferedAlongsideRiskyChoices() {
        ButtonType overwrite = DesktopDialogs.riskyButton("Save changes");
        ButtonType copy = new ButtonType("Save a copy", ButtonBar.ButtonData.OTHER);
        ButtonType cancel = DesktopDialogs.cancelButton("Cancel");

        assertSame(cancel, DesktopDialogs.safeDefault(List.of(overwrite, copy, cancel)));
    }

    @Test
    void onlyButtonsBuiltAsRiskyAreRisky() {
        ButtonType discard = DesktopDialogs.riskyButton("Discard");

        assertTrue(DesktopDialogs.isRisky(discard));
        assertFalse(DesktopDialogs.isRisky(DesktopDialogs.cancelButton("Cancel")));
        assertFalse(DesktopDialogs.isRisky(new ButtonType("Save a copy", ButtonBar.ButtonData.OTHER)));
    }

    @Test
    void theUnsavedChangesTitleAsksAboutTheAction() {
        assertEquals("Save changes before closing Fakt-utils?",
            Messages.text("closing.format", "Fakt-utils"));
        assertEquals("Save changes before opening another invoice?",
            Messages.text("opening.another.invoice"));
    }

    @Test
    void theUnsavedChangesBodyNamesTheDocumentsAndSaysDiscardingIsFinal() {
        String one = DesktopDialogs.unsavedChangesBody(List.of("the current invoice XML"));
        assertEquals("The current invoice XML has unsaved changes. Discarding them cannot be undone.", one);

        String two = DesktopDialogs.unsavedChangesBody(List.of("the current invoice XML", "Converted CII"));
        assertTrue(two.startsWith("The current invoice XML and Converted CII have unsaved changes."), two);
        assertTrue(two.contains("Discarding them cannot be undone."), two);
        assertTrue(two.contains("one document at a time"), two);
    }

    @Test
    void keepWorkingCountsAsTheCancelChoice() {
        ButtonType exit = DesktopDialogs.riskyButton("Exit and cancel");
        ButtonType keep = DesktopDialogs.cancelButton("Keep working");

        assertSame(keep, DesktopDialogs.safeDefault(List.of(exit, keep)));
    }

    @Test
    void noSafeDefaultWithoutACancelButton() {
        assertNull(DesktopDialogs.safeDefault(List.of(DesktopDialogs.riskyButton("Discard"))));
    }

    @Test
    void summaryLeadsWithTheFirstSentenceOfTheRawMessage() {
        String summary = DesktopDialogs.summaryOf(
            "The invoice XML is not well-formed. Line 4, column 9: unexpected end tag.\nat com.example.Foo");

        assertEquals("The invoice XML is not well-formed.", summary);
    }

    @Test
    void summaryIsBoundedAndNeverBlank() {
        assertTrue(DesktopDialogs.summaryOf("x".repeat(500)).length() <= 200);
        assertEquals("The operation did not complete.", DesktopDialogs.summaryOf("  "));
        assertEquals("The operation did not complete.", DesktopDialogs.summaryOf(null));
    }

    @Test
    void technicalDetailsKeepTheRawMessageAndTheCauseChain() {
        Exception failure = new IllegalStateException("Outer failure.", new java.io.IOException("disk is full"));

        DesktopDialogs.ErrorText text = DesktopDialogs.describe("save.failed", failure);

        assertEquals("Outer failure.", text.summary());
        assertTrue(text.technical().contains("java.lang.IllegalStateException: Outer failure."), text.technical());
        assertTrue(text.technical().contains(Messages.text("cause", "java.io.IOException: disk is full")), text.technical());
        assertTrue(text.nextStep().contains(Messages.text("check.that.the.target.folder.is.writable")), text.nextStep());
    }

    @Test
    void anInternalErrorLeadsWithPlainLanguageAndKeepsTheExceptionInTheDetails() {
        Exception failure = new NullPointerException(
            "Cannot invoke \"javafx.scene.image.ImageView.setImage(javafx.scene.image.Image)\" because \"<parameter2>\" is null");

        DesktopDialogs.ErrorText text = DesktopDialogs.describe("visualize.failed", failure);

        assertFalse(text.summary().contains("javafx"), text.summary());
        assertTrue(text.summary().contains(Messages.text("fakt.utils.ran.into.an.internal.error")), text.summary());
        assertTrue(text.technical().contains("java.lang.NullPointerException: Cannot invoke"), text.technical());
        assertTrue(text.nextStep().contains(Messages.text("try.again.if.it.keeps.failing.keep")), text.nextStep());
    }

    @Test
    void workerFailuresRebuiltAsIllegalStateKeepTheirOwnMessage() {
        DesktopDialogs.ErrorText text = DesktopDialogs.describe("visualize.failed",
            new IllegalStateException("The invoice could not be rendered: missing seller name."));

        assertEquals("The invoice could not be rendered: missing seller name.", text.summary());
    }

    @Test
    void nextStepFollowsTheFailedOperation() {
        assertTrue(DesktopDialogs.nextStepFor("open.failed").contains(Messages.text("check.that.the.file.is.a.readable")));
        assertTrue(DesktopDialogs.nextStepFor("validation.failed").contains(Messages.text("try.validating.again.if.it.keeps.failing")));
        assertFalse(DesktopDialogs.nextStepFor("Something else").isBlank());
        assertFalse(DesktopDialogs.nextStepFor(null).isBlank());
    }
}
