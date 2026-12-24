package com.zerog.neoessentials.money.api;

import java.time.Duration;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.function.Supplier;

/**
 * Runs work on the server thread for a caller on another thread, and waits for it, but never
 * longer than a set time. The work runs completely or not at all, and the caller always knows
 * which: if the server thread has not started it in time, it is called off for good and the
 * caller gets {@code notRun}. It can't start later behind the caller's back.
 *
 * <p>This is how payments from other threads (Vault, the old {@code EconomyService} and
 * {@code EconomyAPI}, the web dashboard) still get their before-events on the server thread.
 * The cost: a thread the server thread itself waits for must not use this, or the work is called
 * off when the time is up.
 */
public final class ServerHop {
    /** How long a payment from another thread waits for the server thread before it is called off. */
    public static final Duration PAYMENT_WAIT = Duration.ofSeconds(10);

    private static final int WAITING = 0, RUNNING = 1, CALLED_OFF = 2;
    private static final Object NOT_RUN = new Object();

    private ServerHop() {}

    /**
     * @param server         runs tasks on the server thread; a stopped server may run them at once on the caller
     * @param onServerThread whether the current thread is the server thread
     * @param work           runs on the server thread, or not at all
     * @param notRun         the answer when the work was called off, made on the caller's thread
     * @return the work's answer, or {@code notRun}'s
     */
    public static <T> T call(Executor server, BooleanSupplier onServerThread, Duration wait, Supplier<T> work, Supplier<T> notRun) {
        AtomicInteger state = new AtomicInteger(WAITING);
        CompletableFuture<Object> done = new CompletableFuture<>();
        Runnable task = () -> {
            // A stopped server runs tasks at once on the calling thread, which is not the server thread.
            if (!onServerThread.getAsBoolean()) {
                if (state.compareAndSet(WAITING, CALLED_OFF)) done.complete(NOT_RUN);
                return;
            }
            if (!state.compareAndSet(WAITING, RUNNING)) return;
            try {
                done.complete(work.get());
            } catch (Throwable t) {
                done.completeExceptionally(t);
            }
        };
        try {
            server.execute(task);
        } catch (RejectedExecutionException stopped) {
            return notRun.get();
        }
        Object answer;
        boolean interrupted = false;
        try {
            answer = done.get(wait.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException | InterruptedException e) {
            interrupted = e instanceof InterruptedException;
            // Called off for good, unless it has just started: then it is changing money, so wait for it.
            answer = state.compareAndSet(WAITING, CALLED_OFF) ? NOT_RUN : finish(done);
        } catch (ExecutionException e) {
            throw rethrow(e.getCause());
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
        if (answer == NOT_RUN) return notRun.get();
        @SuppressWarnings("unchecked") T result = (T) answer;
        return result;
    }

    /** Waits for work that has started, without giving up. */
    private static Object finish(CompletableFuture<Object> done) {
        boolean interrupted = false;
        try {
            while (true) {
                try {
                    return done.get();
                } catch (InterruptedException e) {
                    interrupted = true;
                } catch (ExecutionException e) {
                    throw rethrow(e.getCause());
                }
            }
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static RuntimeException rethrow(Throwable cause) {
        if (cause instanceof RuntimeException r) throw r;
        if (cause instanceof Error e) throw e;
        throw new IllegalStateException(cause);
    }
}
