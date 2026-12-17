package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * When each player was last active (joined or left), for closing inactive accounts. Stored as
 * {@code bank_last_active}, one record per player with the time in epoch milliseconds.
 */
final class Activity {
    private static final Logger LOGGER = LoggerFactory.getLogger(Activity.class);
    static final String COLLECTION = "bank_last_active";

    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Saves saves;

    Activity(Saves saves) {
        this.saves = saves;
        saves.store().getAll(COLLECTION).forEach((id, record) -> {
            try {
                lastActive.put(UUID.fromString(id), record.get("time").getAsLong());
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable last-activity record {}: {}. That account is never closed as inactive.", id, record);
            }
        });
    }

    void touch(UUID player, long millis) {
        lastActive.put(player, millis);
        JsonObject record = new JsonObject();
        record.addProperty("time", millis);
        saves.put(COLLECTION, player.toString(), record);
    }

    Map<UUID, Long> snapshot() { return new HashMap<>(lastActive); }

    /** Brings in old activity times, keeping any that already exist here. */
    int importOld(Map<UUID, Long> old) {
        int added = 0;
        for (Map.Entry<UUID, Long> e : old.entrySet()) {
            if (lastActive.containsKey(e.getKey())) continue;
            touch(e.getKey(), e.getValue());
            added++;
        }
        return added;
    }
}
