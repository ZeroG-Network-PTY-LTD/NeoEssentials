package com.zerog.neoessentials.chat;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.chat.MuteManager.MuteEntry;
import com.zerog.neoessentials.storage.DataStore;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.BooleanSupplier;
import java.util.function.Function;

/**
 * Mutes and IP mutes in memory, over the {@code mutes} and {@code ip_mutes} collections: one
 * record per mute, keyed by its id, with {@code active} telling a current mute from an archived one.
 *
 * <p>Asking never reads storage, so chat never waits for a database. The stored mutes are read
 * once by {@link #load()}, off the server thread. A read that fails changes nothing and throws, so
 * the caller can try again. Mutes made before then are saved at once (each is its own record);
 * an unmute made before then is applied to the stored mutes once they are read.
 */
final class MuteBook {
    private static final Logger LOGGER = LoggerFactory.getLogger(MuteBook.class);
    private static final Gson GSON = new Gson();
    static final String PLAYER_COLLECTION = "mutes";
    static final String IP_COLLECTION = "ip_mutes";

    private record EarlyUnmute(long at, String by) {}

    /** One collection: active mutes by target, the archive, and unmutes made before the read. */
    private static final class Side {
        final String collection;
        final Map<String, MuteEntry> active = new ConcurrentHashMap<>();
        final List<MuteEntry> history = new CopyOnWriteArrayList<>();
        /** Guarded by the book's lock. */
        final Map<String, EarlyUnmute> earlyUnmutes = new HashMap<>();
        Side(String collection) { this.collection = collection; }
    }

    private final DataStore store;
    /** Finds the old files by name, such as {@code mutes.json}; null if there are none. */
    private final Function<String, File> legacyFiles;
    private final BooleanSupplier autoMigrate;
    private final Side players = new Side(PLAYER_COLLECTION);
    private final Side ips = new Side(IP_COLLECTION);
    private final Object lock = new Object();
    /** Guarded by {@link #lock}. */
    private boolean loaded;

    MuteBook(DataStore store, Function<String, File> legacyFiles, BooleanSupplier autoMigrate) {
        this.store = store;
        this.legacyFiles = legacyFiles;
        this.autoMigrate = autoMigrate;
    }

    boolean loaded() {
        synchronized (lock) { return loaded; }
    }

    /**
     * Reads the stored mutes, after importing the old files into empty collections. Reads storage,
     * so call it off the server thread. Does nothing once it has worked.
     *
     * @throws StoreReadException if storage could not be read; nothing changed then
     */
    void load() throws StoreReadException {
        if (loaded()) return;
        Map<String, JsonObject> playerRecords = store.readAll(PLAYER_COLLECTION);
        Map<String, JsonObject> ipRecords = store.readAll(IP_COLLECTION);
        if (playerRecords.isEmpty() && ipRecords.isEmpty() && importLegacyFiles() > 0) {
            playerRecords = store.readAll(PLAYER_COLLECTION);
            ipRecords = store.readAll(IP_COLLECTION);
        }
        synchronized (lock) {
            if (loaded) return;
            install(players, playerRecords);
            install(ips, ipRecords);
            loaded = true;
        }
        LOGGER.info("Read {} active mutes and {} active IP mutes", players.active.size(), ips.active.size());
    }

    /** Must hold the lock. Adds what this session does not already have. */
    private void install(Side side, Map<String, JsonObject> records) {
        Set<String> known = new HashSet<>();
        side.active.values().forEach(e -> known.add(e.id));
        side.history.forEach(e -> known.add(e.id));
        for (Map.Entry<String, JsonObject> record : records.entrySet()) {
            MuteEntry entry;
            try {
                entry = fromJson(record.getValue());
            } catch (RuntimeException e) {
                LOGGER.warn("Unreadable mute {} in {}: {}", record.getKey(), side.collection, e.getMessage());
                continue;
            }
            if (!known.add(entry.id)) continue;
            if (!entry.active || entry.isExpired()) {
                side.history.add(entry);
                continue;
            }
            EarlyUnmute unmute = side.earlyUnmutes.get(entry.target);
            if (unmute != null && entry.muteTime <= unmute.at()) {
                // Lifted before the stored mutes were read: archive it as staff lifted it.
                entry.active = false;
                entry.unmutedBy = unmute.by();
                entry.unmutedAt = unmute.at();
                side.history.add(entry);
                save(side, entry);
                continue;
            }
            MuteEntry current = side.active.get(entry.target);
            if (current == null || current.muteTime < entry.muteTime) {
                side.active.put(entry.target, entry);
                if (current != null) side.history.add(current);
            } else {
                side.history.add(entry);
            }
        }
        side.earlyUnmutes.clear();
    }

