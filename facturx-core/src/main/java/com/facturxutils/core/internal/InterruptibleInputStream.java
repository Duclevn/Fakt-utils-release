package com.facturxutils.core.internal;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.net.SocketTimeoutException;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.locks.LockSupport;
import java.util.function.BooleanSupplier;

/** Closes a blocking input when its reader is cancelled or receives no bytes for too long. */
public final class InterruptibleInputStream extends FilterInputStream {
    private final Thread reader = Thread.currentThread();
    private final Thread watchdog;
    private volatile long lastRead = System.nanoTime();
    private volatile boolean closed;
    private volatile IOException aborted;

    public InterruptibleInputStream(InputStream input, Duration idleTimeout, BooleanSupplier cancelled) {
        super(Objects.requireNonNull(input, "input"));
        Objects.requireNonNull(cancelled, "cancelled");
        long timeoutNanos = idleTimeout.toNanos();
        if (timeoutNanos <= 0) {
            throw new IllegalArgumentException("Read timeout must be positive.");
        }
        watchdog = Thread.ofVirtual().name("peppol-utils-input-watchdog").start(() -> {
            while (!closed) {
                if (reader.isInterrupted() || cancelled.getAsBoolean()) {
                    abort(new InterruptedIOException("Input read cancelled."));
                    return;
                }
                if (System.nanoTime() - lastRead >= timeoutNanos) {
                    abort(new SocketTimeoutException("Response body read timed out."));
                    return;
                }
                LockSupport.parkNanos(Math.min(timeoutNanos, Duration.ofMillis(50).toNanos()));
            }
        });
    }

    private void abort(IOException failure) {
        aborted = failure;
        try {
            in.close();
        } catch (IOException ignored) {
            // Preserve the cancellation/timeout as the primary failure.
        }
    }

    private void checkAborted() throws IOException {
        if (aborted != null) {
            throw aborted;
        }
    }

    @Override
    public int read() throws IOException {
        byte[] single = new byte[1];
        return read(single, 0, 1) < 0 ? -1 : single[0] & 0xff;
    }

    @Override
    public int read(byte[] bytes, int offset, int length) throws IOException {
        checkAborted();
        try {
            int count = in.read(bytes, offset, length);
            if (count > 0) {
                lastRead = System.nanoTime();
            }
            checkAborted();
            return count;
        } catch (IOException failure) {
            checkAborted();
            throw failure;
        }
    }

    @Override
    public void close() throws IOException {
        closed = true;
        watchdog.interrupt();
        in.close();
    }
}
