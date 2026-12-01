package com.zerog.neoessentials.teleportation;

import com.google.gson.JsonObject;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import com.zerog.neoessentials.util.PlayerDataStore;
import com.zerog.neoessentials.util.PlayerDataMigration;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Manages player home locations with creation, deletion, listing, and teleportation.
 *
 * <p>Now uses per-player data storage for better performance and scalability:</p>
 * <pre>
 * config/neoessentials/playerdata/homes/
 * ├── {uuid1}.json  (Player 1's homes)
 * ├── {uuid2}.json  (Player 2's homes)
 * └── {uuid3}.json  (Player 3's homes)
 * </pre>
 */
@SuppressWarnings("unused") // Public API class with many getters/setters
public class HomeManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(HomeManager.class);
    private static final String HOMES_FILE = "homes.json"; // Legacy file (for migration)

    // Singleton pattern
    private static class SingletonHolder {
        private static final HomeManager INSTANCE = new HomeManager();
    }

    public static HomeManager getInstance() {
        return SingletonHolder.INSTANCE;
    }

    // NEW: Per-player data storage
    private final PlayerDataStore playerDataStore;

    // In-memory cache for quick lookups (UUID -> homes map)
    private final Map<UUID, Map<String, TeleportLocation>> playerHomes = new ConcurrentHashMap<>();

    // Configuration
    private int maxHomesPerPlayer = 5;
    private int homeSetCooldownSeconds = 0;
    private int homeTeleportCooldownSeconds = 0;
    private int homeDeleteCooldownSeconds = 0;

    // Cooldown tracking: player UUID -> last setHome time (ms)
    private final Map<UUID, Long> lastHomeSetTimestamps = new ConcurrentHashMap<>();
    // Cooldown tracking: player UUID -> last home teleport time (ms)
    private final Map<UUID, Long> lastHomeTeleportTimestamps = new ConcurrentHashMap<>();
    // Cooldown tracking: player UUID -> last home delete time (ms)
    private final Map<UUID, Long> lastHomeDeleteTimestamps = new ConcurrentHashMap<>();

    /**
     * Returns the maximum number of homes allowed for a player, considering permissions.
     * If the player has the permission node neoessentials.home.<amount>, that value is used if higher than config.
     */
    public int getMaxHomesForPlayer(ServerPlayer player) {
        int configMax = this.maxHomesPerPlayer;
        int permMax = -1;
        // Check for permissions neoessentials.home.<amount> from high to low (e.g., 100 down to 1)
        for (int i = 100; i >= 1; i--) {
            String perm = "neoessentials.home." + i;
            if (com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(player.getUUID(), perm)) {
                permMax = i;
                break;
            }
        }
        // Return the higher value between permission-based and config-based limits
        return Math.max(permMax, configMax);
    }
    private boolean allowOverworldOnly = false;
    private boolean allowCrossDimensionHomes = true;
    private boolean requireSafeLocations = true;
    private int teleportDelay = 3; // seconds

    private HomeManager() {
        // Initialize per-player data store
        this.playerDataStore = new PlayerDataStore("homes");

        // Perform migration from old homes.json if needed
        if (PlayerDataMigration.needsMigration(HOMES_FILE)) {
            NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Migrating homes from old storage format...");
            PlayerDataMigration.migrateToPlayerData(HOMES_FILE, "homes");
        }

        loadConfig();
    }

    /**
     * Load configuration values from config file
     */
    private void loadConfig() {
        try {
            com.zerog.neoessentials.config.ConfigManager configManager = com.zerog.neoessentials.config.ConfigManager.getInstance();
            boolean safe = true;
            int maxHomes = 5;
            int setCooldown = 0;
            int tpCooldown = 0;
            int delCooldown = 0;
            if (configManager != null) {
                JsonObject config = configManager.getConfig(com.zerog.neoessentials.config.ConfigManager.MAIN_CONFIG);
                if (config.has("teleportation")) {
                    JsonObject tp = config.getAsJsonObject("teleportation");
                    if (tp.has("homeSettings")) {
                        JsonObject homeSettings = tp.getAsJsonObject("homeSettings");
                        // Accept both "enableHomeTeleportSafety" (canonical) and "enableHomeSafety" (alias)
                        if (homeSettings.has("enableHomeTeleportSafety")) {
                            safe = homeSettings.get("enableHomeTeleportSafety").getAsBoolean();
                        } else if (homeSettings.has("enableHomeSafety")) {
                            safe = homeSettings.get("enableHomeSafety").getAsBoolean();
                        }
                        if (homeSettings.has("maxHomes")) {
                            try {
                                maxHomes = homeSettings.get("maxHomes").getAsInt();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse homeSettings.maxHomes, using default", e);
                            }
                        }
                        if (homeSettings.has("allowCrossDimensionHomes")) {
                            try {
                                allowCrossDimensionHomes = homeSettings.get("allowCrossDimensionHomes").getAsBoolean();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse homeSettings.allowCrossDimensionHomes, using default", e);
                            }
                        }
                        if (homeSettings.has("homeSetCooldown")) {
                            try {
                                setCooldown = homeSettings.get("homeSetCooldown").getAsInt();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse homeSettings.homeSetCooldown, using default", e);
                            }
                        }
                        if (homeSettings.has("homeTeleportCooldown")) {
                            try {
                                tpCooldown = homeSettings.get("homeTeleportCooldown").getAsInt();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse homeSettings.homeTeleportCooldown, using default", e);
                            }
                        }
                        if (homeSettings.has("homeDeleteCooldown")) {
                            try {
                                delCooldown = homeSettings.get("homeDeleteCooldown").getAsInt();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse homeSettings.homeDeleteCooldown, using default", e);
                            }
                        }
                    }
                    // Read teleport delay (warmup) from generalSettings
                    if (tp.has("generalSettings")) {
                        JsonObject generalSettings = tp.getAsJsonObject("generalSettings");
                        if (generalSettings.has("teleportDelay")) {
                            try {
                                teleportDelay = generalSettings.get("teleportDelay").getAsInt();
                            } catch (Exception e) {
                                NeoLog.debug(LOGGER, com.zerog.neoessentials.logging.LogCategory.TELEPORTATION,
                                    "Failed to parse generalSettings.teleportDelay, using default", e);
                            }
                        }
                    }
                }
            }
            setRequireSafeLocations(safe);
            setMaxHomesPerPlayer(maxHomes);
            setHomeSetCooldownSeconds(setCooldown);
            setHomeTeleportCooldownSeconds(tpCooldown);
            setHomeDeleteCooldownSeconds(delCooldown);
            NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "[HomeManager] Config loaded — safetyCheck={}, maxHomes={}, warmup={}s, tpCooldown={}s, setCooldown={}s, delCooldown={}s, crossDimension={}",
                safe, maxHomes, teleportDelay, tpCooldown, setCooldown, delCooldown, allowCrossDimensionHomes);
        } catch (Exception e) {
            LOGGER.warn("Failed to load home config, using defaults: {}", e.getMessage());
        }
    }
    
    /**
     * Set a home for a player
     */
    public boolean setHome(ServerPlayer player, String homeName) {
        return setHome(player, homeName, null);
    }
    
    /**
     * Set a home for a player at a specific location
     */
    public boolean setHome(ServerPlayer player, String homeName, TeleportLocation customLocation) {
        UUID playerId = player.getUUID();

        // Always check config for safety at runtime
        boolean requireSafe = com.zerog.neoessentials.config.ConfigManager.getInstance().isHomeTeleportSafetyEnabled();
        NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "setHome request: player={} homeName={} requireSafe={}",
            player.getName().getString(), homeName, requireSafe);

        // Check set-home cooldown (read-only) — only actually consumed once the home genuinely
        // gets set (see below). Same fix as PayCommand/TeleportRequestManager's cooldown bugs
        // earlier this session: consuming it here unconditionally meant an invalid name, a
        // cross-dimension restriction, an unreachable safe spot, or the home limit all still
        // cost the player a full cooldown for a /sethome that never took effect.
        boolean bypassCooldown = com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.bypass.cooldown")
            || com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.home.bypass.cooldown");
        if (homeSetCooldownSeconds > 0 && !bypassCooldown) {
            Long lastSet = lastHomeSetTimestamps.get(playerId);
            if (lastSet != null) {
                long elapsed = (System.currentTimeMillis() - lastSet) / 1000L;
                if (elapsed < homeSetCooldownSeconds) {
                    long wait = homeSetCooldownSeconds - elapsed;
                    player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.cooldown", wait));
                    return false;
                }
            }
        }

        // Validate home name
        if (!isValidHomeName(homeName)) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.invalid_name", homeName));
            return false;
        }

        // Create location
        TeleportLocation location = customLocation != null ? customLocation : new TeleportLocation(player);

        // Check world restriction
        if (!allowCrossDimensionHomes && !isOverworld(location)) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.overworld_only"));
            return false;
        }

        // Check if location is safe (only enforce if safety is required)
        if (requireSafe) {
            if (!location.isSafe()) {
                TeleportLocation safeLocation = location.findSafeLocation();
                if (safeLocation == null) {
                    player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.unsafe_location"));
                    NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Unsafe sethome location for '{}', set blocked.", homeName);
                    return false;
                }
                location = safeLocation;
                NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Sethome '{}' moved to safe location.", homeName);
            }
        }
        // If safety is not required, allow teleportation to unsafe locations

        // ATOMIC: Set the home using computeIfAbsent + compute for atomic limit check
        int allowedHomes = getMaxHomesForPlayer(player);
        final TeleportLocation finalLocation = location;
        
        // Use compute to atomically check limit and add home
        boolean[] result = new boolean[2]; // [0] = success, [1] = isNew
        playerHomes.compute(playerId, (id, homes) -> {
            if (homes == null) {
                homes = new ConcurrentHashMap<>();
            }
            
            // Check limit atomically
            boolean isNew = !homes.containsKey(homeName);
            if (isNew && homes.size() >= allowedHomes) {
                // Limit exceeded - result[0] stays false
                return homes;
            }
            
            // Set the home
            homes.put(homeName, finalLocation);
            result[0] = true; // Success
            result[1] = isNew; // Track if new
            return homes;
        });
        
        if (!result[0]) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.limit_reached", allowedHomes));
            return false;
        }
        
        boolean isNew = result[1];

        // Home genuinely set — now commit the cooldown.
        if (homeSetCooldownSeconds > 0 && !bypassCooldown) {
            lastHomeSetTimestamps.put(playerId, System.currentTimeMillis());
        }

        // Save to file (per-player storage)
        savePlayerHomes(playerId);

        if (isNew) {
            player.sendSystemMessage(MessageUtil.success("commands.neoessentials.teleport.home.set", homeName, location.getLocationString()));
        } else {
            player.sendSystemMessage(MessageUtil.success("commands.neoessentials.teleport.home.updated", homeName, location.getLocationString()));
        }

        // Log home set/update if enabled in config
        if (com.zerog.neoessentials.config.ConfigManager.getInstance().isLogHomeActionsEnabled()) {
            NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Player {} {} home '{}' at {}", 
                player.getName().getString(), 
                isNew ? "set" : "updated", 
                homeName, 
                location.getLocationString());
        }

        return true;
    }
    
    /**
     * Delete a home for a player
     */
    public boolean deleteHome(ServerPlayer player, String homeName) {
        UUID playerId = player.getUUID();

        // Check delete-home cooldown (read-only) — only actually consumed once the home
        // genuinely gets deleted (see below); deleting a non-existent home no longer costs
        // the cooldown, same fix as setHome/teleportToHome above.
        if (homeDeleteCooldownSeconds > 0) {
            Long lastDelete = lastHomeDeleteTimestamps.get(playerId);
            if (lastDelete != null) {
                long elapsed = (System.currentTimeMillis() - lastDelete) / 1000L;
                if (elapsed < homeDeleteCooldownSeconds) {
                    long wait = homeDeleteCooldownSeconds - elapsed;
                    player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.delete_cooldown", wait));
                    return false;
                }
            }
        }

        // ATOMIC: Delete home using compute
        boolean[] deleted = {false};
        playerHomes.computeIfPresent(playerId, (id, homes) -> {
            if (homes.remove(homeName) != null) {
                deleted[0] = true;
                // Return null if empty to remove entry
                return homes.isEmpty() ? null : homes;
            }
            return homes;
        });

        if (!deleted[0]) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.not_found", homeName));
            return false;
        }

        // Home genuinely deleted — now commit the cooldown.
        if (homeDeleteCooldownSeconds > 0) {
            lastHomeDeleteTimestamps.put(playerId, System.currentTimeMillis());
        }

        // Save to file (per-player storage)
        savePlayerHomes(playerId);

        player.sendSystemMessage(MessageUtil.success("commands.neoessentials.teleport.home.deleted", homeName));
        // Log home delete if enabled in config
        if (com.zerog.neoessentials.config.ConfigManager.getInstance().isLogHomeActionsEnabled()) {
            NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Player {} deleted home '{}'", player.getName().getString(), homeName);
        }

        return true;
    }
    public int getHomeDeleteCooldownSeconds() { return homeDeleteCooldownSeconds; }
    public void setHomeDeleteCooldownSeconds(int seconds) { this.homeDeleteCooldownSeconds = Math.max(0, seconds); }

    /**
     * Rename a home for a player (Essentials: Commandrenamehome)
     */
    public boolean renameHome(ServerPlayer player, String oldName, String newName) {
        UUID playerId = player.getUUID();
        if (!isValidHomeName(newName)) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.invalid_name", newName));
            return false;
        }
        boolean[] result = {false};
        playerHomes.computeIfPresent(playerId, (id, homes) -> {
            TeleportLocation loc = homes.get(oldName);
            if (loc == null) return homes;
            if (homes.containsKey(newName)) return homes; // new name already taken
            homes.remove(oldName);
            homes.put(newName, loc);
            result[0] = true;
            return homes;
        });
        if (!result[0]) {
            boolean exists = getOrLoadPlayerHomes(playerId).containsKey(oldName);
            if (!exists) {
                player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.not_found", oldName));
            } else {
                player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.name_taken", newName));
            }
            return false;
        }
        savePlayerHomes(playerId);
        player.sendSystemMessage(MessageUtil.success("commands.neoessentials.teleport.home.renamed", oldName, newName));
        return true;
    }

    /**
     * Get or load homes for a player (lazy loading from PlayerDataStore)
     */
    private Map<String, TeleportLocation> getOrLoadPlayerHomes(UUID playerId) {
        return playerHomes.computeIfAbsent(playerId, this::loadPlayerHomes);
    }

    /**
     * Get a specific home for a player
     */
    public TeleportLocation getHome(ServerPlayer player, String homeName) {
        UUID playerId = player.getUUID();
        Map<String, TeleportLocation> homes = getOrLoadPlayerHomes(playerId);
        return homes.get(homeName);
    }
    
    /**
     * Get all homes for a player
     */
    public Map<String, TeleportLocation> getPlayerHomes(ServerPlayer player) {
        UUID playerId = player.getUUID();
        Map<String, TeleportLocation> homes = getOrLoadPlayerHomes(playerId);
        return new HashMap<>(homes); // Return copy for thread safety
    }
    
    /**
     * Get list of home names for a player
     */
    public List<String> getHomeNames(ServerPlayer player) {
        Map<String, TeleportLocation> homes = getPlayerHomes(player);
        return new ArrayList<>(homes.keySet());
    }
    
    /**
     * Teleport player to their home
     */
    public void teleportToHome(ServerPlayer player, String homeName) {
        TeleportLocation home = getHome(player, homeName);
        UUID playerId = player.getUUID();
        // Always check config for safety at runtime
        boolean requireSafe = com.zerog.neoessentials.config.ConfigManager.getInstance().isHomeTeleportSafetyEnabled();
        NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "teleportToHome request: player={} homeName={} requireSafe={}",
            player.getName().getString(), homeName, requireSafe);
        if (home == null) {
            NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "teleportToHome: player {} has no home named '{}'",
                player.getName().getString(), homeName);
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.not_found", homeName));
            return;
        }

        // Enforce home teleport cooldown - atomic check (skip if player has bypass permission)
        boolean bypassTpCooldown = com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.bypass.cooldown")
            || com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.home.bypass.cooldown");
        if (homeTeleportCooldownSeconds > 0 && !bypassTpCooldown) {
            long now = System.currentTimeMillis();
            Long lastTp = lastHomeTeleportTimestamps.putIfAbsent(playerId, now);
            if (lastTp != null) {
                long elapsed = (now - lastTp) / 1000L;
                if (elapsed < homeTeleportCooldownSeconds) {
                    long wait = homeTeleportCooldownSeconds - elapsed;
                    player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.teleport_cooldown", wait));
                    return;
                }
                // Update timestamp atomically
                lastHomeTeleportTimestamps.put(playerId, now);
            }
        }

        // Force-load the target chunk AND its 8 neighbours (3×3 grid) before any safety
        // check or teleport.  findSafeLocation() searches up to ±16 blocks in X/Z which
        // can cross chunk boundaries, so loading only the centre chunk is insufficient.
        net.minecraft.server.level.ServerLevel homeLevel = home.getLevel();
        if (homeLevel != null) {
            // Math.floor, not a raw (int) cast — truncation rounds toward zero, silently
            // picking the wrong chunk for a negative coordinate right at a chunk border
            // (e.g. (int) -0.3 == 0 instead of the correct -1) and leaving the real
            // target chunk unloaded for the isSafe() check just below.
            net.minecraft.core.BlockPos homeBlockPos = new net.minecraft.core.BlockPos(
                (int) Math.floor(home.getX()), (int) Math.floor(home.getY()), (int) Math.floor(home.getZ()));
            NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Pre-loading 3x3 chunk grid around ({},{}) for home teleport to '{}'.",
                homeBlockPos.getX() >> 4, homeBlockPos.getZ() >> 4, homeName);
            TeleportUtil.preloadChunksForTeleport(homeLevel, homeBlockPos);
        }

        // If safety is required, check for safe location (chunk is now loaded)
        if (requireSafe) {
            if (!home.isSafe()) {
                TeleportLocation safeLocation = home.findSafeLocation();
                if (safeLocation == null) {
                    player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.unsafe", homeName));
                    NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Unsafe home location for '{}', teleport blocked.", homeName);
                    return;
                }
                // Update home to safe location atomically
                playerHomes.computeIfPresent(playerId, (id, homes) -> {
                    homes.put(homeName, safeLocation);
                    return homes;
                });
                // Save to file (per-player storage)
                savePlayerHomes(playerId);
                home = safeLocation;
                player.sendSystemMessage(MessageUtil.warning("commands.neoessentials.teleport.home.moved_to_safety", homeName));
                NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Home '{}' moved to safe location.", homeName);
            }
        } else {
            // If safety is not required, allow teleportation to unsafe locations
            NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Home teleport safety is disabled. Teleporting to potentially unsafe location for '{}'.", homeName);
        }
        // Save current location for /back command
        com.zerog.neoessentials.teleportation.Misc.MiscTeleportManager.getInstance().saveBackLocation(player);

        // Show warmup countdown message if delay is configured and warmup messages are enabled
        // Admins with bypass permission skip the warmup entirely
        boolean bypassWarmup = com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.bypass.warmup")
            || com.zerog.neoessentials.api.permissions.PermissionAPI.hasPermission(playerId, "neoessentials.teleport.home.bypass.warmup");
        int delayTicks = bypassWarmup ? 0 : teleportDelay * 20;
        if (delayTicks > 0) {
            boolean showWarmup = true;
            try {
                com.google.gson.JsonObject generalSettings = com.zerog.neoessentials.config.ConfigManager.getInstance()
                    .getConfig(com.zerog.neoessentials.config.ConfigManager.MAIN_CONFIG)
                    .getAsJsonObject("teleportation").getAsJsonObject("generalSettings");
                if (generalSettings.has("enableTeleportWarmup")) {
                    showWarmup = generalSettings.get("enableTeleportWarmup").getAsBoolean();
                }
            } catch (Exception e) {
                NeoLog.debug(LOGGER, LogCategory.TELEPORTATION,
                    "Failed to read generalSettings.enableTeleportWarmup, defaulting to shown", e);
            }
            if (showWarmup) {
                player.sendSystemMessage(MessageUtil.info("commands.neoessentials.teleport.home.warmup", homeName, teleportDelay));
            }
        }

        // Perform teleportation — safety already resolved above, so pass findSafe=false
        TeleportLocation finalHome = home;
        TeleportUtil.teleportPlayer(player, finalHome, delayTicks, false).thenAccept(result -> {
            if (result.isSuccess()) {
                player.sendSystemMessage(MessageUtil.success("commands.neoessentials.teleport.home.success", homeName));
                NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Player {} successfully teleported to home '{}' at {}",
                    player.getName().getString(), homeName, finalHome.getLocationString());
                // Log home teleport if enabled in config
                if (com.zerog.neoessentials.config.ConfigManager.getInstance().isLogHomeActionsEnabled()) {
                    NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Player {} teleported to home '{}'", player.getName().getString(), homeName);
                }
            } else {
                player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.failed", homeName, result.getMessage()));
                LOGGER.warn("Failed to teleport player {} to home '{}': {}", player.getName().getString(), homeName, result.getMessage());
            }
        });
    }

    /**
     * Teleport to default home (first home or "home")
     */
    public void teleportToDefaultHome(ServerPlayer player) {
        Map<String, TeleportLocation> homes = getPlayerHomes(player);
        
        if (homes.isEmpty()) {
            player.sendSystemMessage(MessageUtil.error("commands.neoessentials.teleport.home.none_set"));
            return;
        }
        
        // Try "home" first, then first alphabetically
        String homeName = homes.containsKey("home") ? "home" : homes.keySet().iterator().next();
        teleportToHome(player, homeName);
    }
    
    /**
     * Get formatted list of homes for display
     */
    public String getFormattedHomesList(ServerPlayer player) {
        Map<String, TeleportLocation> homes = getPlayerHomes(player);
        
        if (homes.isEmpty()) {
            return MessageUtil.localize("commands.neoessentials.teleport.home.list_empty");
        }
        
        StringBuilder builder = new StringBuilder();
    int allowedHomes = this.getMaxHomesForPlayer(player);
    builder.append(MessageUtil.localize("commands.neoessentials.teleport.home.list_header", homes.size(), allowedHomes));
        
        List<String> sortedNames = new ArrayList<>(homes.keySet());
        Collections.sort(sortedNames);
        
        for (String homeName : sortedNames) {
            TeleportLocation location = homes.get(homeName);
            builder.append("\n  §e").append(homeName).append("§r: ")
                   .append(location.getLocationString());
        }
        
        return builder.toString();
    }
    
    /**
     * Check if player has any homes
     */
    public boolean hasHomes(ServerPlayer player) {
        UUID playerId = player.getUUID();
        Map<String, TeleportLocation> homes = getOrLoadPlayerHomes(playerId);
        return !homes.isEmpty();
    }
    
    /**
     * Get home count for player
     */
    public int getHomeCount(ServerPlayer player) {
        Map<String, TeleportLocation> homes = getPlayerHomes(player);
        return homes.size();
    }
    
    /**
     * Check if home name is valid
     */
    private boolean isValidHomeName(String name) {
        if (name == null || name.trim().isEmpty()) {
            return false;
        }
        
        // Check length
        if (name.length() > 20) {
            return false;
        }
        
        // Check characters (alphanumeric, underscore, dash)
        return name.matches("^[a-zA-Z0-9_-]+$");
    }
    
    /**
     * Check if location is in overworld
     */
    private boolean isOverworld(TeleportLocation location) {
        return location.getWorldName().contains("overworld");
    }
    
    /**
     * Load homes from file (legacy - loads all players for compatibility)
     * New code should use loadPlayerHomes(UUID) instead
     */
    private void loadHomes() {
        // This method is now only called during initialization
        // Individual player homes are loaded on-demand via getHomes()
        NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Home loading is now on-demand per player");
    }

    /**
     * Load a specific player's homes from their data file
     */
    private Map<String, TeleportLocation> loadPlayerHomes(UUID playerId) {
        try {
            JsonObject data = playerDataStore.load(playerId);
            Map<String, TeleportLocation> homes = new HashMap<>();

            if (data.keySet().isEmpty()) {
                NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "No homes found for player {}", playerId);
                return homes;
            }

            for (String homeName : data.keySet()) {
                try {
                    JsonObject homeJson = data.getAsJsonObject(homeName);
                    TeleportLocation location = TeleportLocation.fromJson(homeJson);
                    if (location != null) {
                        homes.put(homeName, location);
                    }
                } catch (Exception e) {
                    LOGGER.warn("Failed to load home '{}' for player {}: {}",
                        homeName, playerId, e.getMessage());
                }
            }
            
            NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Loaded {} homes for player {}", homes.size(), playerId);
            return homes;

        } catch (Exception e) {
            LOGGER.error("Failed to load homes for player {}: {}", playerId, e.getMessage(), e);
            return new HashMap<>();
        }
    }
    
    /**
     * Save homes to file (atomic operation)
     * Legacy method - kept for compatibility but delegates to per-player save
     */
    private void saveHomes() {
        // Save all loaded players' homes
        for (UUID playerId : playerHomes.keySet()) {
            savePlayerHomes(playerId);
        }
    }

    /**
     * Save a specific player's homes to their data file
     */
    private void savePlayerHomes(UUID playerId) {
        try {
            Map<String, TeleportLocation> homes = playerHomes.get(playerId);
            if (homes == null || homes.isEmpty()) {
                // No homes to save, but ensure file is created (empty data)
                playerDataStore.save(playerId, new JsonObject());
                return;
            }

            JsonObject data = new JsonObject();
            for (Map.Entry<String, TeleportLocation> entry : homes.entrySet()) {
                data.add(entry.getKey(), entry.getValue().toJson());
            }
            
            playerDataStore.save(playerId, data);
            NeoLog.debug(LOGGER, LogCategory.TELEPORTATION, "Saved {} homes for player {}", homes.size(), playerId);

        } catch (Exception e) {
            LOGGER.error("Failed to save homes for player {}: {}", playerId, e.getMessage(), e);
        }
    }
    

    // Configuration getters/setters
    public int getMaxHomesPerPlayer() { return maxHomesPerPlayer; }
    public void setMaxHomesPerPlayer(int max) { this.maxHomesPerPlayer = Math.max(1, max); }

    public boolean isAllowOverworldOnly() { return allowOverworldOnly; }
    public void setAllowOverworldOnly(boolean allow) { this.allowOverworldOnly = allow; }

    public boolean isAllowCrossDimensionHomes() { return allowCrossDimensionHomes; }
    public void setAllowCrossDimensionHomes(boolean allow) { this.allowCrossDimensionHomes = allow; }

    public boolean isRequireSafeLocations() { return requireSafeLocations; }
    public void setRequireSafeLocations(boolean require) { this.requireSafeLocations = require; }

    public int getTeleportDelay() { return teleportDelay; }
    public void setTeleportDelay(int delay) { this.teleportDelay = Math.max(0, delay); }

    public int getHomeSetCooldownSeconds() { return homeSetCooldownSeconds; }
    public void setHomeSetCooldownSeconds(int seconds) { this.homeSetCooldownSeconds = Math.max(0, seconds); }

    public int getHomeTeleportCooldownSeconds() { return homeTeleportCooldownSeconds; }
    public void setHomeTeleportCooldownSeconds(int seconds) { this.homeTeleportCooldownSeconds = Math.max(0, seconds); }
    
    /**
     * Clear all homes (for testing/admin purposes)
     */
    public void clearAllHomes() {
        playerHomes.clear();
        playerDataStore.clearAll();
        NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Cleared all player homes");
    }
    
    /**
     * Get total number of homes across all players
     */
    public int getTotalHomesCount() {
        return playerHomes.values().stream().mapToInt(Map::size).sum();
    }
    
    /**
     * Get homes statistics
     */
    public String getStatistics() {
        int totalPlayers = playerHomes.size();
        int totalHomes = getTotalHomesCount();
        double avgHomesPerPlayer = totalPlayers > 0 ? (double) totalHomes / totalPlayers : 0;
        
        return String.format("Homes Statistics: %d players, %d total homes, %.1f avg homes per player", 
                           totalPlayers, totalHomes, avgHomesPerPlayer);
    }

    /**
     * Evict a disconnecting player's cached homes (both this manager's map and the backing
     * PlayerDataStore cache, which flushes any dirty entry first). Called from
     * PlayerJoinQuitHandler.onPlayerQuit; homes reload on demand from storage next time.
     * Without this both caches grew with every player who ever joined.
     */
    public void onPlayerQuit(UUID playerId) {
        playerHomes.remove(playerId);
        playerDataStore.unload(playerId);
        lastHomeSetTimestamps.remove(playerId);
        lastHomeTeleportTimestamps.remove(playerId);
        lastHomeDeleteTimestamps.remove(playerId);
    }

    /**
     * Reload home data from disk
     */
    public void reload() {
        NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Reloading home system...");

        // Reload config values
        loadConfig();

        // Flush any pending saves before clearing cache
        playerDataStore.flushAll();

        // Clear cache - homes will be loaded on-demand from PlayerDataStore
        playerHomes.clear();

        NeoLog.info(LOGGER, LogCategory.TELEPORTATION, "Home system reloaded - {} players in storage, homes will load on-demand",
            playerDataStore.getTotalPlayers());
    }
}
