package com.zerog.neoessentials.chat;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BooleanSupplier;

/**
 * Who ignores whom, in memory, over the {@code ignore_lists} collection: one record per player
 * (lower-case name), holding the lower-case names they ignore.
 *
 * <p>Asking never reads storage, so chat and {@code /pay} never wait for a database. The stored
 * lists are read once by {@link #load()}, off the server thread. A read that fails changes nothing
 * and throws, so the caller can try again; it is never taken for "nobody ignores anyone".
 * Changes made before the lists are read are kept and applied on top of them once they are, then
 * saved, so they neither get lost nor overwrite the stored list.
 */
final class IgnoreLists {
    private static final Logger LOGGER = LoggerFactory.getLogger(IgnoreLists.class);
    private static final Gson GSON = new Gson();
    static final String COLLECTION = "ignore_lists";

    private record Change(String player, String target, boolean add) {}

    private final DataStore store;
    private final File legacyFile;
    private final BooleanSupplier autoMigrate;
    private final Map<String, Set<String>> lists = new ConcurrentHashMap<>();
    private final Object lock = new Object();
    /** Guarded by {@link #lock}. */
    private boolean loaded;
    /** Changes made before {@link #load()} worked, in order. Guarded by {@link #lock}. */
    private final List<Change> early = new ArrayList<>();

    /**
     * @param legacyFile  the old {@code chat/ignore_lists.json}, imported once into an empty collection
     * @param autoMigrate whether that import may run ({@code storage.autoMigrate})
     */
    IgnoreLists(DataStore store, File legacyFile, BooleanSupplier autoMigrate) {
        this.store = store;
        this.legacyFile = legacyFile;
        this.autoMigrate = autoMigrate;
    }

    boolean loaded() {
        synchronized (lock) { return loaded; }
    }

    /**
     * Reads the stored lists, after importing the old file into an empty collection. Reads storage,
     * so call it off the server thread. Does nothing once it has worked.
     *
     * @throws StoreReadException if storage could not be read; nothing changed then
     */
    void load() throws StoreReadException {
        if (loaded()) return;
        Map<String, JsonObject> stored = store.readAll(COLLECTION);
        if (stored.isEmpty() && importLegacyFile() > 0) stored = store.readAll(COLLECTION);
        Map<String, Set<String>> fresh = new HashMap<>();
        stored.forEach((player, record) -> {
            try {
                Set<String> ignored = ConcurrentHashMap.newKeySet();
                if (record.has("ignored")) {
                    for (JsonElement el : record.getAsJsonArray("ignored")) ignored.add(el.getAsString().toLowerCase());
                }
                if (!ignored.isEmpty()) fresh.put(player.toLowerCase(), ignored);
            } catch (RuntimeException e) {
                LOGGER.warn("Unreadable ignore list for {} in {}: {}", player, COLLECTION, e.getMessage());
            }
        });
        synchronized (lock) {
            if (loaded) return;
            Set<String> changed = new LinkedHashSet<>();
            for (Change c : early) {
                Set<String> ignored = fresh.computeIfAbsent(c.player(), k -> ConcurrentHashMap.newKeySet());
                if (c.add()) ignored.add(c.target()); else ignored.remove(c.target());
                changed.add(c.player());
            }
            early.clear();
            fresh.values().removeIf(Set::isEmpty);
            lists.putAll(fresh);
            lists.keySet().removeIf(player -> !fresh.containsKey(player));
            loaded = true;
            for (String player : changed) save(player);
        }
        LOGGER.debug("Read the ignore lists of {} players", fresh.size());
    }

    /** One-time import of the old file. Returns how many lists it stored. */
    private int importLegacyFile() {
        if (legacyFile == null || !legacyFile.exists() || !autoMigrate.getAsBoolean()) return 0;
        int imported = 0;
        try (FileReader reader = new FileReader(legacyFile)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) return 0;
            for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                try {
                    JsonArray names = entry.getValue().getAsJsonArray();
                    if (names.isEmpty()) continue;
                    JsonObject record = new JsonObject();
                    record.add("ignored", names.deepCopy());
                    if (store.put(COLLECTION, entry.getKey().toLowerCase(), record)) imported++;
                } catch (RuntimeException e) {
                    LOGGER.warn("Could not import the old ignore list of {}: {}", entry.getKey(), e.getMessage());
                }
            }
        } catch (Exception e) {
            LOGGER.error("Could not import the old {}", legacyFile, e);
        }
        if (imported > 0) LOGGER.info("Imported {} ignore lists from the old {}", imported, legacyFile.getName());
        return imported;
    }

    void ignore(String player, String target) {
        change(new Change(player.toLowerCase(), target.toLowerCase(), true));
    }

    void unignore(String player, String target) {
        change(new Change(player.toLowerCase(), target.toLowerCase(), false));
    }

    private void change(Change c) {
        synchronized (lock) {
            if (c.add()) {
                lists.computeIfAbsent(c.player(), k -> ConcurrentHashMap.newKeySet()).add(c.target());
            } else {
                Set<String> ignored = lists.get(c.player());
                if (ignored != null) {
                    ignored.remove(c.target());
                    if (ignored.isEmpty()) lists.remove(c.player());
                }
            }
            // Saving now would overwrite the stored list with only this session's part of it.
            if (loaded) save(c.player());
            else early.add(c);
        }
    }

    /** Must hold the lock. Writes are queued by the store, so this does not wait for storage. */
    private void save(String player) {
        Set<String> ignored = lists.get(player);
        if (ignored == null || ignored.isEmpty()) {
            store.delete(COLLECTION, player);
            return;
        }
        JsonObject record = new JsonObject();
        JsonArray names = new JsonArray();
        ignored.forEach(names::add);
        record.add("ignored", names);
        if (!store.put(COLLECTION, player, record)) {
            LOGGER.error("Could not save the ignore list of {}; this change may be lost at the next restart", player);
        }
    }

    boolean isIgnoring(String player, String target) {
        Set<String> ignored = lists.get(player.toLowerCase());
        return ignored != null && ignored.contains(target.toLowerCase());
    }

    Set<String> list(String player) {
        Set<String> ignored = lists.get(player.toLowerCase());
        return ignored != null ? Set.copyOf(ignored) : Set.of();
    }
}
