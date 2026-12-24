package com.zerog.neoessentials.optionalmixin;

import net.minecraft.server.level.ChunkMap;
import net.minecraft.world.level.chunk.ChunkAccess;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Saves one chunk right away, as the autosave does, for a shop chest whose items just moved in a
 * trade the bank has already recorded. In its own optional mixin config: if a Minecraft version
 * in the supported range has no such method, the game still starts and only this is skipped
 * ({@link com.zerog.neoessentials.util.SaveNow} checks for it).
 */
@Mixin(ChunkMap.class)
public interface ChunkMapSaver {
    @Invoker("save")
    boolean neoessentials$save(ChunkAccess chunk);
}
