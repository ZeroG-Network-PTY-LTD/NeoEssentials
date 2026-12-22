package com.zerog.neoessentials.shop;

import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.Container;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.ChestBlock;
import net.minecraft.world.level.block.entity.AbstractFurnaceBlockEntity;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.entity.BrewingStandBlockEntity;
import net.minecraft.world.level.block.entity.ChestBlockEntity;
import net.minecraft.world.level.block.entity.CrafterBlockEntity;
import net.minecraft.world.level.block.entity.DispenserBlockEntity;
import net.minecraft.world.level.block.entity.HopperBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.neoforge.capabilities.Capabilities;
import net.neoforged.neoforge.items.IItemHandler;
import net.neoforged.neoforge.items.wrapper.InvWrapper;

import java.util.List;
import java.util.Optional;

/**
 * The storage block of a player shop: a vanilla chest (both halves of a double chest), a barrel,
 * or any other mod's block that holds items. Items are reached through NeoForge's item handler, the
 * way pipes reach them, or through the vanilla container for blocks that have no handler. The
 * shop's own code gets past the {@link ShopChestGuard}; automation does not.
 *
 * <p>Server thread only. Open one for each trade: a block can change between ticks.
 */
final class ShopStorage {
    private static final StorageMoves.Stacks<ItemStack> STACKS = new StorageMoves.Stacks<>() {
        @Override public boolean empty(ItemStack stack) { return stack.isEmpty(); }
        @Override public int count(ItemStack stack) { return stack.getCount(); }
        @Override public ItemStack withCount(ItemStack stack, int count) { return stack.copyWithCount(count); }
        @Override public boolean stackable(ItemStack a, ItemStack b) { return ItemStack.isSameItemSameComponents(a, b); }
    };

    private final StorageMoves.Slots<ItemStack> slots;
    private final BlockEntity blockEntity;

    private ShopStorage(IItemHandler handler, BlockEntity blockEntity) {
        this.slots = new StorageMoves.Slots<>() {
            @Override public int size() { return handler.getSlots(); }
            @Override public ItemStack get(int slot) { return handler.getStackInSlot(slot); }
            @Override public ItemStack extract(int slot, int amount, boolean simulate) { return handler.extractItem(slot, amount, simulate); }
            @Override public ItemStack insert(int slot, ItemStack stack, boolean simulate) { return handler.insertItem(slot, stack, simulate); }
        };
        this.blockEntity = blockEntity;
    }

    /** The storage at this block, if it has slots the shop can use. The chunk must be loaded. */
    static Optional<ShopStorage> at(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        if (be == null || movesOrUsesItems(be)) return Optional.empty();
        IItemHandler handler = handler(level, pos, state, be);
        return handler == null || handler.getSlots() == 0 ? Optional.empty() : Optional.of(new ShopStorage(handler, be));
    }

    /** What the block at {@code pos} is, as the storage of a new shop. The chunk must be loaded. */
    static StorageRules.Kind kind(ServerLevel level, BlockPos pos) {
        BlockState state = level.getBlockState(pos);
        BlockEntity be = state.hasBlockEntity() ? level.getBlockEntity(pos) : null;
        if (be == null) return StorageRules.Kind.NONE;
        IItemHandler handler = handler(level, pos, state, be);
        if (handler == null) return StorageRules.Kind.NONE;
        if (movesOrUsesItems(be) || handler.getSlots() == 0) return StorageRules.Kind.UNSUPPORTED;
        return be instanceof ChestBlockEntity && state.getBlock() instanceof ChestBlock ? StorageRules.Kind.CHEST : StorageRules.Kind.STORAGE;
    }

    /**
     * Hoppers pass their items on by themselves, dispensers and droppers throw them out when anyone
     * powers them with redstone, and furnaces, brewing stands and crafters use them up. None of that
     * goes through the item handler, so the guard can't stop it. Droppers are dispensers too.
     */
    private static boolean movesOrUsesItems(BlockEntity be) {
        return be instanceof HopperBlockEntity || be instanceof DispenserBlockEntity || be instanceof AbstractFurnaceBlockEntity
            || be instanceof BrewingStandBlockEntity || be instanceof CrafterBlockEntity;
    }

    /**
     * The block's item handler, asked with no side and then each side, past the guard. A block
     * without one that is a vanilla container (a mod's block that only implements {@link Container})
     * is wrapped; a vanilla chest is the whole double chest.
     */
    private static IItemHandler handler(ServerLevel level, BlockPos pos, BlockState state, BlockEntity be) {
        IItemHandler handler = ShopChestGuard.asShop(() -> {
            IItemHandler found = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, be, null);
            for (Direction side : Direction.values()) {
                if (found != null) break;
                found = level.getCapability(Capabilities.ItemHandler.BLOCK, pos, state, be, side);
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
        return new InvWrapper(container);
    }

    int count(ItemStack target) {
        return StorageMoves.count(slots, STACKS, slot -> Items.matches(slot, target));
    }

    /** How many more of the item fit, counting up to {@code enough}. */
    int room(ItemStack target, int enough) {
        return StorageMoves.room(slots, STACKS, target.copyWithCount(1), enough);
    }

    /**
     * Takes {@code amount} matching items, or none if there are fewer. A storage that gives less
     * than it promised can still return fewer: put those back.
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

    private void changed() {
        blockEntity.setChanged();
    }
}
