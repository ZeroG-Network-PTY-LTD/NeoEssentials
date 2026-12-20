package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Players' last known names, so {@code /baltop}, statements and the records show a name for a
 * player who has not joined since the last restart, or never joined this server at all (a shop
 * owner from the old data). Stored as {@code bank_names}, one record per player.
 *
 * <p>A name learned from a join or a confirmed lookup replaces the stored one. A name only seen in
 * other data (a shop sign, an auction lot) is a hint: it fills a gap but never replaces a name.
 */
final class Names {
    private static final Logger LOGGER = LoggerFactory.getLogger(Names.class);
    static final String COLLECTION = "bank_names";

    private final Map<UUID, String> names = new ConcurrentHashMap<>();
    private final Saves saves;

    /**
     * Reads the stored names. Reads storage, so call it while the economy starts. Names are only
     * for display, so a failed read is logged and the economy starts without them; they come
     * back as players join.
     */
    Names(Saves saves) {
        this.saves = saves;
        Map<String, JsonObject> stored;
        try {
            stored = saves.store().readAll(COLLECTION);
        } catch (StoreReadException e) {
            LOGGER.error("Could not read the stored player names ({}); records and /baltop show UUIDs until players join again", COLLECTION, e);
            return;
        }
        stored.forEach((id, record) -> {
            try {
                String name = record.get("name").getAsString();
                if (!name.isBlank()) names.put(UUID.fromString(id), name);
            } catch (RuntimeException e) {
                LOGGER.warn("Unreadable stored player name {}: {}", id, record);
            }
        });
    }

    Optional<String> get(UUID player) { return Optional.ofNullable(names.get(player)); }

    /** A name the player really has now: replaces the stored one, saved if it changed. */
    void remember(UUID player, String name) {
        if (name == null || name.isBlank()) return;
        String before = names.put(player, name);
        if (!name.equals(before)) save(player, name);
    }

    /** A name seen in other data: kept only if no name is known yet. */
    void hint(UUID player, String name) {
        if (player == null || name == null || name.isBlank()) return;
        if (names.putIfAbsent(player, name) == null) save(player, name);
    }

    private void save(UUID player, String name) {
        JsonObject record = new JsonObject();
        record.addProperty("name", name);
        saves.put(COLLECTION, player.toString(), record);
    }
}
