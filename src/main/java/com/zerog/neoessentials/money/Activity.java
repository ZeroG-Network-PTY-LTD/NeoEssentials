package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * When each player was last active (joined, left, or was online at the hourly check), for closing
 * inactive accounts. Stored as {@code bank_last_active}, one record per player with the time in
 * epoch milliseconds.
 *
 * <p>Servers sharing a MySQL DataStore share these records, and each one only sees its own
 * players. So the records are read again before accounts are closed, and a player who is active
 * on another server is not closed here.
 */
final class Activity {
    private static final Logger LOGGER = LoggerFactory.getLogger(Activity.class);
    static final String COLLECTION = "bank_last_active";

    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Saves saves;

    /** @throws StoreReadException if the stored times could not be read */
    Activity(Saves saves) throws StoreReadException {
        this.saves = saves;
        reload();
    }

    void touch(UUID player, long millis) {
        long kept = lastActive.merge(player, millis, Math::max);
        JsonObject record = new JsonObject();
        record.addProperty("time", kept);
        saves.put(COLLECTION, player.toString(), record);
    }

    Map<UUID, Long> snapshot() { return new HashMap<>(lastActive); }

    /**
     * Reads the stored times again, keeping the later of each player's stored and known time.
     * Reads storage, so keep it off the server thread.
     *
     * @throws StoreReadException if they could not be read; what was known stays as it was
     */
    void reload() throws StoreReadException {
        saves.store().readAll(COLLECTION).forEach((id, record) -> {
            try {
                lastActive.merge(UUID.fromString(id), record.get("time").getAsLong(), Math::max);
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable last-activity record {}: {}. That account is never closed as inactive.", id, record);
            }
        });
    }

    /**
     * Brings in old activity times, keeping any that already exist here. No imported time is earlier
     * than {@code importedAt}: the old economy only noted activity when a balance changed, not on
     * joining, so its times can be far in the past for players who still play. Counting from the
     * import gives every imported account the full {@code afterDays} before it can be closed.
     */
    int importOld(Map<UUID, Long> old, long importedAt) {
        int added = 0;
        for (Map.Entry<UUID, Long> e : old.entrySet()) {
            if (lastActive.containsKey(e.getKey())) continue;
            touch(e.getKey(), Math.max(e.getValue(), importedAt));
            added++;
        }
        return added;
    }
}
