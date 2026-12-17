package com.zerog.neoessentials.shop;

import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The second click for costly buys ({@code shop.confirmAbove}): the first click only asks, the
 * same click again within five seconds buys. The key names exactly what is bought, so a click on
 * something else does not count as the confirmation.
 */
final class Confirmations {
    static final long WINDOW_MS = 5000;

    private record Asked(String key, long until) {}

    private final Map<UUID, Asked> asked = new ConcurrentHashMap<>();

    /** True to go ahead; false when this click only asked. */
    boolean confirmed(UUID player, String key, long now) {
        Asked before = asked.get(player);
        if (before != null && before.key().equals(key) && now <= before.until()) {
            asked.remove(player);
            return true;
        }
        asked.put(player, new Asked(key, now + WINDOW_MS));
        return false;
    }

    void forget(UUID player) { asked.remove(player); }
}
