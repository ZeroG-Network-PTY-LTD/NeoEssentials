package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.ClickEventCompat;
import com.zerog.neoessentials.util.ItemNames;
import com.zerog.neoessentials.util.LevelCompat;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.Place;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.CeilingHangingSignBlock;
import net.minecraft.world.level.block.SignBlock;
import net.minecraft.world.level.block.StandingSignBlock;
import net.minecraft.world.level.block.WallHangingSignBlock;
import net.minecraft.world.level.block.WallSignBlock;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.neoforged.bus.api.EventPriority;
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.fml.common.EventBusSubscriber;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.level.BlockEvent;
import net.neoforged.neoforge.event.level.ExplosionEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Sign shops in the world: making them from new signs, right-click to buy and left-click to
 * sell, and keeping signs and their storage blocks from being broken or opened by others. A
 * player shop's storage is any block that holds items ({@link ShopStorage}): a chest, a barrel,
 * or another mod's storage block.
 *
 * <p>A new sign is read a moment after it is placed, once its text has arrived: NeoForge 1.21.1
 * has no event for finished sign text. Signs are checked every 5 ticks for up to 30 seconds.
 */
@EventBusSubscriber(modid = "neoessentials")
public final class SignEvents {
    static final String CREATE = "neoessentials.shop.create";
    static final String CREATE_ADMIN = "neoessentials.shop.create.admin";
    static final String USE = "neoessentials.shop.use";
    static final String ADMIN_REMOVE = "neoessentials.shop.admin.remove";
    private static final String SHOP = "commands.neoessentials.shop.";
    private static final long WAIT_FOR_TEXT_MS = 30_000;
    /** Holding a mouse button fires a click event every few ticks; one trade per press. */
    private static final long CLICK_GAP_MS = 400;

    private record Placed(UUID player, long at) {}

    private static final Map<String, Placed> placed = new ConcurrentHashMap<>();
    private static final Map<UUID, Long> lastClick = new ConcurrentHashMap<>();
    private static int ticks;

    private SignEvents() {}

    static void forget(UUID player) { lastClick.remove(player); }

    // Making shops

    @SubscribeEvent
    public static void onPlace(BlockEvent.EntityPlaceEvent event) {
        if (!(event.getEntity() instanceof ServerPlayer player) || !(event.getLevel() instanceof ServerLevel level)) return;
        if (!(event.getPlacedBlock().getBlock() instanceof SignBlock)) {
            guardNeighbours(event, player, level);
            return;
        }
        placed.put(ShopBlocks.place(level, event.getPos()).key(), new Placed(player.getUUID(), System.currentTimeMillis()));
    }

    /**
     * Others may not place certain blocks right against a shop's storage block: another mod's block
     * with a block entity, or a chest that would join the shop's chest into a double chest. Some
     * mods reach a storage block from the block next to it without asking for its item handler,
     * so the {@link ShopChestGuard} can't stop them. See {@link StorageRules#mayPlaceNextTo}.
     * Signs are left to {@link #register}, which tells a player when a block already stocks
     * someone else's shop.
     */
    private static void guardNeighbours(BlockEvent.EntityPlaceEvent event, ServerPlayer player, ServerLevel level) {
        BlockState placed = event.getPlacedBlock();
        if (!placed.hasBlockEntity()) return;
        Shops shops = Shops.get();
        if (shops == null || shops.signCount() == 0) return;
        BlockPos pos = event.getPos();
        List<SignShop> next = new ArrayList<>();
        for (Direction d : Direction.values()) {
            BlockPos at = pos.relative(d);
            if (level.isLoaded(at)) next.addAll(ShopBlocks.shopsAtChest(shops, level, at));
        }
        if (next.isEmpty()) return;
        BlockPos other = ShopBlocks.otherHalf(placed, pos);
        boolean joins = other != null && level.isLoaded(other) && level.getBlockState(other).is(placed.getBlock())
            && !ShopBlocks.shopsAtChest(shops, level, other).isEmpty();
        boolean vanilla = "minecraft".equals(BuiltInRegistries.BLOCK.getKey(placed.getBlock()).getNamespace());
        if (StorageRules.mayPlaceNextTo(mayManage(player, next), true, vanilla, joins)) return;
        event.setCanceled(true);
        tell(player, SHOP + "storage_neighbour_protected");
    }

