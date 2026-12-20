package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

/**
 * Keeps automation away from the chests of player sign shops: hoppers, hopper minecarts,
 * droppers and other mods' pipes. Without this, anyone could drain another player's shop with a
 * hopper under the chest, or stuff it with junk, past the shop's own protection.
 *
 * <p>All of these find a chest's items through NeoForge's item handler capability, and fall back
 * to the vanilla container only when no handler is found. For a shop chest this hands out an
 * item handler with no slots, so they find nothing to take and no room to put anything. Players
 * still open the chest normally, and trades reach it directly, not through the capability.
 *
 * <p>Covers vanilla's chests and other mods' chests built on vanilla's {@code ChestBlock}.
 *
 * <p>On by default; {@code shop.protectChestsFromAutomation} set to false in the config turns it
 * off, for owners who feed their shops with hoppers on purpose.
 */
public final class ShopChestGuard {
    private ShopChestGuard() {}

    /**
     * Registers the guard for every chest block: vanilla's chest and trapped chest, and other
     * mods' chests built on vanilla's {@link ChestBlock}. Must run in the {@code HIGH} phase of
     * the mod bus: providers are asked in the order they were registered, and NeoForge (and most
     * mods) register their chest handlers at {@code NORMAL}. A modded chest not built on
     * {@link ChestBlock} is not guarded.
     */
    public static void register(RegisterCapabilitiesEvent event) {
        Block[] chests = BuiltInRegistries.BLOCK.stream().filter(ShopChestGuard::isChest).toArray(Block[]::new);
        event.registerBlock(Capabilities.ItemHandler.BLOCK, ShopChestGuard::guard, chests);
    }

    /** Whether a block is one the guard covers. */
    static boolean isChest(Block block) {
        return block instanceof ChestBlock;
    }

    /** No slots for a protected shop chest; null otherwise, so NeoForge's own handler answers. */
    private static IItemHandler guard(Level level, BlockPos pos, BlockState state, BlockEntity blockEntity, Direction side) {
        if (!(level instanceof ServerLevel server) || !ShopLifecycle.protectChests()) return null;
        Shops shops = Shops.get();
        if (shops == null) return null;
        return ShopBlocks.shopsAtChest(shops, server, pos).isEmpty() ? null : EmptyItemHandler.INSTANCE;
    }

    /**
     * Tells cached look-ups (pipes of other mods keep them) that a chest became or stopped being
     * a shop chest. Hoppers ask afresh every time and need no telling.
     */
    static void changed(MinecraftServer server, Place chest) {
        ShopBlocks.level(server, chest.dimension()).ifPresent(level -> {
            BlockPos pos = ShopBlocks.pos(chest);
            // Reading the block of an unloaded chunk would load it; nothing there holds a cache anyway.
            if (!level.isLoaded(pos)) {
                level.invalidateCapabilities(pos);
                return;
            }
            for (BlockPos half : ShopBlocks.chestHalves(level, pos)) level.invalidateCapabilities(half);
        });
    }

    /** {@link #changed} for every shop chest, when the guard is switched on or off, or the shops start or stop. */
    static void changedAll(MinecraftServer server, Shops shops) {
        for (Place chest : shops.chests()) changed(server, chest);
    }
}
