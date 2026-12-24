package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.server.MinecraftServer;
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
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Keeps a shop's sign when its storage block is swapped for another without anyone breaking it.
 * Sophisticated Storage's tier upgrade (basic to iron to netherite, or a vanilla chest or barrel
 * to a Sophisticated one) takes the storage block out and puts the upgraded block in its place,
 * moving the contents itself. In between, a sign hanging on or standing on that block falls off
 * and drops as an item, with no break event, so the shop was left without its sign.
 *
 * <p>Now, when a shop sign that no player broke falls off because the shop's own storage block
 * holding it up was just taken away, its drop is held back, and at the end of the tick the sign is
 * put back with its text, if it has something to hang on again. If not (the storage really is
 * gone), the sign drops after all and the shop is removed, with a line in the shop records. The
 * storage contents are never touched here: the mod that swaps the block moves them. A player
 * breaking the sign or its support goes through the normal break rules first
 * ({@link SignEvents#onBreakCheck}), so this never brings back a sign that its owner broke.
 *
 * <p>Any other shop sign removed with no player (an admin's {@code /setblock ... destroy}, a
 * machine of another mod that breaks blocks with no fake player) drops as normal, and the shop
 * ends at the end of the tick if no sign stands there. A sign can also vanish with no drop at all
 * (a block swap that suppresses drops), so every 10 seconds the shops in loaded chunks are
 * checked, and one whose sign was missing at two checks in a row is ended too.
 *
 * <p>Only the owner (and shop admins) can right-click a shop's storage block at all, so nobody
 * else can start a tier upgrade on it.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class SignSwaps {
    private record Held(ServerLevel level, BlockPos pos, BlockState state, CompoundTag data, List<ItemEntity> drops, String shopKey) {}

    private record Check(ServerLevel level, BlockPos pos, String shopKey) {}

    private static final int SWEEP_TICKS = 200;
    private static final List<Held> held = new ArrayList<>();
    private static final List<Check> checks = new ArrayList<>();
    /** Shop keys whose sign was missing at the last sweep. */
    private static final Set<String> missing = new HashSet<>();
    private static int ticks;

    private SignSwaps() {}

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onDrops(BlockDropsEvent event) {
        ServerLevel level = event.getLevel();
        Shops shops = Shops.get();
        if (shops == null || !(event.getState().getBlock() instanceof SignBlock)) return;
        Place place = ShopBlocks.place(level, event.getPos());
        SignShop shop = shops.sign(place).orElse(null);
        boolean heldUpByStorage = false;
        boolean storageGone = false;
        if (shop != null && shop.chest() != null && shop.chest().dimension().equals(place.dimension())) {
            BlockPos chest = ShopBlocks.pos(shop.chest());
            for (BlockPos support : ShopBlocks.holdsUp(event.getState(), event.getPos())) {
                if (!pairedWith(support, chest)) continue;
                heldUpByStorage = true;
                storageGone |= level.getBlockState(support).isAir() || level.getBlockEntity(support) == null;
            }
        }
        StorageRules.SignDrop what = StorageRules.signDrop(shop != null, event.getBreaker() instanceof Player, heldUpByStorage, storageGone);
        if (what == StorageRules.SignDrop.DROP_AND_END) checks.add(new Check(level, event.getPos().immutable(), place.key()));
        if (what != StorageRules.SignDrop.HOLD) return;
        BlockEntity be = event.getBlockEntity();
        CompoundTag data = be == null ? null : be.saveWithoutMetadata(level.registryAccess());
        held.add(new Held(level, event.getPos().immutable(), event.getState(), data, new ArrayList<>(event.getDrops()), place.key()));
        event.setCanceled(true);
    }

    /**
     * Whether {@code support} is the shop's storage block at {@code chest}, or the block next to it
     * on the same level, where the other half of a double chest would be. That half may already be
     * gone when this is asked, so its block can't tell.
     */
    static boolean pairedWith(BlockPos support, BlockPos chest) {
        return support.equals(chest) || (support.getY() == chest.getY() && support.distManhattan(chest) == 1);
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (!held.isEmpty()) {
            List<Held> now = new ArrayList<>(held);
            held.clear();
            for (Held h : now) putBack(h);
        }
        if (!checks.isEmpty()) {
            List<Check> now = new ArrayList<>(checks);
            checks.clear();
            for (Check c : now) endIfSignless(c.level(), c.pos(), c.shopKey(), "its sign was removed without a player breaking it");
        }
        if (++ticks % SWEEP_TICKS == 0) sweep(event.getServer());
    }

    /** Ends the shops in loaded chunks whose sign was missing at this check and the one before. */
    private static void sweep(MinecraftServer server) {
        Shops shops = Shops.get();
        if (shops == null || shops.signCount() == 0) {
            missing.clear();
            return;
        }
        Set<String> nowMissing = new HashSet<>();
        for (SignShop shop : shops.signs()) {
            Optional<ServerLevel> level = ShopBlocks.level(server, shop.sign().dimension());
            BlockPos pos = ShopBlocks.pos(shop.sign());
            if (level.isEmpty() || !level.get().isLoaded(pos)) continue;
            boolean there = level.get().getBlockState(pos).getBlock() instanceof SignBlock;
            if (there) continue;
            if (StorageRules.endSignless(false, missing.contains(shop.key()))) {
                SignEvents.remove(shop, "its sign is gone (found missing at two checks in a row)");
            } else {
                nowMissing.add(shop.key());
            }
        }
        missing.clear();
        missing.addAll(nowMissing);
    }

    private static void endIfSignless(ServerLevel level, BlockPos pos, String key, String why) {
        Shops shops = Shops.get();
        if (shops == null || level.getBlockState(pos).getBlock() instanceof SignBlock) return;
        shops.sign(key).ifPresent(shop -> SignEvents.remove(shop, why));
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
                be.loadWithComponents(net.minecraft.world.level.storage.TagValueInput.create(
                    net.minecraft.util.ProblemReporter.DISCARDING, h.level().registryAccess(), h.data()));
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
