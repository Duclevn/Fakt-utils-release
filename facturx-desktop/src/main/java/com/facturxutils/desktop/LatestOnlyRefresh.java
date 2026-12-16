package com.facturxutils.desktop;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Debounces a computation onto a background executor and delivers only the
 * result of the latest request. Results that were superseded or cancelled
 * while they were being computed are dropped, so a slow computation can never
 * overwrite state that has changed since it started.
 *
 * <p>{@link #schedule} and {@link #cancel} are meant to be called from the UI
 * thread; {@code uiExecutor} must run the delivery on that same thread.
 */
final class LatestOnlyRefresh<T> {
    private final ScheduledExecutorService worker;
    private final Executor uiExecutor;
    private long revision;
    private ScheduledFuture<?> pending;

    LatestOnlyRefresh(ScheduledExecutorService worker, Executor uiExecutor) {
        this.worker = worker;
        this.uiExecutor = uiExecutor;
    }

    /**
     * Replaces any earlier request. {@code compute} runs on the worker after
     * {@code delayMillis}; {@code apply} runs on the UI thread only if no newer
     * request or cancellation arrived in the meantime.
     */
    void schedule(long delayMillis, Supplier<T> compute, Consumer<T> apply) {
        long mine = ++revision;
        cancelPending();
        try {
            pending = worker.schedule(() -> {
                T result = compute.get();
                uiExecutor.execute(() -> {
                    if (mine == revision) {
                        apply.accept(result);
                    }
                });
            }, delayMillis, TimeUnit.MILLISECONDS);
        } catch (RejectedExecutionException shuttingDown) {
            pending = null;
        }
    }

    /** Drops the queued request and the result of any request still running. */
    void cancel() {
        revision++;
        cancelPending();
    }

    private void cancelPending() {
        if (pending != null) {
            pending.cancel(false);
            pending = null;
        }
    }
}
