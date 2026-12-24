package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Blocks the owner placed against a shop's storage block and linked to the shop, so they may
 * take items out of it (a hopper under the shop that feeds the owner's sorting system, a pipe of
 * another mod). Everything else only gets the stock-only view of {@link ShopChestGuard}.
 *
 * <p>Only blocks with a block entity count, since only those move items. A block is recorded
 * when the shop's owner places it against the storage block while the shop exists. Who placed a
 * block before the shop was made can't be proven, so such a block has to be placed again. A
 * recorded block is linked from the owner window, with {@code /chestshop link} while looking at
 * it, or by sneak-right-clicking it with both hands empty. Breaking or replacing it drops the
 * record and the link. The block id is kept with the record, and linking also writes a small mark
 * into the block's own saved data. A block swapped in without a break or placement (by a command,
 * a structure or a machine) has neither, so it is not trusted, even if it is the same kind of
 * block. Linked blocks are also kept from explosions and block-breaking mobs, like shop blocks.
 *
 * <p>Others may not open a linked block's window or place a block that moves items (or a rail,
 * for a hopper minecart) against it, since either would let them take the shop's items from it.
 *
 * <p>Server thread only.
 */
final class ShopLinks {
    private static final String SHOP = "commands.neoessentials.shop.";
    /** In the linked block entity's NeoForge data: the place key of the block, written when it is linked. */
    static final String MARK = "neoessentials_shop_link";

    private ShopLinks() {}

    static String blockId(BlockState state) {
        return BuiltInRegistries.BLOCK.getKey(state.getBlock()).toString();
    }

    /**
     * Whether the item handler of the shop storage at {@code storage} is asked from the side of a
     * block linked to a shop there. Asked by the guard, only for shop storage.
     */
    static boolean linkedSide(Shops shops, ServerLevel level, BlockPos storage, Direction side) {
        if (side == null) return false;
        BlockPos at = storage.relative(side);
        Place place = ShopBlocks.place(level, at);
        if (shops.atNeighbour(place).isEmpty() || !level.isLoaded(at)) return false;
        String there = blockId(level.getBlockState(at));
        boolean marked = marked(level, at, place);
        for (SignShop shop : ShopBlocks.shopsAtChest(shops, level, storage)) {
            Optional<SignShop.Neighbour> n = shop.neighbourAt(place);
            if (n.isPresent() && StorageRules.linkedNow(true, n.get().linked(), n.get().block(), there, marked)) return true;
        }
        return false;
    }

    /**
     * The shops the block at {@code pos} is linked to right now (same block, still marked). Empty
     * for almost every block, after one map look-up.
     */
    static List<SignShop> linkedShops(Shops shops, ServerLevel level, BlockPos pos) {
        Place place = ShopBlocks.place(level, pos);
        List<SignShop> recorded = shops.atNeighbour(place);
        if (recorded.isEmpty() || !level.isLoaded(pos)) return List.of();
        String there = blockId(level.getBlockState(pos));
        boolean marked = marked(level, pos, place);
        List<SignShop> linked = new ArrayList<>();
        for (SignShop shop : recorded) {
            Optional<SignShop.Neighbour> n = shop.neighbourAt(place);
            if (n.isPresent() && StorageRules.linkedNow(true, n.get().linked(), n.get().block(), there, marked)) linked.add(shop);
        }
        return linked;
    }

    /** Whether the block entity at {@code pos} carries the link mark for that very spot. */
    static boolean marked(ServerLevel level, BlockPos pos, Place place) {
        BlockEntity be = level.getBlockEntity(pos);
        return be != null && place.key().equals(com.zerog.neoessentials.util.CompoundTagCompat.getString(be.getPersistentData(), MARK));
    }

    private static void mark(ServerLevel level, BlockPos pos, Place place, boolean on) {
        if (!level.isLoaded(pos)) return;
        BlockEntity be = level.getBlockEntity(pos);
        if (be == null) return;
        if (on) be.getPersistentData().putString(MARK, place.key());
        else be.getPersistentData().remove(MARK);
        be.setChanged();
    }

    /**
     * Drops the records at {@code pos} that say linked while the block there is no longer the
     * linked one (replaced without a break or placement event). They grant nothing already; this
     * keeps the owner window honest and makes the owner place the block again before linking.
     */
    static void pruneStale(Shops shops, ServerLevel level, BlockPos pos) {
        Place place = ShopBlocks.place(level, pos);
        List<SignShop> recorded = shops.atNeighbour(place);
        if (recorded.isEmpty() || !level.isLoaded(pos)) return;
        String there = blockId(level.getBlockState(pos));
        boolean marked = marked(level, pos, place);
        boolean stale = recorded.stream().anyMatch(s -> s.neighbourAt(place)
            .map(n -> n.linked() && !StorageRules.linkedNow(true, true, n.block(), there, marked)).orElse(false));
        if (stale) forget(shops, level, place, "the block there was replaced without being broken");
    }

