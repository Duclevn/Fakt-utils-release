package com.facturxutils.desktop;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import javafx.util.Duration;
import org.junit.jupiter.api.Test;

class IdleHeapReleaseTest {
    private final List<Runnable> submitted = new ArrayList<>();
    private final List<Duration> waits = new ArrayList<>();
    private boolean busy;
    private boolean foreground;
    private long now = 5_000_000_000L;

    @Test
    void aJvmIsNotTheNativeImage() {
        assertFalse(IdleHeapRelease.inNativeImage());
    }

    @Test
    void aDisabledReleaseNeverSchedulesAnything() {
        IdleHeapRelease release = release(false, submitted::add);

        release.workFinished();
        release.windowChanged();
        release.collectIfIdle();

        assertFalse(release.enabled());
        assertEquals(List.of(), waits);
        assertEquals(List.of(), submitted);
    }

    @Test
    void aWindowInTheBackgroundIsCollectedSoonAfterTheWork() {
        IdleHeapRelease release = release(true, submitted::add);
        release.workFinished();
        assertEquals(List.of(IdleHeapRelease.BACKGROUND_QUIET), waits);

        busy = true;
        pass(2);
        release.collectIfIdle();
        assertEquals(0, submitted.size(), "never while the window is busy");

        busy = false;
        release.collectIfIdle();
        assertEquals(1, submitted.size());
        release.collectIfIdle();
        release.windowChanged();
        assertEquals(1, submitted.size(), "once for each burst of work");
    }

    @Test
    void aWindowInUseWaitsUntilTheUserPauses() {
        foreground = true;
        IdleHeapRelease release = release(true, submitted::add);
        release.workFinished();
        assertEquals(List.of(IdleHeapRelease.FOREGROUND_QUIET), waits);

        pass(20);
        release.userActive();
        pass(10);
        release.collectIfIdle();
        assertEquals(0, submitted.size(), "the user scrolled ten seconds ago");
        assertEquals(Duration.seconds(20), waits.getLast());

        pass(20);
        release.collectIfIdle();
        assertEquals(1, submitted.size());
    }

    @Test
    void leavingTheWindowBringsTheCollectionForward() {
        foreground = true;
        IdleHeapRelease release = release(true, submitted::add);
        release.workFinished();
        pass(3);
        foreground = false;
        release.windowChanged();
        assertEquals(IdleHeapRelease.BACKGROUND_QUIET, waits.getLast());

        pass(1);
        foreground = true;
        release.windowChanged();
        assertEquals(IdleHeapRelease.FOREGROUND_QUIET, waits.getLast(), "back before it ran: the user is here again");
        assertEquals(0, submitted.size());
    }

    @Test
    void aClosedExecutorIsIgnored() {
        Executor closed = command -> {
            throw new RejectedExecutionException("closed");
        };
        IdleHeapRelease release = release(true, closed);
        release.workFinished();
        pass(2);

        assertDoesNotThrow(release::collectIfIdle);
    }

    private void pass(int seconds) {
        now += seconds * 1_000_000_000L;
    }

    private IdleHeapRelease release(boolean enabled, Executor executor) {
        return new IdleHeapRelease(enabled, () -> busy, () -> foreground, () -> now, executor) {
            @Override
            void waitFor(Duration time) {
                waits.add(time);
            }
        };
    }
}
