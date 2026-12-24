package com.zerog.neoessentials.mixin;

import net.minecraft.server.level.ServerPlayer;
import net.minecraft.server.players.PlayerList;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * Saves one player's file right away. Trades (auction house, shops, {@code /sell}, crates) move
 * items while the bank's ledger and their own records are saved at once; without this a crash
 * would roll the player's inventory back to the last autosave and leave the two disagreeing.
 * Used through {@link com.zerog.neoessentials.util.SaveNow}.
 */
@Mixin(PlayerList.class)
public interface PlayerListSaver {
    @Invoker("save")
    void neoessentials$save(ServerPlayer player);
}
