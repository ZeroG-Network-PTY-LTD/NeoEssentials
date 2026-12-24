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
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.transfer.EmptyResourceHandler;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.transaction.TransactionContext;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

/**
 * Keeps automation from draining the storage blocks of player sign shops: hoppers, hopper
 * minecarts, droppers and other mods' pipes. Without this, anyone could empty another player's
 * shop with a hopper under it.
 *
 * <p>Automation finds a block's items through NeoForge's item handler capability. For a shop's
 * storage block this hands out a stock-only view ({@link StockOnly}): items of the shop's own kind
 * go in, nothing comes out, and nothing else goes in. Anyone's hopper may add stock that way (it
 * only gives the owner items), but nobody can take items out or fill the storage with junk. It
 * covers every block with a block entity: vanilla chests and barrels, and other mods' storage.
 * Players still open their own shop's storage normally, and trades get past the guard
 * ({@link #asShop}).
 *
 * <p>Blocks the owner placed against the storage and linked to the shop ({@link ShopLinks}) get
 * the real item handler, from their own side only: the side the item handler is asked from tells
 * the guard which neighbour is asking. A linked hopper under the shop may pull items out, for
 * example to feed the owner's sorting system.
 *
 * <p>On Minecraft 26.1 a vanilla hopper tries the block's vanilla container first and asks for the
 * item handler only when there is none. {@code HopperContainerGuard} makes the hopper find no
 * vanilla container at a shop's storage, so it asks for the item handler, and gets this guard.
 * Copper golems (new in 26.1) move items straight in and out of the vanilla container; the
 * {@code CopperGolem*Guard} mixins make a shop's storage no target for them.
 *
 * <p>26.1 port note: NeoForge 26.1 replaced the item handler ({@code IItemHandler}) with the
 * transfer API, {@code ResourceHandler<ItemResource>} under {@code Capabilities.Item.BLOCK}. The
 * guard answers with one of those; what it lets through is the same as on 1.21.x.
 *
 * <p>What a modded block does inside itself is out of reach: Sophisticated Storage's own hopper
 * and feeding upgrades, or its storage controller, reach the items without asking for a
 * capability. A mod that asks for the item handler from a side it is not on (a remote or wireless
 * link) is taken for the block on that side. See docs/economy-rewrite.md.
 *
 * <p>On by default; {@code shop.protectChestsFromAutomation} set to false in the config turns it
 * off, for owners who want any automation to reach their shops.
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
        event.registerBlock(Capabilities.Item.BLOCK, ShopChestGuard::guard, blocks);
    }

    /**
     * A stock-only view of a protected shop storage block; null otherwise, so the block's own
     * handler answers: for any other block, for shop code, and for a linked neighbour's side.
     */
    private static ResourceHandler<ItemResource> guard(Level level, BlockPos pos, BlockState state, BlockEntity blockEntity, Direction side) {
        if (!(level instanceof ServerLevel server) || !ShopLifecycle.protectChests()) return null;
        Shops shops = Shops.get();
        if (shops == null || !isShopStorage(shops, server, pos, state)) return null;
        boolean shopCode = SHOP_CODE.get();
        boolean linked = !shopCode && ShopLinks.linkedSide(shops, server, pos, side);
        if (StorageRules.access(true, shopCode, true, linked) == StorageRules.Access.ALL) return null;
        ResourceHandler<ItemResource> real = asShop(() -> level.getCapability(Capabilities.Item.BLOCK, pos, state, blockEntity, side));
        return real == null ? EmptyResourceHandler.instance() : new StockOnly(real, shops, server, pos);
    }

    /**
     * Whether automation must be kept away from the vanilla container of the block at {@code pos}:
     * the guard is on, shop code is not the one asking, and the block (or the other half of its
     * double chest) stocks a shop. Asked by {@code HopperContainerGuard} before a hopper uses a
     * vanilla container, which has no sides: linked blocks use the item handler instead. Asked by
     * {@code CopperGolemTargetGuard} and {@code CopperGolemTransportGuard} too, so copper golems
     * neither take from nor put into a shop's storage.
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

    /**
     * What automation that is not linked sees of a shop's storage: the slots as they are (an
     * {@link ItemResource} can't be changed, so nothing can change them behind the shop's back),
     * room for the shop's own item, and nothing to take. Pipes keep this object for a while; the shop's items are looked up again whenever
     * the shops change, and {@link #changed} makes pipes ask again when links change.
     */
    static final class StockOnly implements ResourceHandler<ItemResource> {
        private final ResourceHandler<ItemResource> real;
        private final Shops shops;
        private final ServerLevel level;
        private final BlockPos pos;
        private long seen = -1;
        private List<ItemStack> wanted = List.of();

        StockOnly(ResourceHandler<ItemResource> real, Shops shops, ServerLevel level, BlockPos pos) {
            this.real = real;
            this.shops = shops;
            this.level = level;
            this.pos = pos;
        }

        @Override public int size() { return real.size(); }
        @Override public ItemResource getResource(int index) { return real.getResource(index); }
        @Override public long getAmountAsLong(int index) { return real.getAmountAsLong(index); }
        @Override public long getCapacityAsLong(int index, ItemResource resource) { return real.getCapacityAsLong(index, resource); }
        @Override public int extract(int index, ItemResource resource, int amount, TransactionContext transaction) { return 0; }
        @Override public int extract(ItemResource resource, int amount, TransactionContext transaction) { return 0; }

        @Override
        public int insert(int index, ItemResource resource, int amount, TransactionContext transaction) {
            if (resource.isEmpty() || amount <= 0 || !wanted(resource)) return 0;
            return real.insert(index, resource, amount, transaction);
        }

        @Override
        public int insert(ItemResource resource, int amount, TransactionContext transaction) {
            if (resource.isEmpty() || amount <= 0 || !wanted(resource)) return 0;
            return real.insert(resource, amount, transaction);
        }

        @Override
        public boolean isValid(int index, ItemResource resource) {
            return wanted(resource) && real.isValid(index, resource);
        }

        private boolean wanted(ItemResource resource) {
            return !resource.isEmpty() && wanted(resource.toStack(1));
        }

        /** Whether a shop at this storage trades this item. */
        private boolean wanted(ItemStack stack) {
            if (Shops.get() != shops) return false;
            long now = shops.version();
            if (now != seen) {
                List<ItemStack> items = new ArrayList<>();
                if (level.isLoaded(pos)) {
                    for (SignShop shop : ShopBlocks.shopsAtChest(shops, level, pos)) {
                        ItemStack target = shop.pending() || shop.commandShop() ? ItemStack.EMPTY : Items.stack(shop);
                        if (!target.isEmpty()) items.add(target);
                    }
                }
                wanted = items;
                seen = now;
            }
            for (ItemStack target : wanted) if (Items.matches(stack, target)) return true;
            return false;
        }
    }
}
