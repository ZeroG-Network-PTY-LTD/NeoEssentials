package com.zerog.neoessentials.storage;

import com.google.gson.JsonObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The bookkeeping behind {@link MySqlDataStore}'s queued writes, without any database code.
 *
 * <p>A write is queued and runs later on the write thread. Until it has run, reads must see it,
 * so its value sits in a cache. Once it has run, the database is the source of truth again and
 * the cache entry goes, so changes by other servers sharing the database stay visible.
 *
 * <p>A write that fails is kept, with its value, until a later write of the same record replaces
 * it or a retry gets it through. Reads keep seeing it meanwhile. The store retries failed writes on
 * a timer and at close. Every {@code flush()} retries them too and reports the ones that still
 * fail, so one caller's flush can never hide another caller's failed write: it stays failed for
 * everyone until it is really written.
 */
final class PendingWrites {
    /** Marks a delete. Compared by identity and never returned to callers. */
    static final JsonObject TOMBSTONE = new JsonObject();

    /** A write that failed, to be tried again. {@code value} is {@link #TOMBSTONE} for a delete. */
    record Failed(String collection, String id, JsonObject value) {}

    private record Key(String collection, String id) {}

    private final Map<String, Map<String, JsonObject>> cache = new ConcurrentHashMap<>();
    /** Writes queued and not yet run, per record. Guarded by {@code this}. */
    private final Map<Key, Integer> queued = new HashMap<>();
    /** The last failed write per record. Guarded by {@code this}. */
    private final Map<Key, JsonObject> failed = new HashMap<>();

    /** Before a write is queued. A newer write replaces a failed one of the same record. */
    synchronized void begin(String collection, String id, JsonObject value) {
        Key key = new Key(collection, id);
        cache.computeIfAbsent(collection, c -> new ConcurrentHashMap<>()).put(id, value);
        queued.merge(key, 1, Integer::sum);
        failed.remove(key);
    }

    /**
     * After a queued write has run. A failed one is kept for retry unless a newer write of the
     * same record is still queued; that one decides.
     */
    synchronized void end(String collection, String id, JsonObject value, boolean written) {
        Key key = new Key(collection, id);
        Integer left = queued.merge(key, -1, (a, b) -> a + b <= 0 ? null : a + b);
        if (left != null) return;
        if (written) dropCached(key);
        else failed.put(key, value);
    }

    /** After a retry of a failed write. Ignored if a newer write replaced it meanwhile. */
    synchronized void retried(Failed write, boolean written) {
        Key key = new Key(write.collection(), write.id());
        if (!written || failed.get(key) != write.value()) return;
        failed.remove(key);
        if (!queued.containsKey(key)) dropCached(key);
    }

    /** The failed writes now, to retry or report. */
    synchronized List<Failed> failed() {
        List<Failed> out = new ArrayList<>();
        failed.forEach((key, value) -> out.add(new Failed(key.collection(), key.id(), value)));
        return out;
    }

    /** The collections with a failed write, sorted, for messages. */
    synchronized Set<String> failedCollections() {
        Set<String> out = new TreeSet<>();
        failed.keySet().forEach(key -> out.add(key.collection()));
        return out;
    }

    /** The value queued or failed for a record, {@link #TOMBSTONE} for a delete, null if none. */
    JsonObject cached(String collection, String id) {
        Map<String, JsonObject> records = cache.get(collection);
        return records == null ? null : records.get(id);
    }

    /** Every record queued or failed in a collection, as a copy. */
    Map<String, JsonObject> snapshot(String collection) {
        Map<String, JsonObject> records = cache.get(collection);
        return records == null ? Map.of() : new HashMap<>(records);
    }

    private void dropCached(Key key) {
        Map<String, JsonObject> records = cache.get(key.collection());
        if (records != null) records.remove(key.id());
    }
}
