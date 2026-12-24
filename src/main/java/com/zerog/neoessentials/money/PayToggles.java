package com.zerog.neoessentials.money;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.storage.StoreReadException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Who accepts payments from other players ({@code /paytoggle}), stored as {@code bank_pay_toggles},
 * and who wants {@code /pay} to ask before it pays ({@code /payconfirmtoggle}), stored as
 * {@code bank_pay_confirm}. A player who never chose gets {@code bank.json}'s
 * {@code pay.confirm.byDefault}, which is off unless the owner turns it on, so {@code /pay} pays at
 * once as it always did.
 */
public final class PayToggles {
    private static final Logger LOGGER = LoggerFactory.getLogger(PayToggles.class);
    static final String COLLECTION = "bank_pay_toggles";
    static final String CONFIRM_COLLECTION = "bank_pay_confirm";

    private final Map<UUID, Boolean> accepts = new ConcurrentHashMap<>();
    private final Map<UUID, Boolean> confirms = new ConcurrentHashMap<>();
    private final Saves saves;
    private volatile boolean byDefault;
    private volatile boolean confirmByDefault;

    /** @throws StoreReadException if the stored toggles could not be read; the economy must not run on guesses */
    PayToggles(Saves saves, boolean byDefault, boolean confirmByDefault) throws StoreReadException {
        this.saves = saves;
        this.byDefault = byDefault;
        this.confirmByDefault = confirmByDefault;
        saves.store().readAll(COLLECTION).forEach((id, record) -> {
            try {
                accepts.put(UUID.fromString(id), record.get("accepts").getAsBoolean());
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable pay toggle {}: {}. That player gets the default.", id, record);
            }
        });
        saves.store().readAll(CONFIRM_COLLECTION).forEach((id, record) -> {
            try {
                confirms.put(UUID.fromString(id), record.get("confirm").getAsBoolean());
            } catch (RuntimeException e) {
                LOGGER.error("Unreadable pay confirmation setting {}: {}. That player gets the default.", id, record);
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

    /** Whether {@code /pay} asks this player to confirm before it pays: their own choice, else the server's default. */
    public boolean confirms(UUID player) { return confirms.getOrDefault(player, confirmByDefault); }

    void confirmDefaultTo(boolean confirm) { confirmByDefault = confirm; }

    public void setConfirms(UUID player, boolean confirm) {
        confirms.put(player, confirm);
        JsonObject record = new JsonObject();
        record.addProperty("confirm", confirm);
        saves.put(CONFIRM_COLLECTION, player.toString(), record);
    }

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
