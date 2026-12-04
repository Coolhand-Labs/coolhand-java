package com.coolhandlabs.coolhand.internal;

import java.time.Duration;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

/**
 * Daemon threads for capture finalization (decompress, parse, redact, submit) and idle timers, so
 * that work never runs on, or blocks, the host's own request thread, and never keeps a JVM alive.
 */
public final class Background {
    private static final ExecutorService EXECUTOR = Executors.newCachedThreadPool(factory("coolhand-java-capture"));
    private static final ScheduledExecutorService SCHEDULER = scheduler();

    private Background() {}

    private static ScheduledExecutorService scheduler() {
        ScheduledThreadPoolExecutor s = new ScheduledThreadPoolExecutor(1, factory("coolhand-java-timer"));
        s.setRemoveOnCancelPolicy(true);
        return s;
    }

    private static ThreadFactory factory(String prefix) {
        AtomicInteger n = new AtomicInteger();
        return r -> {
            Thread t = new Thread(r, prefix + "-" + n.incrementAndGet());
            t.setDaemon(true);
            return t;
        };
    }

    public static ExecutorService executor() {
        return EXECUTOR;
    }

    public static ScheduledExecutorService timers() {
        return SCHEDULER;
    }

    /** Polls {@code done} until it is true or {@code timeout} passes; false on timeout or interrupt. */
    public static boolean awaitCondition(BooleanSupplier done, Duration timeout) {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (true) {
            if (done.getAsBoolean()) {
                return true;
            }
            if (System.nanoTime() - deadline >= 0) {
                return false;
            }
            try {
                Thread.sleep(5);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
    }
}
