package com.zerog.neoessentials.util;

import com.mojang.authlib.GameProfile;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;

/** Finds a player's UUID by name, online or not. */
public final class PlayerLookup {
    private PlayerLookup() {}

    public static Optional<ServerPlayer> online(MinecraftServer server, String name) {
        return server.getPlayerList().getPlayers().stream()
            .filter(p -> p.getGameProfile().getName().equalsIgnoreCase(name))
            .findFirst();
    }

    /**
     * The online player, else the profile cache (exact name only), else on an offline-mode server
     * the UUID vanilla gives that exact name when it joins.
     */
    public static Optional<UUID> uuid(MinecraftServer server, String name) {
        Optional<ServerPlayer> online = online(server, name);
        if (online.isPresent()) return Optional.of(online.get().getUUID());
        var cache = server.getProfileCache();
        GameProfile profile = cache == null ? null : cache.get(name).orElse(null);
        if (profile != null && profile.getName().equals(name)) return Optional.of(profile.getId());
        if (!server.usesAuthentication()) {
            return Optional.of(UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8)));
        }
        return Optional.empty();
    }
}
