package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.Vec3;

import java.util.Optional;

/**
 * The changes the owner window makes to a sign shop. Each looks the shop up again, checks the
 * player may make the change ({@link OwnerMenuRules}, the same checks as the commands), writes the
 * sign and hologram, and records the change in {@code shops/records/changes}. Server thread only.
 */
final class ShopEdits {
    private static final String SHOP = "commands.neoessentials.shop.";
    static final String ADMIN_SETPRICE = "neoessentials.shop.admin.setprice";
    static final String SETPRICE = "neoessentials.shop.setprice";

    private ShopEdits() {}

    static OwnerMenuRules.Who who(ServerPlayer player, SignShop shop) {
        java.util.UUID id = player.getUUID();
        return new OwnerMenuRules.Who(shop.ownedBy(id), shop.admin(), shop.commandShop(), com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(player, 3),
            PermissionAPI.hasPermission(id, SignEvents.CREATE_ADMIN), PermissionAPI.hasPermission(id, SignEvents.ADMIN_REMOVE),
            PermissionAPI.hasPermission(id, ADMIN_SETPRICE), PermissionAPI.hasPermission(id, SETPRICE));
    }

    /** The shop as it is now, if it still exists and the player may do this to it; otherwise says why not. */
    static Optional<SignShop> current(ServerPlayer player, String key, OwnerMenuRules.Action action) {
        Shops shops = Shops.get();
        Optional<SignShop> shop = shops == null ? Optional.empty() : shops.sign(key);
        if (shop.isEmpty()) {
            tell(player, SHOP + "menu_shop_gone");
            return Optional.empty();
        }
        if (!OwnerMenuRules.allowed(action, who(player, shop.get()))) {
            tell(player, SHOP + "menu_not_allowed");
            return Optional.empty();
        }
        return shop;
    }

    /** Applies prices typed into chat. True if the shop changed. */
    static boolean prices(ServerPlayer player, String key, boolean buySide, String typed) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.PRICES);
        if (found.isEmpty()) return false;
        SignShop shop = found.get();
        OwnerMenuRules.Prices p = OwnerMenuRules.price(buySide, typed, shop.buy(), shop.sell(), shop.commandShop());
        if (!p.ok()) {
            tell(player, SHOP + "menu_" + p.problem());
            return false;
        }
        SignShop changed = shop.withPrices(p.buy(), p.sell());
        save(changed);
        ShopLifecycle.change(ShopLinks.who(player) + " set the " + (buySide ? "buy" : "sell") + " price to "
            + (buySide ? text(p.buy()) : text(p.sell())) + " in the owner window: " + SignEvents.describe(changed));
        tell(player, SHOP + "menu_prices_set", Economy.symbol(), text(changed.buy()), text(changed.sell()));
        return true;
    }

    /** Applies a quantity typed into chat. True if the shop changed. */
    static boolean quantity(ServerPlayer player, String key, String typed) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.QUANTITY);
        if (found.isEmpty()) return false;
        SignShop shop = found.get();
        OwnerMenuRules.Quantity q = OwnerMenuRules.quantity(typed, shop.quantity(), shop.commandShop());
        if (!q.ok()) {
            tell(player, SHOP + "menu_" + q.problem(), SignText.MAX_QUANTITY);
            return false;
        }
        SignShop changed = shop.withQuantity(q.quantity());
        save(changed);
        ShopLifecycle.change(ShopLinks.who(player) + " set the quantity to " + q.quantity() + " in the owner window: " + SignEvents.describe(changed));
        tell(player, SHOP + "menu_quantity_set", q.quantity());
        return true;
    }

    /** Sets the item to a copy of {@code held}. True if the shop changed. */
    static boolean item(ServerPlayer player, String key, ItemStack held) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.ITEM);
        if (found.isEmpty() || held.isEmpty()) return false;
        SignShop changed = found.get().withItem(Items.id(held), Items.components(held));
        save(changed);
        ShopLifecycle.change(ShopLinks.who(player) + " set the item in the owner window: " + SignEvents.describe(changed));
        tell(player, SHOP + "item_updated", Items.name(changed.item(), changed.components()));
        return true;
    }

    /** Switches the hologram on or off. */
    static boolean hologram(ServerPlayer player, String key) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.HOLOGRAM);
        if (found.isEmpty()) return false;
        SignShop.Hologram h = found.get().hologram();
        SignShop changed = found.get().withHologram(new SignShop.Hologram(!h.enabled(), h.x(), h.y(), h.z()));
        Shops.get().put(changed);
        ShopHolograms.refresh(changed);
        ShopLifecycle.change(ShopLinks.who(player) + " turned the hologram " + (changed.hologram().enabled() ? "on" : "off")
            + " in the owner window: " + SignEvents.describe(changed));
        tell(player, "commands.neoessentials.chestshop." + (changed.hologram().enabled() ? "hologram_enabled" : "hologram_removed"));
        return true;
    }

    /** Removes the shop. */
    static boolean remove(ServerPlayer player, String key) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.REMOVE);
        if (found.isEmpty()) return false;
        SignShop shop = found.get();
        SignEvents.remove(shop, "removed in the owner window by " + ShopLinks.who(player));
        tell(player, SHOP + "removed");
        return true;
    }

    /**
     * Opens the shop's storage block as if the player had right-clicked it from the sign's side.
     * Land claims and other protection mods are asked first, with the same event a click fires.
     * Some blocks have no window of their own; the player is told so.
     */
    static void openStorage(ServerPlayer player, String key) {
        Optional<SignShop> found = current(player, key, OwnerMenuRules.Action.OPEN_STORAGE);
        if (found.isEmpty()) return;
        SignShop shop = found.get();
        Optional<ServerLevel> level = ShopBlocks.level(player.level().getServer(), shop.chest().dimension());
        BlockPos pos = ShopBlocks.pos(shop.chest());
        if (level.isEmpty() || level.get() != com.zerog.neoessentials.util.LevelCompat.of(player) || !level.get().isLoaded(pos)) {
            tell(player, SHOP + "menu_storage_away");
            return;
        }
        BlockPos sign = ShopBlocks.pos(shop.sign());
        if (!SignEvents.mayOpen(player, level.get(), pos, sign)) {
            tell(player, SHOP + "storage_not_yours");
            return;
        }
        Direction face = Direction.getApproximateNearest((double) sign.getX() - pos.getX(), sign.getY() - pos.getY(), sign.getZ() - pos.getZ());
        BlockState state = level.get().getBlockState(pos);
        player.closeContainer();
        state.useWithoutItem(level.get(), player, new BlockHitResult(Vec3.atCenterOf(pos).relative(face, 0.5), face, pos, false));
        if (player.containerMenu == player.inventoryMenu) tell(player, SHOP + "menu_storage_no_window");
    }

    private static void save(SignShop changed) {
        Shops.get().put(changed);
        ShopBlocks.writeSign(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), changed);
        ShopHolograms.refresh(changed);
    }

    static String text(java.math.BigDecimal amount) {
        return amount == null ? "-" : amount.toPlainString();
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(MessageUtil.component(key, args));
    }
}
