package com.zerog.neoessentials.economy;

import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.authlib.GameProfile;
import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

public class EconomyPlayerUtil {
    // Lookup online player by name
    public static Optional<ServerPlayer> getOnlinePlayer(MinecraftServer server, String name) {
        return server.getPlayerList().getPlayers().stream()
            .filter(p -> p.getGameProfile().name().equalsIgnoreCase(name))
            .findFirst();
    }

    // Lookup UUID by name (online or offline)
    public static Optional<UUID> getUUIDByName(MinecraftServer server, String name) {
        // Try online first
        Optional<ServerPlayer> online = getOnlinePlayer(server, name);
        if (online.isPresent()) return Optional.of(online.get().getUUID());
        // Try offline (GameProfile cache) - only trust a cache hit that matches the
        // requested name exactly, since a cache miss for a never-seen name gets backfilled
        // below rather than through the profile cache's own fallback.
        net.minecraft.server.players.NameAndId profile = server.services().nameToIdCache().get(name).orElse(null);
        if (profile != null && profile.name().equals(name)) {
            return Optional.of(profile.id());
        }
        // Never-seen player on an offline-mode server: compute the same deterministic
        // offline UUID vanilla assigns at real login time (exact-case name), instead of
        // relying on the name-to-id cache's cache-miss path, which folds the name before
        // generating a profile and so can produce a UUID that never matches the UUID
        // the player actually gets once they connect for real.
        if (!server.usesAuthentication()) {
            return Optional.of(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)));
        }
        return Optional.empty();
    }
}
