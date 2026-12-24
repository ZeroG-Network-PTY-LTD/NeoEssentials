package com.zerog.neoessentials.crates;

import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.hologram.HologramData;
import com.zerog.neoessentials.hologram.HologramLine;
import com.zerog.neoessentials.hologram.HologramManager;
import com.zerog.neoessentials.hologram.HologramRenderer;
import net.minecraft.core.BlockPos;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * The hologram above a crate block. It is an ordinary hologram, named after the crate
 * ({@code crate_common}, {@code crate_common_2}, ...), so {@code /hologram} can restyle or move it.
 * Which hologram belongs to which block is kept with the block in the crate journal.
 */
final class CrateHolograms {
    private static final Logger LOGGER = LoggerFactory.getLogger(CrateHolograms.class);
    private static final double ABOVE = 1.5;

    private CrateHolograms() {}

    /**
     * Shows the crate's hologram above the block, reusing the block's earlier hologram if it still exists.
     *
     * @return the hologram's id, or empty when holograms are off or it failed
     */
    static String show(CrateDefinition crate, ServerLevel level, BlockPos pos, String earlier) {
        if (!ConfigManager.isHologramModuleEnabled()) return "";
        try {
            HologramManager holograms = HologramManager.getInstance();
            HologramData data = earlier.isEmpty() ? null : holograms.getHologram(earlier);
            if (data == null) {
                data = new HologramData();
                data.id = freeId(crate.id());
                data.entities = new ArrayList<>();
            }
            data.world = HologramRenderer.dimensionKey(level);
            data.x = pos.getX() + 0.5;
            data.y = pos.getY() + ABOVE;
            data.z = pos.getZ() + 0.5;
            data.lines = new CopyOnWriteArrayList<>(List.of(new HologramLine(crate.displayName()), new HologramLine("&7Right-click to open!")));
            holograms.registerHologram(data);
            HologramRenderer.spawn(data, level);
            return data.id;
        } catch (RuntimeException e) {
            LOGGER.error("Could not show the hologram for crate {} at {}", crate.id(), pos, e);
            return "";
        }
    }

    static void remove(MinecraftServer server, String id) {
        if (id.isEmpty()) return;
        try {
            HologramData data = HologramManager.getInstance().getHologram(id);
            if (data == null) return;
            for (ServerLevel level : server.getAllLevels()) {
                if (HologramRenderer.dimensionKey(level).equals(data.world)) HologramRenderer.despawn(data, level);
            }
            HologramManager.getInstance().removeHologram(id);
        } catch (RuntimeException e) {
            LOGGER.error("Could not remove crate hologram {}", id, e);
        }
    }

    private static String freeId(String crate) {
        String base = ("crate_" + crate).toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9_]", "_");
        String id = base;
        for (int n = 2; HologramManager.getInstance().exists(id); n++) id = base + "_" + n;
        return id;
    }
}
