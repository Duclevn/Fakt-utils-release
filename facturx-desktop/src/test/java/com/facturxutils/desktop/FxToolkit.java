package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.awt.GraphicsEnvironment;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import javafx.application.Platform;

/**
 * Starts JavaFX once for the tests, with the software pipeline. Only a machine without a display skips a JavaFX
 * test; any other failure to start (a missing native library, a broken class) fails it with its cause.
 */
final class FxToolkit {

    private FxToolkit() {
    }

    /** True once JavaFX runs; false only when this machine has no display for it. */
    static synchronized boolean start() throws InterruptedException {
        if (GraphicsEnvironment.isHeadless()) {
            return false;
        }
        System.setProperty("prism.order", "sw");
        CountDownLatch started = new CountDownLatch(1);
        try {
            Platform.startup(started::countDown);
        } catch (IllegalStateException alreadyRunning) {
            return true;
        } catch (UnsupportedOperationException noDisplay) {
            return false;
        }
        if (!started.await(20, TimeUnit.SECONDS)) {
            throw new IllegalStateException("JavaFX did not start within 20 seconds");
        }
        return true;
    }

    /** Skips the calling test on a machine without a display; starts JavaFX otherwise. */
    static void require() throws InterruptedException {
        assumeTrue(start(), "no display for JavaFX on this machine");
    }
}
