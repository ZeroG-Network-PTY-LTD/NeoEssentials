package com.zerog.neoessentials.webdashboard.security;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Read-only view of the old {@code dashboard_registrations} records (one per Minecraft UUID,
 * written by the removed {@code /dashboardregister}). They are no longer a source of truth: the
 * login only reads them once per player, to find the dashboard account that player already had
 * and set its {@code mcUuid} (see {@link DashboardAccountResolver}).
 */
public class DashboardRegistrationManager {
    private static final Logger LOGGER = LoggerFactory.getLogger(DashboardRegistrationManager.class);
    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();
    private static DashboardRegistrationManager INSTANCE;

    private static final String COLLECTION = "dashboard_registrations";
    private final com.zerog.neoessentials.storage.DataStore store;

    // Key: Minecraft UUID, Value: registration record
    private final Map<UUID, DashboardAccountRegistration> registrations = new ConcurrentHashMap<>();

    private DashboardRegistrationManager() {
        this.store = com.zerog.neoessentials.storage.StorageManager.getInstance().getStore();
        migrateLegacyFileIfNeeded();
        loadRegistrations();
    }

    public static synchronized DashboardRegistrationManager getInstance() {
        if (INSTANCE == null) {
            INSTANCE = new DashboardRegistrationManager();
        }
        return INSTANCE;
    }

    /** The old registration for a Minecraft UUID, or null. */
    public DashboardAccountRegistration getRegistration(UUID minecraftUuid) {
        return registrations.get(minecraftUuid);
    }

    /**
     * Load registrations from the active {@link com.zerog.neoessentials.storage.DataStore}.
     */
    private void loadRegistrations() {
        for (JsonObject obj : store.getAll(COLLECTION).values()) {
            DashboardAccountRegistration reg = DashboardAccountRegistration.fromJson(obj);
            if (reg != null) {
                registrations.put(reg.getMinecraftUuid(), reg);
            }
        }
        NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "Loaded {} dashboard registrations", registrations.size());
    }

    /**
     * One-time import of the legacy dashboard_registrations.json into the active
     * DataStore, if it's still empty and storage.autoMigrate is enabled. The old file's
     * "registrations" array entries are already the same shape produced by
     * {@link DashboardAccountRegistration#toJson()}, so each element is stored verbatim,
     * keyed by minecraftUuid.
     */
    private void migrateLegacyFileIfNeeded() {
        if (store.hasAnyData(COLLECTION)) return;
        if (!com.zerog.neoessentials.config.ConfigManager.getInstance().isStorageAutoMigrateEnabled()) return;

        File file = new File(com.zerog.neoessentials.util.ResourceUtil.DATA_DIR, "dashboard_registrations.json");
        if (!file.exists()) return;

        int migrated = 0;
        try (FileReader reader = new FileReader(file, StandardCharsets.UTF_8)) {
            JsonObject root = GSON.fromJson(reader, JsonObject.class);
            if (root != null && root.has("registrations")) {
                for (JsonElement element : root.getAsJsonArray("registrations")) {
                    JsonObject regObj = element.getAsJsonObject().deepCopy();
                    if (!regObj.has("minecraftUuid")) continue;
                    if (!store.put(COLLECTION, regObj.get("minecraftUuid").getAsString(), regObj)) {
                        NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to persist {}/{} to storage - this change may be lost on restart.", COLLECTION, regObj.get("minecraftUuid").getAsString());
                    }
                    migrated++;
                }
            }
        } catch (IOException e) {
            NeoLog.error(LOGGER, LogCategory.WEB_DASHBOARD, "Failed to migrate legacy dashboard_registrations.json", e);
        }

        if (migrated > 0) {
            NeoLog.info(LOGGER, LogCategory.WEB_DASHBOARD, "DashboardRegistrationManager: migrated {} registration(s) from legacy file into the '{}' storage backend.",
                migrated, com.zerog.neoessentials.storage.StorageManager.getInstance().getActiveType());
        }
    }
}
