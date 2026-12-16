package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class LatestOnlyRefreshTest {
    private ScheduledExecutorService worker;
    private List<Runnable> uiQueue;
    private LatestOnlyRefresh<String> refresh;

    @BeforeEach
    void setUp() {
        worker = Executors.newSingleThreadScheduledExecutor();
        uiQueue = new ArrayList<>();
        // Collects deliveries so the test decides when the "UI thread" runs them.
        refresh = new LatestOnlyRefresh<>(worker, task -> {
            synchronized (uiQueue) {
                uiQueue.add(task);
            }
        });
    }

    @AfterEach
    void tearDown() {
        worker.shutdownNow();
    }

    private void drainUi() {
        List<Runnable> batch;
        synchronized (uiQueue) {
            batch = new ArrayList<>(uiQueue);
            uiQueue.clear();
        }
        batch.forEach(Runnable::run);
    }

    private void awaitWorker() throws InterruptedException {
        CountDownLatch idle = new CountDownLatch(1);
        worker.schedule(idle::countDown, 0, TimeUnit.MILLISECONDS);
        assertTrue(idle.await(5, TimeUnit.SECONDS));
    }

    @Test
    void deliversTheLatestResult() throws InterruptedException {
        List<String> applied = new ArrayList<>();
        refresh.schedule(0, () -> "first", applied::add);
        awaitWorker();
        drainUi();
        assertEquals(List.of("first"), applied);
    }

    @Test
    void dropsAResultThatWasSupersededWhileComputing() throws InterruptedException {
        List<String> applied = new ArrayList<>();
        refresh.schedule(0, () -> "old", applied::add);
        awaitWorker();
        // The text changed after "old" was computed but before it was delivered. The worker is held, so "new"
        // cannot be ready for the first delivery.
        CountDownLatch held = new CountDownLatch(1);
        worker.execute(() -> {
            try {
                held.await(5, TimeUnit.SECONDS);
            } catch (InterruptedException stopped) {
                Thread.currentThread().interrupt();
            }
        });
        refresh.schedule(0, () -> "new", applied::add);
        drainUi();
        assertEquals(List.of(), applied);
        held.countDown();
        awaitWorker();
        drainUi();
        assertEquals(List.of("new"), applied);
    }

    @Test
    void debouncedRequestsCollapseIntoTheLastOne() throws InterruptedException {
        List<String> computed = new ArrayList<>();
        refresh.schedule(60_000, () -> {
            computed.add("a");
            return "a";
        }, s -> { });
        refresh.schedule(0, () -> {
            computed.add("b");
            return "b";
        }, s -> { });
        awaitWorker();
        drainUi();
        assertEquals(List.of("b"), computed);
    }

    @Test
    void cancelDropsAResultThatIsAlreadyComputed() throws InterruptedException {
        List<String> applied = new ArrayList<>();
        refresh.schedule(0, () -> "x", applied::add);
        awaitWorker();
        refresh.cancel();
        drainUi();
        assertEquals(List.of(), applied);
    }

    @Test
    void scheduleAfterShutdownIsIgnored() {
        worker.shutdownNow();
        refresh.schedule(0, () -> "x", s -> { });
        refresh.cancel();
    }
}
