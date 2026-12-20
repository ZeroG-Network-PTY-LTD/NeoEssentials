package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Writes small settings records (pay toggles, prices, last activity) to the DataStore on one
 * background thread, in order, so a slow database never holds up the game. Money is not stored
 * here: that is the bank's ledger.
 */
final class Saves implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Saves.class);

    private final DataStore store;
    /** Writes the store refused since the last {@link #sync()}. */
    private final AtomicInteger failed = new AtomicInteger();
    private final ExecutorService writer = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "NeoEssentials-Economy-Saves");
        t.setDaemon(true);
        return t;
    });

    Saves(DataStore store) { this.store = store; }

    DataStore store() { return store; }

    void put(String collection, String id, JsonObject data) {
        JsonObject copy = data.deepCopy();
        writer.execute(() -> {
            if (store.put(collection, id, copy)) return;
            failed.incrementAndGet();
            LOGGER.error("Could not save {}/{}; the change is lost at the next restart", collection, id);
        });
    }

    void delete(String collection, String id) {
        writer.execute(() -> store.delete(collection, id));
    }

    /**
     * Waits for the writes queued so far and has the store save them for good. For imports, before
     * their done-marker.
     *
     * @throws IOException if one of them could not be saved since the last call, or it took too long
     */
    void sync() throws IOException {
        try {
            writer.submit(() -> {}).get(30, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException("Interrupted while saving the economy settings", e);
        } catch (ExecutionException | TimeoutException e) {
            throw new IOException("The economy settings did not finish saving in time", e);
        }
        int refused = failed.getAndSet(0);
        if (refused > 0) throw new IOException(refused + " economy settings could not be saved; see the errors above");
        store.flush();
    }

    /** Waits for the writes queued so far. */
    void flush() {
        try {
            writer.submit(() -> {}).get(30, TimeUnit.SECONDS);
        } catch (Exception e) {
            LOGGER.warn("Economy settings did not finish saving in time", e);
        }
    }

    @Override public void close() {
        writer.shutdown();
        try {
            if (!writer.awaitTermination(30, TimeUnit.SECONDS)) LOGGER.error("Some economy settings were not saved before shutdown");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
