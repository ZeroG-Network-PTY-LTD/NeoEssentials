package com.zerog.neoessentials.storage;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * Reads data from storage off the server thread, and tries again until it works.
 *
 * <p>For data the game only reads from memory, such as ignore lists and mutes. Reading it on the
 * server thread, as those classes once did at their first use, holds the whole server while a
 * database that is down times out. Started at server start, the read runs here instead. If it
 * fails, the log says what is missing meanwhile, and it is tried again every so often.
 */
public final class BackgroundLoad {
    private static final Logger LOGGER = LoggerFactory.getLogger(BackgroundLoad.class);
    static final Duration RETRY_EVERY = Duration.ofSeconds(30);
    private static final ScheduledExecutorService SHARED = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "NeoEssentials-Storage-Load");
        t.setDaemon(true);
        return t;
    });

    /** A read that throws when it could not read, and leaves things as they were then. */
    @FunctionalInterface
    public interface Task {
        void run() throws Exception;
    }

    private final String what;
    private final String meanwhile;
    private final Task task;
    private final ScheduledExecutorService executor;
    private final Duration retryEvery;
    private volatile boolean done;
    private volatile boolean cancelled;
    private int failures;

    private BackgroundLoad(String what, String meanwhile, Task task, ScheduledExecutorService executor, Duration retryEvery) {
        this.what = what;
        this.meanwhile = meanwhile;
        this.task = task;
        this.executor = executor;
        this.retryEvery = retryEvery;
    }

    /**
     * Starts reading on the shared loader thread.
     *
     * @param what      what is read, for the log, such as {@code "the ignore lists"}
     * @param meanwhile what that means until it works, for the log
     */
    public static BackgroundLoad start(String what, String meanwhile, Task task) {
        return start(what, meanwhile, task, SHARED, RETRY_EVERY);
    }

    static BackgroundLoad start(String what, String meanwhile, Task task, ScheduledExecutorService executor, Duration retryEvery) {
        BackgroundLoad load = new BackgroundLoad(what, meanwhile, task, executor, retryEvery);
        executor.execute(load::attempt);
        return load;
    }

    /** Whether the read has worked. */
    public boolean done() { return done; }

    /** No more tries, such as when the server stops. */
    public void cancel() { cancelled = true; }

    private void attempt() {
        if (cancelled || done) return;
        try {
            task.run();
            done = true;
            if (failures > 0) LOGGER.warn("Read {} from storage after {} failed tries.", what, failures);
        } catch (Exception e) {
            failures++;
            LOGGER.warn("Could not read {} from storage ({}). {} Trying again every {} seconds.",
                what, e.getMessage(), meanwhile, retryEvery.toSeconds());
            try {
                executor.schedule(this::attempt, retryEvery.toMillis(), TimeUnit.MILLISECONDS);
            } catch (RuntimeException shutDown) {
                LOGGER.warn("Stopped trying to read {}", what);
            }
        }
    }
}