    // Changing

    void mute(String target, String reason, String by, long durationMillis) {
        mute(players, target.toLowerCase(), reason, by, durationMillis);
    }

    void muteIp(String ip, String reason, String by, long durationMillis) {
        mute(ips, ip, reason, by, durationMillis);
    }

    private void mute(Side side, String target, String reason, String by, long durationMillis) {
        MuteEntry entry = new MuteEntry(target, reason, by);
        entry.expireTime = durationMillis > 0 ? System.currentTimeMillis() + durationMillis : 0L;
        synchronized (lock) {
            MuteEntry replaced = side.active.put(entry.target, entry);
            if (replaced != null) side.history.add(replaced);
            save(side, entry);
        }
    }

    void unmute(String target, String by) {
        unmute(players, target.toLowerCase(), by);
    }

    void unmuteIp(String ip, String by) {
        unmute(ips, ip, by);
    }

    private void unmute(Side side, String target, String by) {
        long now = System.currentTimeMillis();
        synchronized (lock) {
            MuteEntry removed = side.active.remove(target);
            if (removed != null) {
                removed.active = false;
                removed.unmutedBy = by;
                removed.unmutedAt = now;
                side.history.add(removed);
                save(side, removed);
            }
            if (!loaded) side.earlyUnmutes.put(target, new EarlyUnmute(now, by));
        }
    }

    // Asking. Expired mutes are archived on the way.

    /** The active mute of a player, or null. */
    MuteEntry player(String name) { return activeOf(players, name.toLowerCase()); }

    /** The active mute of an IP address, or null. */
    MuteEntry ip(String ip) { return activeOf(ips, ip); }

    private MuteEntry activeOf(Side side, String target) {
        MuteEntry entry = side.active.get(target);
        if (entry == null || !entry.isExpired()) return entry;
        if (side.active.remove(target, entry)) {
            entry.active = false;
            entry.unmutedBy = null; // expired by itself, not lifted by staff
            entry.unmutedAt = entry.expireTime;
            side.history.add(entry);
            save(side, entry);
            LOGGER.debug("Mute expired and archived: target={} expireTime={}", entry.target, entry.expireTime);
        }
        return null;
    }

    /** Active, unexpired player mutes by lower-case name. */
    Set<String> mutedPlayers() {
        long now = System.currentTimeMillis();
        Set<String> names = new HashSet<>();
        players.active.forEach((name, entry) -> {
            if (entry.expireTime == 0 || now < entry.expireTime) names.add(name);
        });
        return names;
    }

    List<MuteEntry> activeIps() { return new ArrayList<>(ips.active.values()); }

    /** The active mute, if any, and every archived one, newest first. */
    List<MuteEntry> playerHistory(String name) { return history(players, name.toLowerCase()); }

    List<MuteEntry> ipHistory(String ip) { return history(ips, ip); }

    List<MuteEntry> allPlayerHistory() { return new ArrayList<>(players.history); }

    private static List<MuteEntry> history(Side side, String target) {
        List<MuteEntry> found = new ArrayList<>();
        MuteEntry active = side.active.get(target);
        if (active != null) found.add(active);
        for (MuteEntry archived : side.history) {
            if (archived.target.equals(target)) found.add(archived);
        }
        found.sort((a, b) -> Long.compare(b.muteTime, a.muteTime));
        return found;
    }

