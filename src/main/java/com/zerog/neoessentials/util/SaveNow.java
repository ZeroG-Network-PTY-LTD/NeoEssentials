package com.zerog.neoessentials.util;

import com.zerog.neoessentials.mixin.PlayerListSaver;
import com.zerog.neoessentials.optionalmixin.ChunkMapSaver;
import net.minecraft.core.BlockPos;
import net.minecraft.core.SectionPos;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.ChunkPos;
import net.minecraft.world.level.chunk.LevelChunk;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Collection;
import java.util.HashSet;
import java.util.Set;

/**
 * Saves a player's file, or the chunks of a few blocks, right after a trade moved items. The bank's
 * ledger and the trade records are written at once, the world normally only at the next autosave,
 * so without this a crash in between would give items back while the money stays paid. Server
 * thread only.
 */
public final class SaveNow {
    private static final Logger LOGGER = LoggerFactory.getLogger(SaveNow.class);
    private static volatile boolean noChunkSaving;

    private SaveNow() {}

    public static void player(ServerPlayer player) {
        try {
            ((PlayerListSaver) player.level().getServer().getPlayerList()).neoessentials$save(player);
        } catch (RuntimeException e) {
            LOGGER.error("Could not save the player file of {} after a trade; the next autosave will", player.getGameProfile().name(), e);
        }
    }

    /** Saves the chunks holding these blocks, such as a shop's chest. Not while saving is off ({@code /save-off}, for a backup). */
    public static void blocks(ServerLevel level, Collection<BlockPos> blocks) {
        if (level.noSave()) return;
        if (!(level.getChunkSource().chunkMap instanceof ChunkMapSaver saver)) {
            if (!noChunkSaving) {
                noChunkSaving = true;
                LOGGER.warn("This Minecraft version can't save single chunks; shop chests are saved by the autosave only");
            }
            return;
        }
        Set<Long> done = new HashSet<>();
        for (BlockPos pos : blocks) {
            int x = SectionPos.blockToSectionCoord(pos.getX()), z = SectionPos.blockToSectionCoord(pos.getZ());
            if (!done.add(ChunkPos.pack(x, z))) continue;
            LevelChunk chunk = level.getChunkSource().getChunkNow(x, z);
            if (chunk == null) continue;
            try {
                saver.neoessentials$save(chunk);
            } catch (RuntimeException e) {
                LOGGER.error("Could not save the chunk at {} after a trade; the next autosave will", pos, e);
            }
        }
    }
}
