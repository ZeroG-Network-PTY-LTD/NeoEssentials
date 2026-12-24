package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;

import java.io.IOException;
import java.time.Clock;

/**
 * Done-markers for a one-time import of old data that runs part by part, one record per part in a
 * collection such as {@code bank_imports}. The rules, the same for every importer:
 *
 * <ul>
 *   <li>A part is due only when its marker is known to be missing. A marker that could not be read
 *       is an error, never "not done yet".
 *   <li>A part's step either finishes or throws. If it throws, no marker is written and the part
 *       runs again at the next start, so a step must be safe to run twice.
 *   <li>The step's data is flushed to storage before the marker is written, and the marker is
 *       flushed as well, so a marker never reaches disk or the database before its data.
 * </ul>
 *
 * <p>A step that reads old data must tell a failed read from an empty one: use
 * {@link DataStore#readAll}, which throws, and fall back to older files only when it returned
 * nothing.
 */
public final class ImportMarkers {

    /** One part of an import. Returns how many records it brought over, for the marker. */
    @FunctionalInterface
    public interface Step {
        int run() throws IOException;
    }

    private final DataStore store;
    private final String collection;
    private final Clock clock;

    public ImportMarkers(DataStore store, String collection, Clock clock) {
        this.store = store;
        this.collection = collection;
        this.clock = clock;
    }

    /** @throws StoreReadException if the marker could not be read; the part must not run then */
    public boolean due(String part) throws StoreReadException {
        return store.read(collection, part) == null;
    }

    /**
     * Runs a part unless it is done: the step, then its marker.
     *
     * @return true if the step ran now, false if the part was done before
     * @throws IOException if the marker could not be read, the step failed, or its data or the
     *                     marker could not be saved; the part then runs again at the next start
     */
    public boolean runOnce(String part, Step step) throws IOException {
        if (!due(part)) return false;
        int records = step.run();
        done(part, records);
        return true;
    }

    /** Saves everything written so far, then the marker. */
    public void done(String part, int records) throws IOException {
        store.flush();
        JsonObject marker = new JsonObject();
        marker.addProperty("time", clock.instant().toString());
        marker.addProperty("records", records);
        if (!store.put(collection, part, marker)) {
            throw new IOException("Could not save the marker " + collection + "/" + part + "; the import of " + part + " runs again at the next start");
        }
        store.flush();
    }
}
