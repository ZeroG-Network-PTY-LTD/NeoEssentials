package com.zerog.neoessentials.shop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.Registries;
import net.minecraft.resources.Identifier;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.tags.TagKey;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DecoratedPotBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.entity.JukeboxBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.transfer.ResourceHandler;
import net.neoforged.neoforge.transfer.item.ItemResource;
import net.neoforged.neoforge.transfer.item.VanillaContainerWrapper;
import net.neoforged.neoforge.transfer.transaction.Transaction;

import java.util.List;
import java.util.Optional;

/**
 * The storage block of a player shop: a vanilla chest (both halves of a double chest), a barrel,
 * or any other mod's block that holds items. Items are reached through NeoForge's item handler, the
 * way pipes reach them, or through the vanilla container for blocks that have no handler. The
 * shop's own code gets past the {@link ShopChestGuard}; automation does not.
 *
 * <p>26.x: NeoForge's item handler is the transfer API ({@link ResourceHandler} of
 * {@link ItemResource}, changes inside a {@link Transaction}). Each slot move here is one root
 * transaction, committed unless it only simulates, and takes at most one ordinary stack, so the
 * moves work as they did with 1.21.1's item handler.
 *
 * <p>Server thread only. Open one for each trade: a block can change between ticks.
 */
final class ShopStorage {
    static final StorageMoves.Stacks<ItemStack> STACKS = new StorageMoves.Stacks<>() {
        @Override public boolean empty(ItemStack stack) { return stack.isEmpty(); }
        @Override public int count(ItemStack stack) { return stack.getCount(); }
        @Override public ItemStack withCount(ItemStack stack, int count) { return stack.copyWithCount(count); }
        @Override public boolean stackable(ItemStack a, ItemStack b) { return ItemStack.isSameItemSameComponents(a, b); }
        @Override public int maxStackSize(ItemStack stack) { return stack.getMaxStackSize(); }
    };

    /**
     * Blocks that may not stock a shop, though they hold items. The mod ships it with storage
     * network blocks, which hand out the items of a whole row of storage that the shop can't
     * protect. Server owners add others in a data pack.
     */
    static final TagKey<Block> DENY = TagKey.create(Registries.BLOCK, Identifier.fromNamespaceAndPath("neoessentials", "shop_storage_deny"));

    private final StorageMoves.Slots<ItemStack> slots;
    private final BlockEntity blockEntity;

    private ShopStorage(ResourceHandler<ItemResource> handler, BlockEntity blockEntity) {
        this.slots = new StorageMoves.Slots<>() {
            @Override public int size() { return handler.size(); }

            @Override
            public ItemStack get(int slot) {
                ItemResource resource = handler.getResource(slot);
                return resource.isEmpty() ? ItemStack.EMPTY : resource.toStack(handler.getAmountAsInt(slot));
            }

            @Override
            public ItemStack extract(int slot, int amount, boolean simulate) {
                ItemResource resource = handler.getResource(slot);
                if (amount <= 0 || resource.isEmpty()) return ItemStack.EMPTY;
                // The transfer API hands out all that is asked, with no cap at a stack. One stack at
                // a time, as the old item handler did: a bigger stack can't be saved once dropped.
                int ask = Math.min(amount, Math.max(1, resource.getMaxStackSize()));
                try (Transaction tx = Transaction.openRoot()) {
                    int taken = handler.extract(slot, resource, ask, tx);
                    if (!simulate) tx.commit();
                    return taken <= 0 ? ItemStack.EMPTY : resource.toStack(taken);
                }
            }

            @Override
            public ItemStack insert(int slot, ItemStack stack, boolean simulate) {
                if (stack.isEmpty()) return ItemStack.EMPTY;
                try (Transaction tx = Transaction.openRoot()) {
                    int put = handler.insert(slot, ItemResource.of(stack), stack.getCount(), tx);
                    if (!simulate) tx.commit();
                    return put >= stack.getCount() ? ItemStack.EMPTY : stack.copyWithCount(stack.getCount() - put);
                }
            }
        };
        this.blockEntity = blockEntity;
    }

