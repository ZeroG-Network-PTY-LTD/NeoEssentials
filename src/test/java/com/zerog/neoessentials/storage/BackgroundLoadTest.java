package com.zerog.neoessentials.storage;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class BackgroundLoadTest {
    final ScheduledExecutorService executor = Executors.newSingleThreadScheduledExecutor();

    @AfterEach void stop() { executor.shutdownNow(); }

    static void waitFor(java.util.function.BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (!condition.getAsBoolean() && System.nanoTime() < deadline) Thread.sleep(10);
    }

    @Test void aFailedReadIsTriedAgainUntilItWorks() throws Exception {
        AtomicInteger tries = new AtomicInteger();
        BackgroundLoad load = BackgroundLoad.start("test data", "Nothing yet.", () -> {
            if (tries.incrementAndGet() < 3) throw new StoreReadException("test: down");
        }, executor, Duration.ofMillis(20));
        waitFor(load::done);
        assertTrue(load.done());
        assertEquals(3, tries.get());
    }

    @Test void itRunsOffTheCallingThread() throws Exception {
        Thread caller = Thread.currentThread();
        Thread[] ran = new Thread[1];
        BackgroundLoad load = BackgroundLoad.start("test data", "Nothing yet.", () -> ran[0] = Thread.currentThread(),
            executor, Duration.ofMillis(20));
        waitFor(load::done);
        assertNotNull(ran[0]);
        assertNotSame(caller, ran[0]);
    }

    @Test void cancelStopsTheTries() throws Exception {
        AtomicInteger tries = new AtomicInteger();
        BackgroundLoad load = BackgroundLoad.start("test data", "Nothing yet.", () -> {
            tries.incrementAndGet();
            throw new StoreReadException("test: down");
        }, executor, Duration.ofMillis(20));
        waitFor(() -> tries.get() >= 1);
        load.cancel();
        Thread.sleep(100);
        int after = tries.get();
        Thread.sleep(100);
        assertEquals(after, tries.get());
        assertFalse(load.done());
    }
}
