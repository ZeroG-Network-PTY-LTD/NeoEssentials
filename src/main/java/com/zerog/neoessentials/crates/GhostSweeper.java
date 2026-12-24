package com.zerog.neoessentials.crates;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.UUID;

/**
 * Sweeps display copies out of the inventories of players looking at a crate screen, a few times
 * a second, and for four seconds after it closes: a copy made just before closing can arrive a
 * moment later. Server thread only.
 */
public final class GhostSweeper {
    private static final int EVERY_TICKS = 5;
    private static final int AFTER_CLOSE_TICKS = 80;
    /** Player to the tick count until which they are swept; {@code Integer.MAX_VALUE} while a screen is open. */
    private static final Map<UUID, Integer> watched = new HashMap<>();
    private static int now;

    private GhostSweeper() {}

    public static void opened(ServerPlayer player) { watched.put(player.getUUID(), Integer.MAX_VALUE); }

    public static void closed(ServerPlayer player) {
        CrateItems.sweep(player);
        watched.put(player.getUUID(), now + AFTER_CLOSE_TICKS);
    }

    static void tick(MinecraftServer server) {
        now++;
        if (now % EVERY_TICKS != 0 || watched.isEmpty()) return;
        for (Iterator<Map.Entry<UUID, Integer>> it = watched.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Integer> e = it.next();
            ServerPlayer player = server.getPlayerList().getPlayer(e.getKey());
            if (player == null || e.getValue() < now) {
                it.remove();
                continue;
            }
            CrateItems.sweep(player);
        }
    }
}