    @SubscribeEvent
    public static void onTick(ServerTickEvent.Post event) {
        if (++ticks % 5 != 0 || placed.isEmpty()) return;
        MinecraftServer server = event.getServer();
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Placed>> it = placed.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Placed> entry = it.next();
            Optional<Place> place = Place.parse(entry.getKey());
            Optional<ServerLevel> level = place.flatMap(p -> ShopBlocks.level(server, p.dimension()));
            if (now - entry.getValue().at() > WAIT_FOR_TEXT_MS || level.isEmpty()) {
                it.remove();
                continue;
            }
            BlockPos pos = ShopBlocks.pos(place.get());
            if (!level.get().isLoaded(pos) || !(level.get().getBlockEntity(pos) instanceof SignBlockEntity sign)) {
                it.remove();
                continue;
            }
            String[] lines = ShopBlocks.readSign(sign);
            if (!SignText.looksFilledIn(lines)) continue;
            it.remove();
            ServerPlayer player = server.getPlayerList().getPlayer(entry.getValue().player());
            if (player != null) register(player, level.get(), pos, lines);
        }
    }

    /** Makes the sign at {@code pos} a shop of {@code player}, or says why not. Also {@code /chestshop convert}. */
    static void register(ServerPlayer player, ServerLevel level, BlockPos pos, String[] lines) {
        Shops shops = Shops.get();
        if (shops == null) {
            tell(player, SHOP + "error", "the shops are not running");
            return;
        }
        boolean admin = SignText.wantsAdmin(lines);
        if (!PermissionAPI.hasPermission(player.getUUID(), admin ? CREATE_ADMIN : CREATE)) {
            tell(player, SHOP + (admin ? "no_permission_admin" : "no_permission"));
            return;
        }
        if (!admin) {
            int used = shops.ownedBy(player.getUUID()).size();
            int max = ShopLifecycle.maxShopsPerPlayer();
            if (max > 0 && used >= max) {
                tell(player, SHOP + "limit_reached", used, max);
                return;
            }
        }
        Place place = ShopBlocks.place(level, pos);
        if (shops.sign(place).isPresent()) {
            tell(player, SHOP + "sign_occupied");
            return;
        }
        SignText.Result result = SignText.parse(lines);
        ShopBlocks.NextTo nextTo = admin ? new ShopBlocks.NextTo(Optional.empty(), Optional.empty()) : ShopBlocks.storageNextTo(level, pos);
        Optional<BlockPos> chest = nextTo.storage();
        if (!result.ok()) {
            switch (result.problem()) {
                case COMMAND_NOT_ADMIN -> tell(player, SHOP + "cmd_sign_admin_only");
                case COMMAND_PRICE -> tell(player, SHOP + "cmd_sign_invalid");
                default -> {
                    if (!admin && chest.isEmpty()) noStorage(player, level, nextTo);
                    else tell(player, SHOP + "invalid_format");
                }
            }
            return;
        }
        SignText.Parsed parsed = result.parsed();
        String itemId = null;
        if (parsed.item() != null) {
            ItemStack item = ItemNames.resolve(parsed.item());
            if (item == null) {
                tell(player, SHOP + "item_not_found", parsed.item());
                tell(player, SHOP + "item_tip");
                return;
            }
            itemId = ItemNames.id(item);
        }
        if (!admin && chest.isEmpty()) {
            noStorage(player, level, nextTo);
            return;
        }
        if (chest.isPresent()) {
            for (SignShop other : ShopBlocks.shopsAtChest(shops, level, chest.get())) {
                if (!other.ownedBy(player.getUUID())) {
                    tell(player, SHOP + "chest_taken");
                    return;
                }
            }
        }
        SignShop shop = new SignShop(place, admin ? null : player.getUUID(),
            admin ? SignShop.ADMIN_NAME : player.getGameProfile().getName(), parsed.quantity(), parsed.buy(), parsed.sell(), itemId, null,
            chest.map(c -> ShopBlocks.place(level, c)).orElse(null),
            parsed.command() ? new SignShop.CommandSale(List.of(), false, null, parsed.commandLabel()) : null,
            SignShop.Hologram.OFF, Sales.NONE, 0);
        shops.put(shop);
        ShopBlocks.writeSign(level.getServer(), shop);
        ShopLifecycle.change(player.getGameProfile().getName() + " (" + player.getUUID() + ") made " + describe(shop));

        if (shop.commandShop()) {
            tell(player, SHOP + "cmd_sign_created");
        } else if (shop.pending()) {
            tell(player, SHOP + "frame_created");
        } else {
            tell(player, SHOP + "created");
            announcePrices(player, shop);
        }
        player.sendSystemMessage(MessageUtil.component(SHOP + "hologram_prompt_text").copy()
            .append(MessageUtil.component(SHOP + "hologram_prompt_button").copy()
                .withStyle(s -> s.withClickEvent(ClickEventCompat.create(ClickEvent.Action.RUN_COMMAND,
                    "/chestshop hologram enablepos " + pos.getX() + " " + pos.getY() + " " + pos.getZ()))
                    .withHoverEvent(new HoverEvent(HoverEvent.Action.SHOW_TEXT, MessageUtil.component(SHOP + "hologram_prompt_hover"))))));
    }

    /**
     * Why a new player shop sign found nothing to stock it: no block that holds items next to it,
     * or only blocks that hold items in a way a shop can't use (a hopper, a furnace).
     */
    private static void noStorage(ServerPlayer player, ServerLevel level, ShopBlocks.NextTo nextTo) {
        if (nextTo.unsupported().isPresent()) {
            tell(player, SHOP + "storage_unsupported", blockName(level.getBlockState(nextTo.unsupported().get()).getBlock()));
        } else {
            tell(player, SHOP + "no_storage");
        }
    }

    /**
     * A block's name for a message. The server may not have a mod's language file, and then the
     * name comes back as its translation key; the block's id reads better than that.
     */
    private static String blockName(net.minecraft.world.level.block.Block block) {
        String name = block.getName().getString();
        return name.equals(block.getDescriptionId()) ? BuiltInRegistries.BLOCK.getKey(block).toString() : name;
    }

    // Using shops

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Shops shops = Shops.get();
        if (shops == null) return;
        ServerLevel level = LevelCompat.of(player);
        boolean mainHand = event.getHand() == InteractionHand.MAIN_HAND;
        Optional<SignShop> shop = shops.sign(ShopBlocks.place(level, event.getPos()));
        if (shop.isPresent()) {
            event.setCanceled(true);
            if (mainHand && clickAllowed(player)) use(player, shop.get(), true, "sign");
            return;
        }
        // A shop's storage block opens only for its owner and for admins, with either hand.
        List<SignShop> users = ShopBlocks.shopsAtChest(shops, level, event.getPos());
        if (!users.isEmpty() && !mayManage(player, users)) {
            event.setCanceled(true);
            if (mainHand) tell(player, SHOP + "chest_protected");
        }
    }

    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (!(event.getEntity() instanceof ServerPlayer player)) return;
        Shops shops = Shops.get();
        if (shops == null) return;
        Optional<SignShop> shop = shops.sign(ShopBlocks.place(LevelCompat.of(player), event.getPos()));
        // Sneaking lets the swing through, so a shop sign can be broken at all.
        if (shop.isEmpty() || player.isShiftKeyDown()) return;
        event.setCanceled(true);
        if (clickAllowed(player)) use(player, shop.get(), false, "sign");
    }

    /**
     * A click on a shop's sign or hologram: right to buy, left to sell. The owner (or, for an admin
     * shop, anyone who may make admin shops) instead sets the item, or sees the shop's details.
     */
    static void use(ServerPlayer player, SignShop shop, boolean right, String via) {
        boolean manager = shop.admin() ? PermissionAPI.hasPermission(player.getUUID(), CREATE_ADMIN) : shop.ownedBy(player.getUUID());
        if (right && shop.pending()) {
            if (!manager) {
                tell(player, SHOP + "not_ready");
            } else if (player.getMainHandItem().isEmpty()) {
                if (via.equals("sign")) tell(player, SHOP + "hold_item_hint", "right-click", via);
                else tell(player, SHOP + "hold_item_hint_hologram");
            } else {
                SignShop set = setItem(player, shop, player.getMainHandItem());
                tell(player, SHOP + "item_set", Items.name(set.item(), set.components()));
                announcePrices(player, set);
                tell(player, SHOP + "now_active");
            }
            return;
        }
        if (right && manager && player.isShiftKeyDown() && !shop.commandShop()) {
            if (player.getMainHandItem().isEmpty()) {
                tell(player, SHOP + "hold_item_hint", "shift+right-click", via);
            } else {
                SignShop set = setItem(player, shop, player.getMainHandItem());
                tell(player, SHOP + "item_updated", Items.name(set.item(), set.components()));
            }
            return;
        }
        if (shop.ownedBy(player.getUUID())) {
            info(player, shop);
            return;
        }
        if (shop.pending()) {
            tell(player, SHOP + "not_ready");
            return;
        }
        if (!PermissionAPI.hasPermission(player.getUUID(), USE)) {
            tell(player, SHOP + "no_permission_use");
            return;
        }
        Trades.sign(player, shop.key(), right);
    }

    private static SignShop setItem(ServerPlayer player, SignShop shop, ItemStack held) {
        SignShop set = shop.withItem(ItemNames.id(held), Items.components(held));
        Shops.get().put(set);
        ShopBlocks.writeSign(player.getServer(), set);
        ShopHolograms.refresh(set);
        ShopLifecycle.change(player.getGameProfile().getName() + " (" + player.getUUID() + ") set the item of " + describe(set));
        return set;
    }

    static void info(ServerPlayer player, SignShop shop) {
        tell(player, SHOP + "info_header");
        tell(player, SHOP + "info_owner", shop.ownerName());
        String what = shop.commandShop() ? "[Command] " + shop.commands().label()
            : shop.pending() ? "?" : shop.quantity() + "x " + Items.name(shop.item(), shop.components());
        tell(player, SHOP + "info_item", what);
        announce(player, shop, "info_buy", "info_sell");
        if (shop.chest() != null) tell(player, SHOP + "info_chest", shop.chest().x(), shop.chest().y(), shop.chest().z());
    }

    private static void announcePrices(ServerPlayer player, SignShop shop) {
        if (shop.admin() && !shop.commandShop()) tell(player, SHOP + "admin_unlimited_stock");
        else announce(player, shop, "buy_price_announce", "sell_price_announce");
    }

    private static void announce(ServerPlayer player, SignShop shop, String buyKey, String sellKey) {
        if (shop.buy() != null) tell(player, SHOP + buyKey, Economy.symbol(), shop.buy().toPlainString());
        if (shop.sell() != null) tell(player, SHOP + sellKey, Economy.symbol(), shop.sell().toPlainString());
    }

    static boolean clickAllowed(ServerPlayer player) {
        long now = System.currentTimeMillis();
        Long last = lastClick.get(player.getUUID());
        if (last != null && now - last < CLICK_GAP_MS) return false;
        lastClick.put(player.getUUID(), now);
        return true;
    }

    // Protecting shops

    /** Others may not break a shop's sign, its storage block or the block holding the sign up. */
    @SubscribeEvent(priority = EventPriority.HIGH)
    public static void onBreakCheck(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        placed.remove(ShopBlocks.place(level, event.getPos()).key());
        Shops shops = Shops.get();
        if (shops == null) return;
        List<SignShop> hit = affected(shops, level, event.getPos());
        if (hit.isEmpty()) return;
        if (!(event.getPlayer() instanceof ServerPlayer player) || !mayManage(player, hit)) {
            event.setCanceled(true);
            if (event.getPlayer() instanceof ServerPlayer player) tell(player, SHOP + "cannot_break_other");
        }
    }

    /** Last, so a break that another mod cancels (a land claim) leaves the shop alone. */
    @SubscribeEvent(priority = EventPriority.LOWEST)
    public static void onBreakDone(BlockEvent.BreakEvent event) {
        if (!(event.getLevel() instanceof ServerLevel level) || !(event.getPlayer() instanceof ServerPlayer player)) return;
        Shops shops = Shops.get();
        if (shops == null) return;
        Place broken = ShopBlocks.place(level, event.getPos());
        List<BlockPos> halves = ShopBlocks.chestHalves(level, event.getPos());
        int removed = 0;
        for (SignShop shop : affected(shops, level, event.getPos())) {
            boolean chestOnly = !shop.sign().equals(broken) && !supports(level, event.getPos(), shop);
            if (chestOnly && halves.size() == 2) {
                // The other half of the double chest stays, and the shop keeps trading from it.
                if (shop.chest().equals(broken)) {
                    SignShop moved = new SignShop(shop.sign(), shop.owner(), shop.ownerName(), shop.quantity(), shop.buy(), shop.sell(),
                        shop.item(), shop.components(), ShopBlocks.place(level, halves.get(1)), shop.commands(), shop.hologram(),
                        shop.sales(), shop.lowStockAt());
                    shops.put(moved);
                }
                continue;
            }
            remove(shop, player.getGameProfile().getName() + " (" + player.getUUID() + ") broke it");
            removed++;
        }
        if (removed > 0) tell(player, SHOP + "removed");
    }

    /** Explosions leave shop signs, their storage blocks and the blocks holding the signs up standing. */
    @SubscribeEvent
    public static void onExplosion(ExplosionEvent.Detonate event) {
        if (!(event.getLevel() instanceof ServerLevel level)) return;
        Shops shops = Shops.get();
        if (shops == null || shops.signCount() == 0) return;
        event.getAffectedBlocks().removeIf(pos -> !affected(shops, level, pos).isEmpty());
    }

    /** Removes a shop and its hologram. Server thread. */
    static void remove(SignShop shop, String why) {
        Shops shops = Shops.get();
        if (shops == null || shops.remove(shop.key()).isEmpty()) return;
        ShopHolograms.delete(shop);
        ShopLifecycle.change("Removed " + describe(shop) + ": " + why);
    }

    /** The shops a block belongs to: as the sign, as the storage block (either half of a double chest), or as what holds the sign up. */
    private static List<SignShop> affected(Shops shops, ServerLevel level, BlockPos pos) {
        Map<String, SignShop> found = new LinkedHashMap<>();
        shops.sign(ShopBlocks.place(level, pos)).ifPresent(s -> found.put(s.key(), s));
        for (SignShop s : ShopBlocks.shopsAtChest(shops, level, pos)) found.put(s.key(), s);
        for (Direction d : Direction.values()) {
            shops.sign(ShopBlocks.place(level, pos.relative(d))).ifPresent(s -> {
                if (supports(level, pos, s)) found.put(s.key(), s);
            });
        }
        return new ArrayList<>(found.values());
    }

    /** Whether the block at {@code pos} holds up the shop's sign, so breaking it would break the sign. */
    private static boolean supports(ServerLevel level, BlockPos pos, SignShop shop) {
        BlockPos sign = ShopBlocks.pos(shop.sign());
        if (!shop.sign().dimension().equals(level.dimension().location().toString()) || !level.isLoaded(sign)) return false;
        BlockState state = level.getBlockState(sign);
        if (state.getBlock() instanceof WallSignBlock) return pos.equals(sign.relative(state.getValue(WallSignBlock.FACING).getOpposite()));
        if (state.getBlock() instanceof StandingSignBlock) return pos.equals(sign.below());
        if (state.getBlock() instanceof CeilingHangingSignBlock) return pos.equals(sign.above());
        if (state.getBlock() instanceof WallHangingSignBlock) {
            Direction facing = state.getValue(WallHangingSignBlock.FACING);
            return pos.equals(sign.relative(facing.getClockWise())) || pos.equals(sign.relative(facing.getCounterClockWise()));
        }
        return false;
    }

    private static boolean mayManage(ServerPlayer player, List<SignShop> shops) {
        if (PermissionAPI.hasPermission(player.getUUID(), ADMIN_REMOVE)) return true;
        for (SignShop s : shops) {
            if (!s.ownedBy(player.getUUID())) return false;
        }
        return true;
    }

    static String describe(SignShop s) {
        String what = s.commandShop() ? "[Command] " + s.commands().label() : s.pending() ? "item not picked yet" : s.quantity() + "x " + s.item();
        return (s.admin() ? "admin shop" : "shop of " + s.ownerName() + " (" + s.owner() + ")") + " at " + s.key() + ": " + what
            + ", buy " + (s.buy() == null ? "-" : s.buy().toPlainString()) + ", sell " + (s.sell() == null ? "-" : s.sell().toPlainString())
            + (s.chest() == null ? "" : ", chest " + s.chest().key());
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(MessageUtil.component(key, args));
    }
}