    /** The storage at this block, if it has slots the shop can use. The chunk must be loaded. */
    static Optional<ShopStorage> at(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        if (be == null || cannotStock(state, be)) return Optional.empty();
        ResourceHandler<ItemResource> handler = handler(level, pos, state, be);
        return handler == null || handler.size() == 0 ? Optional.empty() : Optional.of(new ShopStorage(handler, be));
    }

    /** What the block at {@code pos} is, as the storage of a new shop. The chunk must be loaded. */
    static StorageRules.Kind kind(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        if (be == null) return StorageRules.Kind.NONE;
        ResourceHandler<ItemResource> handler = handler(level, pos, state, be);
        if (handler == null) return StorageRules.Kind.NONE;
        if (cannotStock(state, be) || handler.size() == 0) return StorageRules.Kind.UNSUPPORTED;
        return be instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock ? StorageRules.Kind.CHEST : StorageRules.Kind.STORAGE;
    }

    /**
     * Hoppers pass their items on by themselves, dispensers and droppers throw them out when anyone
     * powers them with redstone, and furnaces, brewing stands and crafters use them up. None of that
     * goes through the item handler, so the guard can't stop it. Droppers are dispensers too. Any
     * arrow breaks a decorated pot and spills it, with no break event to stop, and a jukebox holds
     * one record. Blocks in the {@link #DENY} tag are refused as well.
     */
    private static boolean cannotStock(BlockState state, BlockEntity be) {
        return be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof AbstractFurnaceBlockEntity
            || be instanceof BrewingStandBlockEntity || be instanceof CrafterBlockEntity
            || be instanceof DecoratedPotBlockEntity || be instanceof JukeboxBlockEntity || state.is(DENY);
    }

    /**
     * The block's item handler, asked with no side and then each side, past the guard. A block
     * without one that is a vanilla container (a mod's block that only implements {@link Container})
     * is wrapped; a vanilla chest is the whole double chest.
     */
    private static ResourceHandler<ItemResource> handler(ServerLevel level, BlockPos pos, BlockState state, BlockEntity be) {
        ResourceHandler<ItemResource> handler = ShopChestGuard.asShop(() -> {
            ResourceHandler<ItemResource> found = level.getCapability(Capabilities.Item.BLOCK, pos, state, be, null);
            for (Direction side : Direction.values()) {
                if (found != null) break;
                found = level.getCapability(Capabilities.Item.BLOCK, pos, state, be, side);
            }
            return found;
        });
        if (handler != null) return handler;
        if (!(be instanceof Container container)) return null;
        Block block = state.getBlock();
        if (be instanceof ChestBlockEntity && block instanceof ChestBlock chest) {
            Container whole = ChestBlock.getContainer(chest, state, level, pos, true);
            if (whole != null) container = whole;
        }
        return VanillaContainerWrapper.of(container);
    }

    int count(ItemStack target) {
        return StorageMoves.count(slots, STACKS, slot -> Items.matches(slot, target));
    }

    /** How many more of the item fit, counting up to {@code enough}. A guess: {@link #putAll} has the last word. */
    int room(ItemStack target, int enough) {
        return StorageMoves.room(slots, STACKS, target.copyWithCount(1), enough);
    }

    /**
     * Takes {@code amount} matching items, or none if there are fewer. A storage that gives less
     * than it promised can still return fewer: put those back. One that gives more can return
     * more, if the extra would not go back in: see {@link StorageMoves#split}.
     */
    List<ItemStack> take(ItemStack target, int amount) {
        List<ItemStack> taken = StorageMoves.take(slots, STACKS, slot -> Items.matches(slot, target), amount);
        changed();
        return taken;
    }

    /** Puts stacks in. Returns what did not fit. */
    List<ItemStack> put(List<ItemStack> stacks) {
        List<ItemStack> left = StorageMoves.put(slots, STACKS, stacks);
        changed();
        return left;
    }

    /** Puts all the goods in, or none: see {@link StorageMoves#putAll}. */
    StorageMoves.Stored<ItemStack> putAll(List<ItemStack> goods) {
        StorageMoves.Stored<ItemStack> stored = StorageMoves.putAll(slots, STACKS, goods);
        changed();
        return stored;
    }

    private void changed() {
        blockEntity.setChanged();
    }
}