    /** The player shops whose storage block (either half) touches {@code pos}, not counting a storage block itself. */
    static List<SignShop> shopsTouching(Shops shops, ServerLevel level, BlockPos pos) {
        Map<String, SignShop> found = new LinkedHashMap<>();
        if (!ShopBlocks.shopsAtChest(shops, level, pos).isEmpty()) return List.of();
        for (Direction d : Direction.values()) {
            BlockPos at = pos.relative(d);
            if (!level.isLoaded(at)) continue;
            for (SignShop s : ShopBlocks.shopsAtChest(shops, level, at)) {
                if (!s.admin() && s.chest() != null) found.put(s.key(), s);
            }
        }
        return new ArrayList<>(found.values());
    }

    /**
     * A block was placed (and no other mod refused it). Records it for the owner's shops it
     * touches, unlinked, and drops any older record of the spot: the block it named is gone.
     */
    static void placed(ServerPlayer player, ServerLevel level, BlockPos pos, BlockState state) {
        Shops shops = Shops.get();
        if (shops == null || shops.signCount() == 0) return;
        Place place = ShopBlocks.place(level, pos);
        forget(shops, level, place, "another block was placed there by " + who(player));
        if (!state.hasBlockEntity() || state.getBlock() instanceof SignBlock) return;
        for (SignShop shop : shopsTouching(shops, level, pos)) {
            if (!StorageRules.recordPlacement(shop.ownedBy(player.getUUID()), state.hasBlockEntity())) continue;
            List<SignShop.Neighbour> list = new ArrayList<>(shop.neighbours());
            list.removeIf(n -> n.pos().equals(place));
            list.add(new SignShop.Neighbour(place, blockId(state), false));
            shops.put(shop.withNeighbours(list));
            ShopLifecycle.change(who(player) + " placed " + blockId(state) + " at " + place.key() + " against the storage of "
                + SignEvents.describe(shop) + "; it can be linked");
        }
    }

    /** A block was broken: drops the record and any link of that spot. */
    static void broken(ServerLevel level, BlockPos pos, String why) {
        Shops shops = Shops.get();
        if (shops == null) return;
        forget(shops, level, ShopBlocks.place(level, pos), why);
    }

    private static void forget(Shops shops, ServerLevel level, Place place, String why) {
        for (SignShop shop : shops.atNeighbour(place)) {
            Optional<SignShop.Neighbour> n = shop.neighbourAt(place);
            List<SignShop.Neighbour> list = new ArrayList<>(shop.neighbours());
            list.removeIf(x -> x.pos().equals(place));
            shops.put(shop.withNeighbours(list));
            if (n.isPresent() && n.get().linked()) {
                ShopChestGuard.changed(level.getServer(), shop.chest());
                ShopLifecycle.change("Unlinked " + n.get().block() + " at " + place.key() + " from " + SignEvents.describe(shop) + ": " + why);
            }
        }
    }

    /** Whether the block at {@code pos} is linked to a shop that the player does not manage, so they may not break it. */
    static boolean linkedToOthers(ServerLevel level, BlockPos pos, ServerPlayer player) {
        Shops shops = Shops.get();
        if (shops == null) return false;
        List<SignShop> linked = linkedShops(shops, level, pos);
        if (linked.isEmpty()) return false;
        return !mayManage(player, linked);
    }

    /**
     * Whether the player may use a linked block that stocks these shops: open it, break it, build
     * against it. The owner of every one of them, or a shop admin. Null (no player) may not.
     */
    static boolean mayManage(ServerPlayer player, List<SignShop> shops) {
        if (player == null) return false;
        if (PermissionAPI.hasPermission(player.getUUID(), SignEvents.ADMIN_REMOVE)) return true;
        return shops.stream().allMatch(s -> s.ownedBy(player.getUUID()));
    }

    /** How a block next to a shop's storage stands, for the owner window. */
    enum State { LINKED, LINKABLE, CHANGED, NOT_PLACED_BY_OWNER }

    record Candidate(BlockPos pos, BlockState block, State state) {}

    /** The blocks with a block entity touching the shop's storage block (either half), signs and the storage itself left out. */
    static List<Candidate> candidates(ServerLevel level, SignShop shop) {
        List<Candidate> list = new ArrayList<>();
        if (shop.chest() == null) return list;
        BlockPos storage = ShopBlocks.pos(shop.chest());
        if (!level.isLoaded(storage)) return list;
        List<BlockPos> halves = ShopBlocks.chestHalves(level, storage);
        List<BlockPos> seen = new ArrayList<>();
        for (BlockPos half : halves) {
            for (Direction d : Direction.values()) {
                BlockPos at = half.relative(d);
                if (halves.contains(at) || seen.contains(at) || !level.isLoaded(at)) continue;
                seen.add(at);
                BlockState state = level.getBlockState(at);
                if (!state.hasBlockEntity() || state.getBlock() instanceof SignBlock) continue;
                Place place = ShopBlocks.place(level, at);
                Optional<SignShop.Neighbour> n = shop.neighbourAt(place);
                State s;
                if (n.isEmpty()) s = State.NOT_PLACED_BY_OWNER;
                else if (!n.get().block().equals(blockId(state))) s = State.CHANGED;
                else if (!n.get().linked()) s = State.LINKABLE;
                else s = marked(level, at, place) ? State.LINKED : State.CHANGED;
                list.add(new Candidate(at, state, s));
            }
        }
        return list;
    }

