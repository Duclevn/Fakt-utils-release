package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.facturxutils.desktop.PaletteSearch.Command;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.event.Event;
import javafx.scene.Scene;
import javafx.scene.control.Button;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.layout.StackPane;
import org.junit.jupiter.api.Test;

class CommandPaletteTest {
    @Test
    void theKeyboardChoosesRunsAndClosesAndTheFocusGoesBack() throws Exception {
        FxToolkit.require();
        FutureTask<Void> verify = new FutureTask<>(() -> {
            List<String> ran = new ArrayList<>();
            List<String> behind = new ArrayList<>();
            Button before = new Button("Before");
            Button fallback = new Button("Fallback");
            CommandPalette palette = new CommandPalette(new PaletteSearch(List.of(
                new Command("a", "Alpha", "", () -> "F5", () -> null, () -> ran.add("Alpha")),
                new Command("b", "Beta", "", () -> "", () -> null, () -> ran.add("Beta")),
                new Command("g", "Gamma", "", () -> "", () -> "Open an invoice first", () -> ran.add("Gamma"))),
                List::of, (list, code) -> { }, text -> { }), () -> fallback);
            StackPane root = new StackPane(before, fallback, palette.node());
            root.addEventHandler(KeyEvent.KEY_PRESSED, event -> behind.add(event.getCode().getName()));
            Scene scene = new Scene(root, 800, 600);
            FocusRing.install(scene);
            before.requestFocus();

            palette.toggle();
            assertTrue(palette.isOpen());
            assertSame(palette.field(), scene.getFocusOwner());
            assertEquals(3, palette.list().getItems().size());
            assertEquals("Alpha, F5", palette.field().getAccessibleHelp());

            // The arrows move through the rows, around the ends, while the field keeps the focus.
            press(palette, KeyCode.UP);
            assertEquals("Gamma", palette.list().getSelectionModel().getSelectedItem().title());
            assertSame(palette.field(), scene.getFocusOwner());
            press(palette, KeyCode.ENTER);
            assertTrue(palette.isOpen(), "a command that cannot run keeps its reason in view");
            press(palette, KeyCode.DOWN);
            press(palette, KeyCode.DOWN);
            press(palette, KeyCode.ENTER);
            assertFalse(root.getPseudoClassStates().contains(FocusRing.KEYBOARD_MODALITY));
            assertEquals(List.of("Beta"), ran);
            assertFalse(palette.isOpen());
            assertSame(before, scene.getFocusOwner());

            // It opens empty again, and no key reaches the window behind it.
            palette.toggle();
            palette.field().setText("alp");
            assertEquals(1, palette.list().getItems().size());
            press(palette, KeyCode.F5);
            press(palette, KeyCode.TAB);
            assertSame(palette.list(), scene.getFocusOwner());
            assertTrue(root.getPseudoClassStates().contains(FocusRing.KEYBOARD_MODALITY));
            Event.fireEvent(palette.list(), key(KeyCode.TAB));
            assertSame(palette.field(), scene.getFocusOwner());
            press(palette, KeyCode.ESCAPE);
            assertFalse(palette.isOpen());
            assertSame(before, scene.getFocusOwner());
            assertEquals(List.of(), behind);
            palette.toggle();
            assertEquals("", palette.field().getText());
            press(palette, KeyCode.DOWN);
            assertTrue(root.getPseudoClassStates().contains(FocusRing.KEYBOARD_MODALITY));
            palette.list().requestFocus(); // A later, application-initiated focus move.
            assertFalse(root.getPseudoClassStates().contains(FocusRing.KEYBOARD_MODALITY));

            // The control that had the focus is gone.
            root.getChildren().remove(before);
            palette.toggle();
            assertSame(fallback, scene.getFocusOwner());
            return null;
        });
        Platform.runLater(verify);
        verify.get(20, TimeUnit.SECONDS);
    }

    private static void press(CommandPalette palette, KeyCode code) {
        Event.fireEvent(palette.field(), key(code));
    }

    private static KeyEvent key(KeyCode code) {
        return new KeyEvent(KeyEvent.KEY_PRESSED, "", "", code, false, false, false, false);
    }
}
