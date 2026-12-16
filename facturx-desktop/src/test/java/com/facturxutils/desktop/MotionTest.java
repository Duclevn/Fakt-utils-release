package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;
import javafx.scene.layout.Region;
import javafx.scene.layout.StackPane;
import javafx.util.Duration;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

class MotionTest {
    private long now = 1;

    @BeforeAll
    static void toolkit() throws Exception {
        FxToolkit.require();
    }

    @Test
    void anEntranceEndsInPlaceAndCanBeCutShort() throws Exception {
        Region panel = new Region();
        onFx(() -> {
            Motion.enter(panel, 12, 8);
            assertEquals(Motion.reduced() ? 1 : 0, panel.getOpacity());
            assertEquals(Motion.reduced() ? 0 : 12, panel.getTranslateX());
            Motion.finish(panel);
            assertInPlace(panel);
            Motion.enter(panel, 0, -4);
            Motion.enter(panel, 0, -4);
            return null;
        });
        boolean[] moving = {true};
        for (int wait = 0; wait < 100 && moving[0]; wait++) {
            Thread.sleep(20);
            onFx(() -> {
                moving[0] = !panel.getProperties().isEmpty();
                return null;
            });
        }
        onFx(() -> {
            assertInPlace(panel);
            return null;
        });
    }

    @Test
    void shortWorkNeverShowsTheScrimButItCoversTheWindowAtOnce() throws Exception {
        onFx(() -> {
            Region cancel = new Region();
            StackPane overlay = new StackPane(cancel);
            BusyScrim scrim = new BusyScrim(overlay, () -> now);
            assertFalse(overlay.isVisible());
            scrim.show();
            assertTrue(overlay.isVisible() && overlay.isManaged());
            assertEquals(0, overlay.getOpacity());
            assertFalse(overlay.isMouseTransparent());
            assertTrue(cancel.isMouseTransparent(), "nobody can mean to click a button that is not to be seen yet");
            scrim.hide();
            assertFalse(overlay.isVisible() || overlay.isManaged());
            return null;
        });
    }

    @Test
    void workThatFollowsAtOnceKeepsTheScrimAsItWas() throws Exception {
        onFx(() -> {
            Region cancel = new Region();
            StackPane overlay = new StackPane(cancel);
            BusyScrim scrim = new BusyScrim(overlay, () -> now);
            scrim.show();
            overlay.setOpacity(1);
            scrim.hide();
            scrim.continuing(scrim::show);
            assertEquals(1, overlay.getOpacity(), "the rendering after an open goes on with the same scrim");
            assertFalse(cancel.isMouseTransparent());
            scrim.hide();
            pass(20);
            scrim.show();
            assertEquals(0, overlay.getOpacity(), "another command waits again, however soon it comes");
            scrim.hide();
            return null;
        });
        assertEquals(BusyScrim.DELAY, BusyScrim.remainingDelay(0));
        assertEquals(Duration.millis(50), BusyScrim.remainingDelay(100_000_000));
        assertEquals(Duration.ZERO, BusyScrim.remainingDelay(400_000_000));
    }

    private void pass(int millis) {
        now += millis * 1_000_000L;
    }

    private static void assertInPlace(Region node) {
        assertFalse(node.isCache(), "a picture kept after the entrance would cost memory");
        assertEquals(1, node.getOpacity());
        assertEquals(0, node.getTranslateX());
        assertEquals(0, node.getTranslateY());
        assertFalse(node.getProperties().containsKey("peppol-utils.motion"));
    }

    private static void onFx(Callable<Void> work) throws Exception {
        FutureTask<Void> task = new FutureTask<>(work);
        Platform.runLater(task);
        task.get(30, TimeUnit.SECONDS);
    }
}