    // Storage

    private void save(Side side, MuteEntry entry) {
        if (!store.put(side.collection, entry.id, toJson(entry))) {
            LOGGER.error("Could not save {}/{}; this change may be lost at the next restart", side.collection, entry.id);
        }
    }

    static MuteEntry fromJson(JsonObject obj) {
        MuteEntry entry = new MuteEntry(
            obj.get("target").getAsString(),
            obj.has("reason") && !obj.get("reason").isJsonNull() ? obj.get("reason").getAsString() : null,
            obj.has("mutedBy") && !obj.get("mutedBy").isJsonNull() ? obj.get("mutedBy").getAsString() : null);
        entry.id = obj.has("id") ? obj.get("id").getAsString() : UUID.randomUUID().toString();
        entry.muteTime = obj.has("muteTime") ? obj.get("muteTime").getAsLong() : System.currentTimeMillis();
        entry.expireTime = obj.has("expireTime") ? obj.get("expireTime").getAsLong() : 0;
        entry.active = !obj.has("active") || obj.get("active").getAsBoolean();
        entry.unmutedBy = obj.has("unmutedBy") && !obj.get("unmutedBy").isJsonNull() ? obj.get("unmutedBy").getAsString() : null;
        entry.unmutedAt = obj.has("unmutedAt") ? obj.get("unmutedAt").getAsLong() : 0;
        return entry;
    }

    static JsonObject toJson(MuteEntry entry) {
        JsonObject obj = new JsonObject();
        obj.addProperty("id", entry.id);
        obj.addProperty("target", entry.target);
        obj.addProperty("reason", entry.reason);
        obj.addProperty("mutedBy", entry.mutedBy);
        obj.addProperty("muteTime", entry.muteTime);
        obj.addProperty("expireTime", entry.expireTime);
        obj.addProperty("active", entry.active);
        obj.addProperty("unmutedBy", entry.unmutedBy);
        obj.addProperty("unmutedAt", entry.unmutedAt);
        return obj;
    }

    /**
     * Imports the four old files (active and history, for players and IPs) into the empty
     * collections, if {@code storage.autoMigrate} allows. Reads both the rich format and the older
     * flat {@code {"name": expiryMillis}} one. Returns how many records it stored.
     */
    private int importLegacyFiles() {
        if (legacyFiles == null || !autoMigrate.getAsBoolean()) return 0;
        int imported = importLegacyFile("mutes.json", PLAYER_COLLECTION, true)
            + importLegacyFile("mute_history.json", PLAYER_COLLECTION, false)
            + importLegacyFile("ip_mutes.json", IP_COLLECTION, true)
            + importLegacyFile("ip_mute_history.json", IP_COLLECTION, false);
        if (imported > 0) LOGGER.info("Imported {} mute records from the old files", imported);
        return imported;
    }

    private int importLegacyFile(String name, String collection, boolean defaultActive) {
        File file = legacyFiles.apply(name);
        if (file == null || !file.exists()) return 0;
        int count = 0;
        try (FileReader reader = new FileReader(file)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root == null) return 0;
            if (root.has("mutes")) {
                for (JsonElement element : root.getAsJsonArray("mutes")) {
                    JsonObject obj = element.getAsJsonObject().deepCopy();
                    if (!obj.has("active")) obj.addProperty("active", defaultActive);
                    String id = obj.has("id") ? obj.get("id").getAsString() : UUID.randomUUID().toString();
                    obj.addProperty("id", id);
                    if (store.put(collection, id, obj)) count++;
                }
            } else {
                // The older flat format, only ever used for active player mutes.
                for (Map.Entry<String, JsonElement> entry : root.entrySet()) {
                    MuteEntry old = new MuteEntry(entry.getKey().toLowerCase(), null, null);
                    old.expireTime = entry.getValue().getAsLong();
                    if (store.put(collection, old.id, toJson(old))) count++;
                }
            }
        } catch (Exception e) {
            LOGGER.error("Could not import the old {}: {}", name, e.getMessage());
        }
        return count;
    }
}
