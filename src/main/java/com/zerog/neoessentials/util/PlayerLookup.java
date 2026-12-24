package com.zerog.neoessentials.util;

import net.minecraft.server.players.NameAndId;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.nio.charset.StandardCharsets;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;

/** Finds a player's UUID by name, online or not. */
public final class PlayerLookup {
    private PlayerLookup() {}

    /** A name and UUID pair as the online list or the profile cache knows it. */
    record Known(String name, UUID id) {}

    public static Optional<ServerPlayer> online(MinecraftServer server, String name) {
        return server.getPlayerList().getPlayers().stream()
            .filter(p -> p.getGameProfile().name().equalsIgnoreCase(name))
            .findFirst();
    }

    /**
     * The online player, else the profile cache (exact name only), else on an offline-mode server
     * the UUID vanilla gives that exact name when it joins.
     */
    public static Optional<UUID> uuid(MinecraftServer server, String name) {
        var cache = server.services().nameToIdCache();
        return uuid(name,
            typed -> online(server, typed).map(p -> new Known(p.getGameProfile().name(), p.getUUID())),
            typed -> {
                NameAndId profile = cache == null ? null : cache.get(typed).orElse(null);
                return profile == null ? Optional.empty() : Optional.of(new Known(profile.name(), profile.id()));
            },
            server.usesAuthentication());
    }

    /**
     * The rules of {@link #uuid(MinecraftServer, String)}, without a server.
     *
     * <p>The profile cache counts only for the exact name. On an offline-mode server, vanilla's
     * cache makes up a profile for any name it does not know, from the name in lower case. That
     * profile's UUID is not the one the player gets when they join with their real name.
     */
    static Optional<UUID> uuid(String name, Function<String, Optional<Known>> online,
                               Function<String, Optional<Known>> cache, boolean authenticated) {
        Optional<Known> player = online.apply(name);
        if (player.isPresent()) return Optional.of(player.get().id());
        Optional<Known> cached = cache.apply(name);
        if (cached.isPresent() && name.equals(cached.get().name())) return Optional.of(cached.get().id());
        if (!authenticated) return Optional.of(offlineUuid(name));
        return Optional.empty();
    }

    /** The UUID an offline-mode server gives a player who joins with exactly this name. */
    public static UUID offlineUuid(String name) {
        return UUID.nameUUIDFromBytes(("OfflinePlayer:" + name).getBytes(StandardCharsets.UTF_8));
    }
}
