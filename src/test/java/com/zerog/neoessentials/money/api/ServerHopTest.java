package com.zerog.neoessentials.money.api;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Work for the server thread runs there completely or not at all, and the caller always knows which. */
class ServerHopTest {
    private volatile Thread serverThread;
    private final ExecutorService server = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "test-server");
        serverThread = t;
        return t;
    });

    private boolean onServer() { return Thread.currentThread() == serverThread; }

    @AfterEach void stop() { server.shutdownNow(); }

    @Test void theWorkRunsOnTheServerThreadAndItsAnswerComesBack() {
        Thread[] ranOn = {null};
        String answer = ServerHop.call(server, this::onServer, Duration.ofSeconds(5), () -> {
            ranOn[0] = Thread.currentThread();
            return "done";
        }, () -> "not run");
        assertEquals("done", answer);
        assertSame(serverThread, ranOn[0]);
    }

    @Test void aBusyServerThreadCallsTheWorkOffForGood() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        server.execute(() -> {
            try {
                release.await(10, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        });
        AtomicInteger runs = new AtomicInteger();
        String answer = ServerHop.call(server, this::onServer, Duration.ofMillis(200), () -> {
            runs.incrementAndGet();
            return "done";
        }, () -> "not run");
        assertEquals("not run", answer);
        release.countDown();
        // Let the server thread reach the called-off task: it must not run it now.
        server.submit(() -> { }).get(5, TimeUnit.SECONDS);
        assertEquals(0, runs.get(), "work that was called off never runs later");
    }

    /** A stopped Minecraft server runs tasks at once on the calling thread; that is not the server thread. */
    @Test void aTaskRunOnTheWrongThreadIsNotRun() {
        AtomicInteger runs = new AtomicInteger();
        long start = System.nanoTime();
        String answer = ServerHop.call(Runnable::run, () -> false, Duration.ofSeconds(5), () -> {
            runs.incrementAndGet();
            return "done";
        }, () -> "not run");
        assertEquals("not run", answer);
        assertEquals(0, runs.get());
        assertTrue(System.nanoTime() - start < TimeUnit.SECONDS.toNanos(2), "answers at once, without waiting for the time limit");
    }

    @Test void aServerThatTakesNoTasksIsNotRun() {
        String answer = ServerHop.call(task -> { throw new RejectedExecutionException("stopped"); }, () -> false, Duration.ofSeconds(5),
            () -> "done", () -> "not run");
        assertEquals("not run", answer);
    }

    @Test void whatTheWorkThrowsReachesTheCaller() {
        IllegalStateException thrown = assertThrows(IllegalStateException.class, () -> ServerHop.call(server, this::onServer,
            Duration.ofSeconds(5), () -> { throw new IllegalStateException("bug"); }, () -> "not run"));
        assertEquals("bug", thrown.getMessage());
    }

    /** Work that started just before the time ran out is waited for: it may already be moving money. */
    @Test void workThatStartedIsWaitedForPastTheLimit() throws Exception {
        server.submit(() -> { }).get(5, TimeUnit.SECONDS); // the thread exists, so the work starts at once
        String answer = ServerHop.call(server, this::onServer, Duration.ofMillis(300), () -> {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "done";
        }, () -> "not run");
        assertEquals("done", answer);
    }
}
