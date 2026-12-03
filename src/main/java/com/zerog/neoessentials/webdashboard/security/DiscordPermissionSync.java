package com.zerog.neoessentials.webdashboard.security;

import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Map;

/**
 * Service for synchronizing permissions from Discord roles
 */
public class DiscordPermissionSync {
    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordPermissionSync.class);
    private static DiscordPermissionSync INSTANCE;
    
    private boolean enabled = true;
    private DiscordAuthConfig authConfig;
    
    private DiscordPermissionSync() {
        // Load Discord auth config for role mappings
        this.authConfig = DiscordAuthConfig.load();
    }
    
    public static DiscordPermissionSync getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new DiscordPermissionSync();
        }
        return INSTANCE;
    }
    
    public boolean isEnabled() {
        return enabled;
    }
    
    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }
    
    /**
     * Sync permissions for a player based on their Discord roles
     */
    public SyncResult syncPlayerPermissions(ServerPlayer player) {
        if (!enabled) {
            return new SyncResult(false, "Permission sync is disabled", 0);
        }
        
        try {
            // Check if Discord integration is available
            if (!DiscordAuthProvider.getInstance().isAvailable()) {
                return new SyncResult(false, "Discord bot not ready", 0);
            }
            
            // Get Discord user for this player
            DiscordAuthProvider provider = DiscordAuthProvider.getInstance();
            DiscordUser discordUser = provider.getLinkedAccountByUuid(player.getUUID());
            
            if (discordUser == null || !discordUser.isLinked()) {
                return new SyncResult(false, "Player not linked to Discord", 0);
            }
            
            // Sync permissions based on Discord roles
            int permissionsGranted = 0;
            com.zerog.neoessentials.permissions.PermissionManager permManager = com.zerog.neoessentials.api.permissions.PermissionAPI.getManager();

            // This writes Discord-role mappings straight to the INTERNAL PermissionUser's
            // group — there's no generic "set the active external adapter's group" operation
            // to call instead, so unlike other PermissionAPI.getManager() consumers this can't
            // just be swapped for an adapter-aware call. When an external adapter (LuckPerms/
            // FTB Ranks) is active, permManager is null and this used to fall through into the
            // loop below, NPE on the first getUser() call, and get caught by the generic
            // catch-all at the bottom of this method as an unhelpful "Error: null" — fail fast
            // here instead with a message that actually explains what to do.
            if (permManager == null) {
                NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD,
                    "Discord permission sync skipped for {} — an external permission adapter is active; manage group membership there instead.",
                    player.getName().getString());
                return new SyncResult(false, "External permissions plugin (LuckPerms/FTB Ranks) is active — manage this player's group there instead.", 0);
            }

            // Resolve a single deterministic "winning" Discord role before touching the
            // permission group, instead of looping over every mapped role and letting
            // setGroup() calls overwrite each other in whatever (unordered) order
            // discordUser.getDiscordRoles() happens to iterate in. This mirrors the exact
            // ordinal-priority logic DiscordAuthConfig.getHighestRole() uses for web-dashboard
            // login, so in-game group sync and dashboard role resolution agree on which Discord
            // role "wins" when a player has multiple mapped roles.
            String winningDiscordRole = null;
            User.Role winningMappedRole = null;
            if (authConfig != null) {
                for (String role : discordUser.getDiscordRoles()) {
                    User.Role mappedRole = authConfig.mapDiscordRole(role);
                    if (winningMappedRole == null || mappedRole.ordinal() > winningMappedRole.ordinal()) {
                        winningMappedRole = mappedRole;
                        winningDiscordRole = role;
                    }
                }
            }

            if (winningDiscordRole != null) {
                // Map the single winning Discord role to a permission group
                String permissionGroup = mapDiscordRoleToPermissionGroup(winningDiscordRole);

                if (permissionGroup != null && !permissionGroup.isEmpty()) {
                    NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Granting permission group '{}' to player {} based on Discord role '{}'",
                                permissionGroup, player.getName().getString(), winningDiscordRole);

                    // Get or create the user and set their group
                    com.zerog.neoessentials.permissions.PermissionUser user = permManager.getUser(player.getUUID());
                    if (user != null) {
                        user.setGroup(permissionGroup);
                        permissionsGranted++;

                        // Save the permission changes
                        try {
                            com.zerog.neoessentials.permissions.PermissionStorage.save(permManager);
                        } catch (Exception saveEx) {
                            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to save permission changes for player " + player.getName().getString(), saveEx);
                        }
                    }
                } else {
                    NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "No permission mapping for Discord role: {}", winningDiscordRole);
                }
            }

            return new SyncResult(true, "Permissions synced successfully", permissionsGranted);

        } catch (Exception e) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Error syncing permissions for player " + player.getName().getString(), e);
            return new SyncResult(false, "Error: " + e.getMessage(), 0);
        }
    }
    
    /**
     * Maps a Discord role name or ID to a permission group name.
     * First checks DiscordAuthConfig for custom mappings, then falls back to basic mappings.
     * 
     * @param discordRole The Discord role name or ID
     * @return The permission group name, or null if no mapping exists
     */
    private String mapDiscordRoleToPermissionGroup(String discordRole) {
        if (discordRole == null || discordRole.isEmpty()) {
            return null;
        }
        
        // Load custom role mappings from DiscordAuthConfig
        if (authConfig != null && authConfig.isPermissionSyncEnabled()) {
            Map<String, java.util.List<String>> permissionMappings = authConfig.getPermissionMappings();
            
            // Check if this Discord role (ID or name) has a custom permission mapping
            if (permissionMappings.containsKey(discordRole)) {
                java.util.List<String> permissions = permissionMappings.get(discordRole);
                // For now, we treat the first permission as a group name
                // In the future, this could be extended to grant multiple individual permissions
                if (permissions != null && !permissions.isEmpty()) {
                    String mappedGroup = permissions.get(0);
                    NeoLog.debug(LOGGER, LogCategory.WEB_DASHBOARD, "Found custom role mapping: Discord role '{}' -> permission group '{}'", discordRole, mappedGroup);
                    return mappedGroup;
                }
            }
        }
        
        // Fallback to basic role mappings (case-insensitive name matching)
        String roleLower = discordRole.toLowerCase();
        
        // Map common Discord role names to permission groups
        if (roleLower.contains("admin") || roleLower.contains("administrator")) {
            return "admin";
        } else if (roleLower.contains("moderator") || roleLower.contains("mod")) {
            return "moderator";
        } else if (roleLower.contains("helper") || roleLower.contains("support")) {
            return "helper";
        } else if (roleLower.contains("vip") || roleLower.contains("premium")) {
            return "vip";
        } else if (roleLower.contains("member") || roleLower.contains("player")) {
            return "default";
        }
        
        return null; // No mapping found
    }
    
    /**
     * Reload the Discord auth config (useful after config changes)
     */
    public void reloadConfig() {
        this.authConfig = DiscordAuthConfig.load();
        NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "Discord auth config reloaded for permission sync");
    }
    
    /**
     * Result of a permission sync operation
     */
    public static class SyncResult {
        private final boolean success;
        private final String message;
        private final int permissionsGranted;
        
        public SyncResult(boolean success, String message, int permissionsGranted) {
            this.success = success;
            this.message = message;
            this.permissionsGranted = permissionsGranted;
        }
        
        public boolean isSuccess() {
            return success;
        }
        
        public String getMessage() {
            return message;
        }
        
        public int getPermissionsGranted() {
            return permissionsGranted;
        }
    }
}
