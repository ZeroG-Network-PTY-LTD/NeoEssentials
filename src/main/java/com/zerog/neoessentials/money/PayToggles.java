package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Who accepts payments from other players ({@code /paytoggle}). Stored as {@code bank_pay_toggles}. */
public final class PayToggles {
    private static final Logger LOGGER = LoggerFactory.getLogger(PayToggles.class);
    static final String COLLECTION = "bank_pay_toggles";

    private final Map<UUID, Boolean> accepts = new ConcurrentHashMap<>();
    private final Saves saves;
    private volatile boolean byDefault;

    /** @throws StoreReadException if the stored toggles could not be read; the economy must not run on guesses */
    PayToggles(Saves saves, boolean byDefault) throws StoreReadException {
        this.saves = saves;
        this.byDefault = byDefault;
        saves.store().readAll(COLLECTION).forEach((id, record) -> {
            try {
                accepts.put(UUID.fromString(id), record.get("accepts").getAsBoolean());
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable pay toggle {}: {}. That player gets the default.", id, record);
            }
        });
    }

    public boolean accepts(UUID player) { return accepts.getOrDefault(player, byDefault); }

    public void set(UUID player, boolean accept) {
        accepts.put(player, accept);
        JsonObject record = new JsonObject();
        record.addProperty("accepts", accept);
        saves.put(COLLECTION, player.toString(), record);
    }

    void defaultTo(boolean accept) { byDefault = accept; }

    /** Brings in old toggles, keeping any that already exist here. */
    int importOld(Map<UUID, Boolean> old) {
        int added = 0;
        for (Map.Entry<UUID, Boolean> e : old.entrySet()) {
            if (accepts.containsKey(e.getKey())) continue;
            set(e.getKey(), e.getValue());
            added++;
        }
        return added;
    }
}
