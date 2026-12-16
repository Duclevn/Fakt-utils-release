package com.facturxutils.core.internal;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertInstanceOf;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class InterruptibleInputStreamTest {
    @Test
    void cancellationClosesAnAlreadyBlockedBody() throws Exception {
        StalledInputStream body = new StalledInputStream();
        AtomicBoolean cancelled = new AtomicBoolean();
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var result = executor.submit(() -> {
                try (var input = new InterruptibleInputStream(body, Duration.ofSeconds(10), cancelled::get)) {
                    input.read();
                    return null;
                } catch (IOException failure) {
                    return failure;
                }
            });
            assertTrue(body.readStarted.await(5, TimeUnit.SECONDS));
            cancelled.set(true);
            assertInstanceOf(InterruptedIOException.class, result.get(5, TimeUnit.SECONDS));
            assertTrue(body.closed.get());
        } finally {
            body.close();
            executor.close();
        }
    }

    @Test
    void interruptedTaskClosesItsBody() throws Exception {
        StalledInputStream body = new StalledInputStream();
        CountDownLatch finished = new CountDownLatch(1);
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var result = executor.submit(() -> {
                try (var input = new InterruptibleInputStream(body, Duration.ofSeconds(10), () -> false)) {
                    input.read();
                } catch (IOException expected) {
                    // Cancellation should unblock read and reach the resource cleanup.
                } finally {
                    finished.countDown();
                }
            });
            assertTrue(body.readStarted.await(5, TimeUnit.SECONDS));
            result.cancel(true);
            assertTrue(finished.await(5, TimeUnit.SECONDS));
            assertTrue(body.closed.get());
        } finally {
            body.close();
            executor.close();
        }
    }

    @Test
    void idleBodyHasABoundedWait() throws Exception {
        StalledInputStream body = new StalledInputStream();
        var executor = Executors.newVirtualThreadPerTaskExecutor();
        try {
            var result = executor.submit(() -> {
                try (var input = new InterruptibleInputStream(body, Duration.ofMillis(100), () -> false)) {
                    input.read();
                    return null;
                } catch (IOException failure) {
                    return failure;
                }
            });
            assertInstanceOf(SocketTimeoutException.class, result.get(5, TimeUnit.SECONDS));
            assertTrue(body.closed.get());
        } finally {
            body.close();
            executor.close();
        }
    }

    @Test
    void successfulReadsPreserveBytes() throws Exception {
        byte[] expected = {0, 1, (byte) 255};
        try (var input = new InterruptibleInputStream(
            new ByteArrayInputStream(expected), Duration.ofSeconds(5), () -> false)) {
            assertArrayEquals(expected, input.readAllBytes());
        }
    }

    private static final class StalledInputStream extends InputStream {
        private final CountDownLatch readStarted = new CountDownLatch(1);
        private final AtomicBoolean closed = new AtomicBoolean();

        @Override
        public int read() throws IOException {
            readStarted.countDown();
            // Model a stream whose read only wakes when the transport is closed.
            // Retain the interruption so the watchdog can observe cancellation.
            while (!closed.get()) {
                java.util.concurrent.locks.LockSupport.parkNanos(TimeUnit.MILLISECONDS.toNanos(5));
            }
            throw new IOException("Body closed");
        }

        @Override
        public void close() {
            closed.set(true);
        }
    }
}
