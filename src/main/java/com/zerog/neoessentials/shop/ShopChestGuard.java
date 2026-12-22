package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.EntityBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.capabilities.RegisterCapabilitiesEvent;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

import java.util.function.Supplier;

/**
 * Keeps automation away from the storage blocks of player sign shops: hoppers, hopper minecarts,
 * droppers and other mods' pipes. Without this, anyone could drain another player's shop with a
 * hopper under it, or stuff it with junk, past the shop's own protection.
 *
 * <p>Automation finds a block's items through NeoForge's item handler capability. For a shop's
 * storage block this hands out an item handler with no slots, so it finds nothing to take and no
 * room to put anything. It covers every block with a block entity: vanilla chests and barrels,
 * and other mods' storage. Players still open their own shop's storage normally, and trades get
 * past the guard ({@link #asShop}).
 *
 * <p>A vanilla hopper that finds no room through the item handler tries the vanilla container
 * next. {@code HopperContainerGuard} stops that for shop storage.
 *
 * <p>What a modded block does inside itself is out of reach: Sophisticated Storage's own hopper
 * and feeding upgrades, or its storage controller, reach the items without asking for a
 * capability. See docs/economy-rewrite.md.
 *
 * <p>On by default; {@code shop.protectChestsFromAutomation} set to false in the config turns it
 * off, for owners who feed their shops with hoppers on purpose.
 */
public final class ShopChestGuard {
    /**
     * Whether this thread is running shop code that reaches a shop's storage. One per thread, so
     * shop code on one thread never opens the guard for automation on another.
     */
    private static final ThreadLocal<Boolean> SHOP_CODE = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private ShopChestGuard() {}

    /**
     * Registers the guard for every block with a block entity. Must run in the {@code HIGH} phase
     * of the mod bus: providers are asked in the order they were registered, and NeoForge (and most
     * mods, Sophisticated Storage included) register theirs at {@code NORMAL}. For any block that
     * is not shop storage the guard answers nothing, and the block's own provider answers.
     *
     * <p>A side effect: {@link RegisterCapabilitiesEvent#isBlockRegistered} is true for every block
     * with a block entity after this. NeoForge itself does not ask it, but a mod that adds an item
     * handler only to blocks that have none yet, and asks that way after {@code HIGH}, would skip
     * them. There is no way to know earlier which block entities hold items.
     */
    public static void register(RegisterCapabilitiesEvent event) {
        Block[] blocks = BuiltInRegistries.BLOCK.stream().filter(b -> b instanceof EntityBlock).toArray(Block[]::new);
        event.registerBlock(Capabilities.ItemHandler.BLOCK, ShopChestGuard::guard, blocks);
    }

    /** No slots for a protected shop storage block; null otherwise, so the block's own handler answers. */
    private static IItemHandler guard(Level level, BlockPos pos, BlockState state, BlockEntity blockEntity, Direction side) {
        return locked(level, pos, state) ? EmptyItemHandler.INSTANCE : null;
    }

    /**
     * Whether automation must be kept away from the block at {@code pos}: the guard is on, shop code
     * is not the one asking, and the block (or the other half of its double chest) stocks a shop.
     * Also asked by {@code HopperContainerGuard} before a hopper uses a vanilla container.
     */
    public static boolean locked(Level level, BlockPos pos, BlockState state) {
        // Asked for every block entity many times a second: the cheap checks first, and which
        // thread is asking only for an actual shop's storage.
        if (!(level instanceof ServerLevel server) || !ShopLifecycle.protectChests()) return false;
        Shops shops = Shops.get();
        if (shops == null || !isShopStorage(shops, server, pos, state)) return false;
        return StorageRules.lock(true, SHOP_CODE.get(), true);
    }

    /** Whether the block, or the other half of its double chest, stocks a sign shop. Quick for every other block. */
    static boolean isShopStorage(Shops shops, ServerLevel level, BlockPos pos, BlockState state) {
        if (stocks(shops, level, pos)) return true;
        BlockPos other = ShopBlocks.otherHalf(state, pos);
        return other != null && level.isLoaded(other) && level.getBlockState(other).is(state.getBlock()) && stocks(shops, level, other);
    }

    private static boolean stocks(Shops shops, ServerLevel level, BlockPos pos) {
        return shops.mayBeChestAt(pos.getX(), pos.getY(), pos.getZ()) && !shops.atChest(ShopBlocks.place(level, pos)).isEmpty();
    }

    /** Runs shop code that reads or moves a shop's items, past the guard, on this thread only. */
    static <T> T asShop(Supplier<T> work) {
        Boolean before = SHOP_CODE.get();
        SHOP_CODE.set(Boolean.TRUE);
        try {
            return work.get();
        } finally {
            SHOP_CODE.set(before);
        }
    }

    /**
     * Tells cached look-ups (pipes of other mods keep them) that a block became or stopped being
     * a shop's storage. Hoppers ask afresh every time and need no telling.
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

    /** {@link #changed} for every shop storage block, when the guard is switched on or off, or the shops start or stop. */
    static void changedAll(MinecraftServer server, Shops shops) {
        for (Place chest : shops.chests()) changed(server, chest);
    }
}
