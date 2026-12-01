package com.zerog.neoessentials.permissions;

import java.lang.reflect.Method;
import java.util.UUID;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Adapter for Bukkit/Sponge/Mohist permission systems using reflection.
 * Supports hybrid servers without hard dependencies.
 */
public class BukkitSpongeAdapter implements ExternalPermissionAdapter {
    private static final Logger LOGGER = LoggerFactory.getLogger(BukkitSpongeAdapter.class);
    private final boolean available;
    private Object pluginManager;
    private Class<?> pluginManagerClass;
    private boolean isBukkit;
    private boolean isSponge;

    // Reflective Class/Method lookups resolved ONCE here in the constructor and cached as
    // fields, instead of re-running Class.forName()+getMethod() on every single
    // hasPermission() call like the previous implementation did - matching the sibling
    // adapters (LuckPermsAdapter, FtbRanksAdapter), which resolve their Class/Method objects
    // once up front too.
    private Class<?> bukkitClass;
    private Method bukkitGetPlayerMethod;
    private Method bukkitHasPermissionMethod;

    private Class<?> spongeClass;
    private Method spongeServerMethod;
    private Method spongePlayerMethod;
    private Method spongeSubjectMethod;
    private Method spongeHasPermissionMethod;

    public BukkitSpongeAdapter() {
        boolean found = false;
        try {
            // Try Bukkit
            bukkitClass = Class.forName("org.bukkit.Bukkit");
            pluginManager = bukkitClass.getMethod("getPluginManager").invoke(null);
            pluginManagerClass = Class.forName("org.bukkit.plugin.PluginManager");
            bukkitGetPlayerMethod = bukkitClass.getMethod("getPlayer", UUID.class);
            // Bukkit.getPlayer(UUID) is declared to return the org.bukkit.entity.Player
            // interface, so hasPermission can be resolved from that interface type directly -
            // no need for the actual (server-implementation-specific) runtime class of the
            // returned object.
            Class<?> bukkitPlayerClass = Class.forName("org.bukkit.entity.Player");
            bukkitHasPermissionMethod = bukkitPlayerClass.getMethod("hasPermission", String.class);
            isBukkit = true;
            found = true;
            NeoLog.info(LOGGER, LogCategory.PERMISSIONS, "Bukkit API detected for permissions.");
        } catch (Exception e) {
            // Not Bukkit, try Sponge
            NeoLog.debug(LOGGER, LogCategory.PERMISSIONS, "Bukkit API not present, probing for Sponge", e);
            try {
                spongeClass = Class.forName("org.spongepowered.api.Sponge");
                spongeServerMethod = spongeClass.getMethod("server");
                pluginManager = spongeServerMethod.invoke(null);
                pluginManagerClass = Class.forName("org.spongepowered.api.Server");
                spongePlayerMethod = pluginManagerClass.getMethod("player", UUID.class);
                Class<?> spongePlayerClass = Class.forName("org.spongepowered.api.entity.living.player.server.ServerPlayer");
                spongeSubjectMethod = spongePlayerClass.getMethod("subject");
                Class<?> spongeSubjectClass = Class.forName("org.spongepowered.api.service.permission.Subject");
                spongeHasPermissionMethod = spongeSubjectClass.getMethod("hasPermission", String.class);
                isSponge = true;
                found = true;
                NeoLog.info(LOGGER, LogCategory.PERMISSIONS, "Sponge API detected for permissions.");
            } catch (Exception ignored) {
                // Not Sponge
                NeoLog.debug(LOGGER, LogCategory.PERMISSIONS, "Sponge API not present either — Bukkit/Sponge adapter unavailable", ignored);
            }
        }
        available = found;
    }

    @Override
    public boolean hasPermission(UUID uuid, String permission) {
        if (!available) return false;
        try {
            if (isBukkit) {
                // Bukkit: get player by UUID, then hasPermission
                Object player = bukkitGetPlayerMethod.invoke(null, uuid);
                if (player != null) {
                    boolean result = (boolean) bukkitHasPermissionMethod.invoke(player, permission);
                    NeoLog.debug(LOGGER, LogCategory.PERMISSIONS, "Bukkit permission check: player={}, permission={}, result={}", uuid, permission, result);
                    return result;
                }
            } else if (isSponge) {
                // Sponge: get player by UUID, then hasPermission
                Object server = pluginManager;
                Object player = spongePlayerMethod.invoke(server, uuid);
                if (player != null) {
                    Object subject = spongeSubjectMethod.invoke(player);
                    boolean result = (boolean) spongeHasPermissionMethod.invoke(subject, permission);
                    NeoLog.debug(LOGGER, LogCategory.PERMISSIONS, "Sponge permission check: player={}, permission={}, result={}", uuid, permission, result);
                    return result;
                }
            }
        } catch (Exception e) {
            NeoLog.error(LOGGER, LogCategory.PERMISSIONS, "Failed to check Bukkit/Sponge permission for player {} / {}", uuid, permission, e);
        }
        return false;
    }

    @Override
    public String getPrefix(UUID uuid) {
        // Not implemented for Bukkit/Sponge by default
        return null;
    }

    @Override
    public String getSuffix(UUID uuid) {
        // Not implemented for Bukkit/Sponge by default
        return null;
    }

    @Override
    public void reload() {
        // No-op
    }

    @Override
    public String getName() {
        return isBukkit ? "Bukkit" : (isSponge ? "Sponge" : "Unknown");
    }

    @Override
    public boolean isAvailable() {
        return available;
    }
}
