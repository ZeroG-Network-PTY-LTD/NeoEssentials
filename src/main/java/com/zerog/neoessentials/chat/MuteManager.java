package com.zerog.neoessentials.chat;

import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.storage.BackgroundLoad;
import com.zerog.neoessentials.storage.StorageManager;
import com.zerog.neoessentials.util.ResourceUtil;
import net.minecraft.server.level.ServerPlayer;

import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * Muted players and IP addresses: permanent and timed mutes, with a reason, who muted, a history
 * per player or IP, and who lifted a mute, like {@link com.zerog.neoessentials.moderation.BanManager}.
 *
 * <p>Stored through {@link StorageManager}: one record per mute in {@code mutes} or
 * {@code ip_mutes}, keyed by the mute's id, with {@code active} telling a current mute from an
 * archived (expired or lifted) one. The old four JSON files are imported once into an empty store.
 *
 * <p>Asking never reads storage, so chat never waits for a database. The stored mutes are read
 * off the server thread from {@link #startLoading()} at server start, and read again every 30
 * seconds until that works. Until then only mutes made since the start count, and the log says so.
 * See {@link MuteBook}.
 */
public class MuteManager {
    /** A single mute (or IP-mute) record. */
    public static class MuteEntry {
        public String id;
        public String target; // lowercase player name, or IP address for IP mutes
        public String reason;
        public String mutedBy;
        public long muteTime;
        public long expireTime; // 0 = permanent
        public boolean active = true;
        public String unmutedBy;
        public long unmutedAt;

        public MuteEntry(String target, String reason, String mutedBy) {
            this.id = UUID.randomUUID().toString();
            this.target = target;
            this.reason = reason;
            this.mutedBy = mutedBy;
            this.muteTime = System.currentTimeMillis();
            this.expireTime = 0;
        }

        public boolean isExpired() {
            return expireTime > 0 && System.currentTimeMillis() > expireTime;
        }
    }

    private static volatile MuteBook book;
    private static volatile BackgroundLoad loading;

    private MuteManager() {}

    private static MuteBook book() {
        MuteBook b = book;
        if (b == null) {
            synchronized (MuteManager.class) {
                if (book == null) {
                    book = new MuteBook(StorageManager.getInstance().getStore(),
                        name -> ResourceUtil.getDataFile("moderation/" + name),
                        () -> ConfigManager.getInstance().isStorageAutoMigrateEnabled());
                }
                b = book;
            }
        }
        return b;
    }

    /** Reads the stored mutes off the server thread. Call at server start; later calls do nothing. */
    public static synchronized void startLoading() {
        MuteBook b = book();
        if (loading != null || b.loaded()) return;
        loading = BackgroundLoad.start("the mutes (" + MuteBook.PLAYER_COLLECTION + ", " + MuteBook.IP_COLLECTION + ")",
            "Until then only mutes made since the start count; a mute lifted meanwhile is applied once they are read.", b::load);
    }

    /** Stops trying to read, when the server stops. */
    public static synchronized void stopLoading() {
        if (loading != null) loading.cancel();
        loading = null;
    }

    // ── Public API — players ──────────────────────────────────────────────────

    /** All currently active muted player names (lowercase). Expired timed mutes are left out. */
    public static Set<String> getMutedPlayers() {
        return book().mutedPlayers();
    }

    /** Permanently mute a player by name, with no reason/staff attribution recorded. */
    public static void mute(String targetName) {
        mute(targetName, 0L);
    }

    /**
     * Mute a player with an optional duration, with no reason/staff attribution recorded.
     *
     * @param targetName player name (case-insensitive)
     * @param durationMillis 0 for permanent, positive for timed mute
     */
    public static void mute(String targetName, long durationMillis) {
        mute(targetName, null, null, durationMillis);
    }

    /**
     * Mute a player with a reason and staff attribution.
     *
     * @param targetName player name (case-insensitive)
     * @param reason why they were muted, or {@code null}
     * @param mutedBy staff username (or "Console"), or {@code null} if unknown
     * @param durationMillis 0 for permanent, positive for timed mute
     */
    public static void mute(String targetName, String reason, String mutedBy, long durationMillis) {
        book().mute(targetName, reason, mutedBy, durationMillis);
    }

    /** Unmute a player with no reversal attribution recorded. */
    public static void unmute(String targetName) {
        unmute(targetName, null);
    }

    /** Unmute a player, archiving the reversed mute with who lifted it and when. */
    public static void unmute(String targetName, String unmutedBy) {
        book().unmute(targetName, unmutedBy);
    }

    public static boolean isMuted(ServerPlayer player) {
        return isMuted(player.getName().getString());
    }

    public static boolean isMuted(String playerName) {
        return book().player(playerName) != null;
    }

    /** The expiry time (ms) of a player's mute: -1 if not muted, 0 if permanent. */
    @SuppressWarnings("unused")
    public static long getMuteExpiry(String playerName) {
        MuteEntry entry = book().player(playerName);
        return entry == null ? -1L : entry.expireTime;
    }

    /** The active mute entry for a player, or {@code null} if not muted (handles expiry). */
    @SuppressWarnings("unused")
    public static MuteEntry getMuteEntry(String playerName) {
        return book().player(playerName);
    }

    /** A player's active mute, if any, and every archived (expired or lifted) one, newest first. */
    public static List<MuteEntry> getMuteHistory(String playerName) {
        return book().playerHistory(playerName);
    }

    /** Every archived (no longer active) mute of every player, for the dashboard. */
    public static List<MuteEntry> getAllMuteHistory() {
        return book().allPlayerHistory();
    }

    // ── Public API — IP mutes ────────────────────────────────────────────────

    public static void muteIP(String ipAddress, String reason, String mutedBy, long durationMillis) {
        book().muteIp(ipAddress, reason, mutedBy, durationMillis);
    }

    public static void unmuteIP(String ipAddress, String unmutedBy) {
        book().unmuteIp(ipAddress, unmutedBy);
    }

    public static boolean isIPMuted(String ipAddress) {
        return book().ip(ipAddress) != null;
    }

    public static List<MuteEntry> getAllIPMutes() {
        return book().activeIps();
    }

    public static List<MuteEntry> getIPMuteHistory(String ipAddress) {
        return book().ipHistory(ipAddress);
    }
}
