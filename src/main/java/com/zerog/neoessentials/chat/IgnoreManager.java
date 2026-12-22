package com.zerog.neoessentials.chat;

import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.storage.BackgroundLoad;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.util.ResourceUtil;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;

/**
 * Player ignore lists, used by chat, {@code /msg}, {@code /reply}, mail and {@code /pay}.
 *
 * <p>Asking never reads storage. The lists are read off the server thread from
 * {@link #startLoading()} at server start, and read again every 30 seconds until that works. Before
 * then (or while the database is down at start) nobody is ignored yet, and the log says so; a
 * change made meanwhile is kept and saved on top of the stored list once it is read. See
 * {@link IgnoreLists}.
 */
public class IgnoreManager {
    private static volatile IgnoreLists lists;
    private static volatile BackgroundLoad loading;

    private IgnoreManager() {}

    private static IgnoreLists lists() {
        IgnoreLists l = lists;
        if (l == null) {
            synchronized (IgnoreManager.class) {
                if (lists == null) {
                    lists = new IgnoreLists(StorageManager.getInstance().getStore(),
                        ResourceUtil.getDataFile("chat/ignore_lists.json"),
                        () -> ConfigManager.getInstance().isStorageAutoMigrateEnabled());
                }
                l = lists;
            }
        }
        return l;
    }

    /** Reads the stored lists off the server thread. Call at server start; later calls do nothing. */
    public static synchronized void startLoading() {
        IgnoreLists l = lists();
        if (loading != null || l.loaded()) return;
        loading = BackgroundLoad.start("the ignore lists (" + IgnoreLists.COLLECTION + ")",
            "Until then nobody counts as ignored, and /ignore changes are kept and saved once the lists are read.", l::load);
    }

    /** Stops trying to read, when the server stops. */
    public static synchronized void stopLoading() {
        if (loading != null) loading.cancel();
        loading = null;
    }

    // ── Public API ────────────────────────────────────────────────────────────

    public static void ignore(ServerPlayer player, String targetName) {
        lists().ignore(player.getName().getString(), targetName);
    }

    public static void unignore(ServerPlayer player, String targetName) {
        lists().unignore(player.getName().getString(), targetName);
    }

    public static boolean isIgnoring(ServerPlayer player, ServerPlayer target) {
        return lists().isIgnoring(player.getName().getString(), target.getName().getString());
    }

    /** Whether a player is ignoring another player, by name. */
    public static boolean isIgnoring(ServerPlayer player, String targetName) {
        return lists().isIgnoring(player.getName().getString(), targetName);
    }

    /** The names a player ignores, lower case. */
    @SuppressWarnings("unused")
    public static Set<String> getIgnoreList(ServerPlayer player) {
        return lists().list(player.getName().getString());
    }

    /**
     * Ignore lists outlive sessions, so there is nothing to clean up when a player leaves. Kept
     * for callers of the old API.
     */
    @SuppressWarnings("unused")
    public static void cleanupPlayer(ServerPlayer ignoredPlayer) {
        // Deliberately empty: removing anything here would lose the player's list.
    }
}
