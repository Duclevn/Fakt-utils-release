package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;

import com.facturxutils.desktop.FacturxDesktopApp.InvalidSaveChoice;

class SaveRestartTest {
    private final ArrayDeque<Runnable> pending = new ArrayDeque<>();
    private final List<String> events = new ArrayList<>();
    private final Consumer<String> success = FacturxDesktopApp.afterSuccessfulSave("fr",
        pending::add, events::add, events::add);

    @Test
    void successfulWritesScheduleFreshCloseChecksAfterApplyingEachSave() {
        success.accept("source");
        assertEquals(List.of("source"), events);
        pending.remove().run();
        FacturxDesktopApp.handleInvalidSave(InvalidSaveChoice.SAVE_ANYWAY, () -> fail(),
            () -> success.accept("output"));
        pending.remove().run();
        assertEquals(List.of("source", "fr", "output", "fr"), events);
        assertTrue(pending.isEmpty());
    }

    @Test
    void cancelAndReviewDoNotWriteOrRestart() {
        for (var choice : List.of(InvalidSaveChoice.CANCEL, InvalidSaveChoice.REVIEW)) {
            FacturxDesktopApp.handleInvalidSave(choice, () -> events.add("review"), () -> success.accept("saved"));
        }
        assertEquals(List.of("review"), events);
        assertTrue(pending.isEmpty());
    }

    @Test
    void failureAndOrdinarySaveNeverScheduleRestart() {
        Consumer<String> failed = FacturxDesktopApp.afterSuccessfulSave("fr", pending::add, events::add,
            saved -> { throw new IllegalStateException(); });
        assertThrows(IllegalStateException.class, () -> failed.accept("source"));
        FacturxDesktopApp.<String>afterSuccessfulSave(null, pending::add, events::add, events::add).accept("saved");
        assertEquals(List.of("saved"), events);
        assertTrue(pending.isEmpty());
    }
}
