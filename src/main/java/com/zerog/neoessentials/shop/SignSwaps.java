package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.level.BlockDropsEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.List;

/**
 * Keeps a shop's sign when its storage block is swapped for another without anyone breaking it.
 * Sophisticated Storage's tier upgrade (basic to iron to netherite, or a vanilla chest or barrel
 * to a Sophisticated one) takes the storage block out and puts the upgraded block in its place,
 * moving the contents itself. In between, a sign hanging on or standing on that block falls off
 * and drops as an item, with no break event, so the shop was left without its sign.
 *
 * <p>Now the drop of a shop sign that no player broke is held back, and at the end of the tick
 * the sign is put back with its text, if it has something to hang on again. If not (its support
 * really is gone, say a machine of another mod broke it), the sign drops after all and the shop is
 * removed, with a line in the shop records. The storage contents are never touched here: the mod
 * that swaps the block moves them. A player breaking the sign or its support goes through the
 * normal break rules first ({@link SignEvents#onBreakCheck}), so this never brings back a sign
 * that its owner broke.
 *
 * <p>Only the owner (and shop admins) can right-click a shop's storage block at all, so nobody
 * else can start a tier upgrade on it.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class SignSwaps {
    private record Held(ServerLevel level, BlockPos pos, BlockState state, CompoundTag data, List<ItemEntity> drops, String shopKey) {}

    private static final List<Held> held = new ArrayList<>();

    private SignSwaps() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDrops(BlockDropsEvent event) {
        ServerLevel level = event.getLevel();
        Shops shops = Shops.get();
        if (shops == null || !(event.getState().getBlock() instanceof SignBlock)) return;
        Place place = ShopBlocks.place(level, event.getPos());
        boolean shopSign = shops.sign(place).isPresent();
        if (StorageRules.signDrop(shopSign, event.getBreaker() instanceof Player) != StorageRules.SignDrop.HOLD) return;
        BlockEntity be = event.getBlockEntity();
        CompoundTag data = be == null ? null : be.saveWithoutMetadata(level.registryAccess());
        held.add(new Held(level, event.getPos().immutable(), event.getState(), data, new ArrayList<>(event.getDrops()), place.key()));
        event.setCanceled(true);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (held.isEmpty()) return;
        List<Held> now = new ArrayList<>(held);
        held.clear();
        for (Held h : now) putBack(h);
    }

    private static void putBack(Held h) {
        Shops shops = Shops.get();
        SignShop shop = shops == null ? null : shops.sign(h.shopKey()).orElse(null);
        BlockState there = h.level().getBlockState(h.pos());
        boolean free = there.isAir() || there.canBeReplaced();
        StorageRules.AfterSwap after = StorageRules.afterSwap(free && shop != null, h.state().canSurvive(h.level(), h.pos()));
        if (after == StorageRules.AfterSwap.PUT_BACK) {
            h.level().setBlock(h.pos(), h.state(), 3);
            BlockEntity be = h.level().getBlockEntity(h.pos());
            if (be != null && h.data() != null) {
                be.loadWithComponents(h.data(), h.level().registryAccess());
                be.setChanged();
            }
            ShopBlocks.writeSign(h.level().getServer(), shop);
            h.level().sendBlockUpdated(h.pos(), h.state(), h.state(), 3);
            ShopLifecycle.change("Put the sign of " + SignEvents.describe(shop)
                + " back up: it fell off when the block it hangs on was swapped without a break (a storage tier upgrade)");
            return;
        }
        for (ItemEntity drop : h.drops()) h.level().addFreshEntity(drop);
        if (shop != null) SignEvents.remove(shop, "its sign fell off without a break and could not be put back up");
    }
}
