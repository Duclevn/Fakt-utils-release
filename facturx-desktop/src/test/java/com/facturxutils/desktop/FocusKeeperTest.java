package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import javafx.scene.layout.Region;
import javafx.scene.layout.VBox;
import org.junit.jupiter.api.Test;

class FocusKeeperTest {
    @Test
    void findsATaggedControlAnywhereInThePanel() {
        Region check = FocusKeeper.tag(new Region(), "peppol-check");
        VBox panel = new VBox(new VBox(new Region(), check));

        assertSame(check, FocusKeeper.find(panel, "peppol-check"));
        assertNull(FocusKeeper.find(panel, "peppol-party:BUYER"));
    }

    @Test
    void isWithinFollowsTheParentChain() {
        Region inner = new Region();
        VBox panel = new VBox(new VBox(inner));

        assertTrue(FocusKeeper.isWithin(inner, panel));
        assertTrue(FocusKeeper.isWithin(panel, panel));
        assertFalse(FocusKeeper.isWithin(new Region(), panel));
    }

    @Test
    void aTaggedOwnerInThePanelReplacesTheRememberedKey() {
        Region buyer = FocusKeeper.tag(new Region(), "peppol-party:BUYER");
        VBox panel = new VBox(buyer);

        assertEquals("peppol-party:BUYER", FocusKeeper.keyToKeep("peppol-check", buyer, panel));
    }

    @Test
    void focusParkedOnThePanelOrOnAnUntaggedNodeKeepsTheRememberedKey() {
        Region untagged = new Region();
        VBox panel = new VBox(untagged);

        assertEquals("peppol-check", FocusKeeper.keyToKeep("peppol-check", panel, panel));
        assertEquals("peppol-check", FocusKeeper.keyToKeep("peppol-check", untagged, panel));
        assertEquals("peppol-check", FocusKeeper.keyToKeep("peppol-check", null, panel));
    }

    @Test
    void aTaggedOwnerOutsideThePanelDoesNotReplaceTheKey() {
        Region elsewhere = FocusKeeper.tag(new Region(), "lookup-button");
        VBox panel = new VBox();

        assertEquals("peppol-check", FocusKeeper.keyToKeep("peppol-check", elsewhere, panel));
        assertNull(FocusKeeper.keyToKeep(null, elsewhere, panel));
    }

    @Test
    void aRemovedFocusOwnerStillCountsAsInThePanel() {
        // JavaFX leaves a removed focused node as the scene's focus owner, detached from any scene.
        Region removed = new Region();
        VBox panel = new VBox();

        assertFalse(FocusKeeper.focusLeftPanel(removed, panel));
        assertFalse(FocusKeeper.focusLeftPanel(null, panel));
    }

    @Test
    void focusThatLeftThePanelIsForgotten() {
        assertEquals(FocusKeeper.Step.FORGET, FocusKeeper.step(true, new Region()));
        assertEquals(FocusKeeper.Step.FORGET, FocusKeeper.step(true, null));
    }

    @Test
    void aDisabledOrMissingTargetParksFocusOnThePanel() {
        Region disabled = new Region();
        disabled.setDisable(true);

        assertEquals(FocusKeeper.Step.PARK_ON_PANEL, FocusKeeper.step(false, disabled));
        assertEquals(FocusKeeper.Step.PARK_ON_PANEL, FocusKeeper.step(false, null));
    }

    @Test
    void anEnabledTargetIsFocused() {
        assertEquals(FocusKeeper.Step.FOCUS_TARGET, FocusKeeper.step(false, new Region()));
    }

    @Test
    void aTargetInsideADisabledContainerParks() {
        Region target = new Region();
        VBox container = new VBox(target);
        container.setDisable(true);

        assertEquals(FocusKeeper.Step.PARK_ON_PANEL, FocusKeeper.step(false, target));
    }
}