    /**
     * Links or unlinks the block at {@code pos} for every shop of the storage block it touches.
     * Linking: the owner only, and only a block the shop recorded them placing. Unlinking: the
     * owner, or a shop admin. Says what happened. Returns true if something changed.
     */
    static boolean toggle(ServerPlayer player, ServerLevel level, BlockPos pos) {
        Shops shops = Shops.get();
        if (shops == null) return false;
        pruneStale(shops, level, pos);
        List<SignShop> around = shopsTouching(shops, level, pos);
        if (around.isEmpty()) {
            tell(player, SHOP + "link_not_next_to");
            return false;
        }
        Place place = ShopBlocks.place(level, pos);
        BlockState state = level.getBlockState(pos);
        String there = blockId(state);
        UUID me = player.getUUID();
        List<SignShop> linkedHere = around.stream().filter(s -> s.neighbourAt(place).map(SignShop.Neighbour::linked).orElse(false)).toList();
        if (!linkedHere.isEmpty()) {
            boolean mayUnlink = linkedHere.stream().allMatch(s -> s.ownedBy(me)) || PermissionAPI.hasPermission(me, SignEvents.ADMIN_REMOVE)
                || com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(player, 3);
            if (!mayUnlink) {
                tell(player, SHOP + "link_not_owner");
                return false;
            }
            for (SignShop shop : linkedHere) setLinked(shops, level, shop, place, false, who(player));
            tell(player, SHOP + "link_removed", blockName(state));
            return true;
        }
        // A block between two shops links only to the player's own: the other storage is not theirs to open.
        List<SignShop> mine = around.stream().filter(s -> s.ownedBy(me)).toList();
        boolean recorded = !mine.isEmpty() && mine.stream().allMatch(s -> s.neighbourAt(place).isPresent());
        boolean same = !mine.isEmpty() && mine.stream().allMatch(s -> s.neighbourAt(place).map(n -> n.block().equals(there)).orElse(false));
        StorageRules.LinkCheck check = StorageRules.mayLink(!mine.isEmpty(), true, state.hasBlockEntity(), recorded, same);
        switch (check) {
            case OK -> {
                for (SignShop shop : mine) setLinked(shops, level, shop, place, true, who(player));
                tell(player, SHOP + "link_added", blockName(state));
                return true;
            }
            case NOT_OWNER -> tell(player, SHOP + "link_not_owner");
            case NOT_NEXT_TO -> tell(player, SHOP + "link_not_next_to");
            case NOTHING_TO_LINK -> tell(player, SHOP + "link_nothing", blockName(state));
            case NOT_PLACED_BY_OWNER -> tell(player, SHOP + "link_not_placed", blockName(state));
            case CHANGED -> tell(player, SHOP + "link_changed", blockName(state));
        }
        return false;
    }

    private static void setLinked(Shops shops, ServerLevel level, SignShop shop, Place place, boolean linked, String by) {
        SignShop current = shops.sign(shop.key()).orElse(shop);
        List<SignShop.Neighbour> list = new ArrayList<>();
        for (SignShop.Neighbour n : current.neighbours()) list.add(n.pos().equals(place) ? n.withLinked(linked) : n);
        shops.put(current.withNeighbours(list));
        // Marks stay while any shop of this storage still links the block (a double chest with two shops).
        boolean stillLinked = linked || shops.atNeighbour(place).stream()
            .anyMatch(s -> s.neighbourAt(place).map(SignShop.Neighbour::linked).orElse(false));
        mark(level, ShopBlocks.pos(place), place, stillLinked);
        ShopChestGuard.changed(level.getServer(), current.chest());
        ShopLifecycle.change(by + (linked ? " linked " : " unlinked ") + current.neighbourAt(place).map(SignShop.Neighbour::block).orElse("?")
            + " at " + place.key() + (linked ? " to " : " from ") + SignEvents.describe(current));
    }

    static String blockName(BlockState state) {
        String name = state.getBlock().getName().getString();
        return name.equals(state.getBlock().getDescriptionId()) ? blockId(state) : name;
    }

    static String who(ServerPlayer player) {
        return player.getGameProfile().name() + " (" + player.getUUID() + ")";
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(MessageUtil.component(key, args));
    }
}
