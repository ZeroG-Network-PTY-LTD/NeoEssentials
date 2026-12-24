package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.shop.events.ShopTransactionEvent;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.SaveNow;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.item.ItemEntity;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import java.math.BigDecimal;
import java.time.LocalTime;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * Runs trades on the server thread, in this order: check the goods, settle the money in one
 * payment, then move the goods, which were checked a moment before in the same tick. If the
 * goods still come up short, the money is undone with a second payment. When the database
 * does not confirm a payment, no goods move and the trade log says how an admin can undo it.
 * Items that don't fit the customer are dropped at the customer, never deleted. A sale whose
 * goods don't all fit the storage after all is undone, goods and money. Only a storage that
 * breaks the rules (gives back less or more than it should) leaves items on the ground beside
 * it. The shop's storage can be any block that holds items ({@link ShopStorage}). After the
 * goods moved, the customer's file and the storage block's chunk are saved at once, as the
 * payment already is, so a crash can't roll the goods back behind it.
 *
 * <p>Other mods hear of each trade through {@link ShopApiEvents}: once before the money moves (and
 * may stop it), once after the goods moved and the old {@code ShopTransactionEvent}. A listener of
 * the old event that throws is logged, so it can't keep the new one from firing.
 */
@SuppressWarnings("deprecation") // ShopTransactionEvent still fires for old listeners
final class Trades {
    private static final String SHOP = "commands.neoessentials.shop.";

    private Trades() {}

    // Sign shops

    static void sign(ServerPlayer player, String key, boolean customerBuys) {
        Shops shops = Shops.get();
        MinecraftServer server = player.getServer();
        if (shops == null || server == null) return;
        Optional<SignShop> found = shops.sign(key);
        if (found.isEmpty()) return;
        SignShop shop = found.get();
        if (customerBuys && !shop.sells()) {
            tell(player, SHOP + "no_sell_price");
            return;
        }
        if (!customerBuys && (!shop.buys() || shop.commandShop())) {
            tell(player, SHOP + "no_buy_price");
            return;
        }
        if (shop.commandShop()) {
            SignShop.CommandSale sale = shop.commands();
            commandSale(player, sale.commands(), sale.runAsPlayer(), sale.permission(), sale.label(), shop.buy(), key,
                "sign shop " + key, key, done -> recordSale(shops, key, done),
                ShopApiEvents.Trade.sign(player, shop, true, ItemStack.EMPTY, 1, shop.buy()));
            return;
        }
        ItemStack target = Items.stack(shop);
        if (target.isEmpty()) {
            tell(player, SHOP + "item_unresolved");
            return;
        }
        int quantity = shop.quantity();
        Optional<ShopStorage> chest = shop.admin() ? Optional.empty() : ShopBlocks.chest(server, shop.chest());
        OptionalInt stock = chest.map(c -> OptionalInt.of(c.count(target))).orElse(OptionalInt.empty());
        int chestRoom = chest.map(c -> c.room(target, quantity)).orElse(0);
        int has = Items.count(player.getInventory(), target);
        int room = Items.room(player.getInventory(), target, quantity);
        Optional<Deal.Problem> problem = Deal.check(customerBuys, shop.admin(), quantity, stock, chestRoom, has, room);
        if (problem.isPresent()) {
            tell(player, switch (problem.get()) {
                case NO_CHEST -> SHOP + "no_linked_chest";
                case OUT_OF_STOCK -> SHOP + "buy_fail_stock";
                case CUSTOMER_FULL -> SHOP + "inventory_full";
                case CUSTOMER_LACKS_ITEMS -> SHOP + "sell_fail_items";
                case CHEST_FULL -> SHOP + "sell_fail_space";
            });
            return;
        }
        BigDecimal base = customerBuys ? shop.buy() : shop.sell();
        BigDecimal price = ShopLifecycle.pricing().price(base, customerBuys, quantity, stock, LocalTime.now().getHour());
        String itemName = target.getHoverName().getString();
        if (customerBuys && !confirmed(player, key + ":" + quantity + ":" + shop.item() + ":" + shop.components(), price, quantity + "x " + itemName)) return;
        ShopApiEvents.Trade trade = ShopApiEvents.Trade.sign(player, shop, customerBuys, target.copyWithCount(quantity), quantity, price);
        if (!ShopApiEvents.allowed(trade)) return;

        String side = customerBuys ? "buy" : "sell";
        String note = side + " " + quantity + "x " + Items.id(target) + " at sign shop " + key;
        ShopMoney.Outcome outcome = ShopMoney.settle(customerBuys, player.getUUID(), shop.owner(), price,
            customerBuys ? Deal.BUY : Deal.SELL, note, SHOP + "buy_fail_no_money", SHOP + "sell_fail_funds");
        if (!paid(player, outcome, note)) return;
        ShopMoney.Paid paid = (ShopMoney.Paid) outcome;
        long seq = paid.seq();

        // The goods, checked above in this same tick.
        if (customerBuys) {
            List<ItemStack> taken = chest.isPresent() ? chest.get().take(target, quantity) : Items.fresh(target, quantity);
            if (Items.total(taken) < quantity) {
                chest.ifPresent(c -> dropAtChest(server, shop, c.put(taken)));
                ShopMoney.reverse(paid, true, player.getUUID(), shop.owner(), price, "goods missing, " + note);
                tell(player, SHOP + "buy_fail_stock");
                return;
            }
            // A storage that handed out more than asked, and would not take the extra back: the extra stays the owner's.
            StorageMoves.Split<ItemStack> goods = StorageMoves.split(ShopStorage.STACKS, taken, quantity);
            dropAtChest(server, shop, goods.rest());
            Items.give(player, goods.first());
        } else {
            List<ItemStack> goods = Items.take(player.getInventory(), target, quantity);
            if (Items.total(goods) < quantity) {
                Items.give(player, goods);
                ShopMoney.reverse(paid, false, player.getUUID(), shop.owner(), price, "goods missing, " + note);
                tell(player, SHOP + "sell_fail_items");
                return;
            }
            if (chest.isPresent()) {
                StorageMoves.Stored<ItemStack> stored = chest.get().putAll(goods);
                dropAtChest(server, shop, stored.spilled());
                if (stored.undone()) {
                    // The storage said it had room, then did not (slots that share one space): undo the sale.
                    Items.give(player, stored.returned());
                    ShopMoney.reverse(paid, false, player.getUUID(), shop.owner(), price, "storage full, " + note);
                    tell(player, SHOP + "sell_fail_space");
                    return;
                }
            }
        }
        SaveNow.player(player);
        if (chest.isPresent()) saveChest(server, shop);

        recordSale(shops, key, price);
        String shown = ShopMoney.format(price);
        ShopLifecycle.trade(player.getGameProfile().getName() + " (" + player.getUUID() + ") " + (customerBuys ? "bought" : "sold")
            + " " + quantity + "x " + Items.id(target) + (shop.components() == null ? "" : " (with data)") + " for " + shown
            + (customerBuys ? " from " : " to ") + side(shop) + " at sign shop " + key + transaction(seq));
        if (customerBuys) {
            player.sendSystemMessage(MessageUtil.component(SHOP + "buy_success", quantity, itemName, Economy.symbol(), plain(shown), shop.ownerName()));
            chest.ifPresent(c -> warnLowStock(server, shop, c.count(target), itemName));
        } else {
            player.sendSystemMessage(MessageUtil.component(SHOP + "sell_success_simple", quantity, itemName, Economy.symbol(), plain(shown)));
        }
        Shops.get().sign(key).ifPresent(now -> ApiEvents.after(NeoForge.EVENT_BUS, new ShopTransactionEvent(EventCopy.of(now), player.getUUID(),
            customerBuys ? ShopTransactionEvent.Type.BUY : ShopTransactionEvent.Type.SELL, price, quantity)));
        ShopApiEvents.done(trade, seq);
    }

    // NPC shops

    /**
     * One click in an NPC shop. {@code shown} is the listing the menu showed; if the shop changed
     * since, nothing is traded, so a click never buys something other than what was on screen.
     */
    static boolean npc(ServerPlayer player, UUID shopId, int slot, NpcShop.Listing shown, boolean customerBuys, boolean stack) {
        Shops shops = Shops.get();
        if (shops == null) return false;
        Optional<NpcShop> found = shops.npc(shopId);
        if (found.isEmpty() || slot >= found.get().listings().size() || !found.get().listings().get(slot).equals(shown)) return false;
        NpcShop shop = found.get();
        NpcShop.Listing listing = shown;
        String key = "npc shop " + shop.id() + " slot " + (slot + 1);
        if (listing.commandListing()) {
            if (!customerBuys) return true;
            if (!listing.forSale()) {
                tell(player, SHOP + "item_not_for_sale");
                return true;
            }
            String label = NpcMenu.label(listing);
            commandSale(player, listing.commands(), listing.runAsPlayer(), listing.permission(), label, listing.buy(),
                shop.id() + ":" + slot, key, null, price -> recordNpcSale(shops, shopId, price),
                ShopApiEvents.Trade.npc(player, shop, slot, true, ItemStack.EMPTY, 1, listing.buy()));
            return true;
        }
        if (customerBuys ? !listing.forSale() : !listing.bought()) {
            tell(player, SHOP + "item_not_for_sale");
            return true;
        }
        ItemStack target = Items.stack(listing);
        if (target.isEmpty()) {
            tell(player, SHOP + "item_unresolved");
            return true;
        }
        int sets = Deal.sets(stack, target.getMaxStackSize(), listing.quantity());
        if (!customerBuys) sets = Math.min(sets, Items.count(player.getInventory(), target) / listing.quantity());
        if (sets < 1) {
            tell(player, SHOP + "npc_not_enough_items");
            return true;
        }
        int amount = sets * listing.quantity();
        if (customerBuys && Items.room(player.getInventory(), target, amount) < amount) {
            tell(player, SHOP + "inventory_full");
            return true;
        }
        BigDecimal price = (customerBuys ? listing.buy() : listing.sell()).multiply(BigDecimal.valueOf(sets));
        String label = NpcMenu.label(listing);
        if (customerBuys && !confirmed(player, shop.id() + ":" + slot + ":" + sets, price, amount + "x " + label)) return true;
        ShopApiEvents.Trade trade = ShopApiEvents.Trade.npc(player, shop, slot, customerBuys, target.copyWithCount(amount), amount, price);
        if (!ShopApiEvents.allowed(trade)) return true;

        String note = (customerBuys ? "buy " : "sell ") + amount + "x " + listing.itemId() + " at " + key + " (" + shop.name() + ")";
        ShopMoney.Outcome outcome = ShopMoney.settle(customerBuys, player.getUUID(), null, price,
            customerBuys ? Deal.BUY : Deal.SELL, note, SHOP + "npc_not_enough_money", SHOP + "payment_failed");
        if (!paid(player, outcome, note)) return true;
        ShopMoney.Paid paid = (ShopMoney.Paid) outcome;
        long seq = paid.seq();

        if (customerBuys) {
            Items.give(player, Items.fresh(target, amount));
        } else {
            List<ItemStack> goods = Items.take(player.getInventory(), target, amount);
            if (Items.total(goods) < amount) {
                Items.give(player, goods);
                ShopMoney.reverse(paid, false, player.getUUID(), null, price, "goods missing, " + note);
                tell(player, SHOP + "npc_not_enough_items");
                return true;
            }
            // NPC shops have unlimited stock: what they buy is gone, like an admin sign shop's.
        }
        SaveNow.player(player);
        recordNpcSale(shops, shopId, price);
        String shownPrice = ShopMoney.format(price);
        ShopLifecycle.trade(player.getGameProfile().getName() + " (" + player.getUUID() + ") " + (customerBuys ? "bought" : "sold")
            + " " + amount + "x " + listing.itemId() + (listing.components() == null ? "" : " (with data)") + " for " + shownPrice
            + (customerBuys ? " from " : " to ") + "the server at " + key + " (" + shop.name() + ")" + transaction(seq));
        player.sendSystemMessage(MessageUtil.component(SHOP + (customerBuys ? "npc_bought" : "npc_sold"), amount, label, shownPrice));
        ApiEvents.after(NeoForge.EVENT_BUS, new ShopTransactionEvent(null, player.getUUID(),
            customerBuys ? ShopTransactionEvent.Type.BUY : ShopTransactionEvent.Type.SELL, price, amount));
        ShopApiEvents.done(trade, seq);
        return true;
    }

    // Shared

    /**
     * Pays for commands and runs them, after checking they can run. Sign and NPC command sales.
     *
     * @param signKey the sign shop, for the event; null for an NPC shop
     * @param trade   the sale as the API's shop events describe it
     */
    private static void commandSale(ServerPlayer player, List<String> commands, boolean runAsPlayer, String permission, String label,
                                    BigDecimal price, String confirmKey, String where, String signKey,
                                    java.util.function.Consumer<BigDecimal> sold, ShopApiEvents.Trade trade) {
        String refusal = PaidCommands.refusal(player, commands, runAsPlayer, permission, label);
        if (refusal != null) {
            tell(player, refusal, label);
            return;
        }
        if (!confirmed(player, confirmKey, price, label)) return;
        if (!ShopApiEvents.allowed(trade)) return;
        String note = "commands '" + label + "' at " + where;
        ShopMoney.Outcome outcome = ShopMoney.settle(true, player.getUUID(), null, price, Deal.COMMAND, note,
            SHOP + "buy_fail_no_money", SHOP + "payment_failed");
        if (!paid(player, outcome, note)) return;
        ShopMoney.Paid paid = (ShopMoney.Paid) outcome;
        if (PaidCommands.run(player, commands, runAsPlayer, label) == 0) {
            refund(player, paid, price, label, where);
            return;
        }
        sold.accept(price);
        String shown = ShopMoney.format(price);
        ShopLifecycle.trade(player.getGameProfile().getName() + " (" + player.getUUID() + ") bought '" + label + "' for " + shown
            + " from the server at " + where + transaction(paid.seq()) + "; ran: " + String.join(" | ", commands));
        player.sendSystemMessage(MessageUtil.component(SHOP + "cmd_bought", label, shown));
        Shops shops = Shops.get();
        Optional<SignShop> sign = shops == null || signKey == null ? Optional.empty() : shops.sign(signKey);
        ApiEvents.after(NeoForge.EVENT_BUS, new ShopTransactionEvent(sign.map(EventCopy::of).orElse(null), player.getUUID(),
            ShopTransactionEvent.Type.BUY, price, 1));
        ShopApiEvents.done(trade, paid.seq());
    }

    /**
     * None of the bought commands worked: pays the sale back as an undo of its transaction, which
     * other mods can't cancel, so the records show both, and tells the buyer. A free sale (no
     * transaction) has nothing to pay back; one that can't be paid back is written down for an admin.
     */
    private static void refund(ServerPlayer player, ShopMoney.Paid paid, BigDecimal price, String label, String where) {
        String who = player.getGameProfile().getName() + " (" + player.getUUID() + ")";
        if (paid.seq() <= 0 && ShopMoney.bankPays()) {
            ShopLifecycle.trade(who + " got '" + label + "' for free at " + where + ", but none of its commands worked");
            tell(player, SHOP + "cmd_failed", label);
            return;
        }
        boolean back = ShopMoney.reverse(paid, true, player.getUUID(), null, price,
            "none of the commands of '" + label + "' at " + where + " worked");
        ShopLifecycle.trade(who + " bought '" + label + "' at " + where + transaction(paid.seq()) + ", but none of its commands worked; "
            + (back ? "paid back" : "NOT paid back, see the notices"));
        tell(player, SHOP + (back ? "cmd_failed_refunded" : "cmd_failed"), label);
    }

    /** True if the money is settled. Otherwise tells the customer why not, and logs a payment the database did not confirm. */
    private static boolean paid(ServerPlayer player, ShopMoney.Outcome outcome, String note) {
        if (outcome instanceof ShopMoney.Paid) return true;
        if (outcome instanceof ShopMoney.Refused r) {
            player.sendSystemMessage(MessageUtil.component(r.key(), r.arg()));
        } else if (outcome instanceof ShopMoney.Unconfirmed u) {
            player.sendSystemMessage(MessageUtil.component("commands.neoessentials.economy.unconfirmed", u.seq()));
            String line = "UNCONFIRMED #" + u.seq() + " for " + player.getGameProfile().getName() + " (" + player.getUUID() + "): " + note
                + ". No goods were moved. If #" + u.seq() + " turns out saved, undo it with /bank undo " + u.seq();
            ShopLifecycle.trade(line);
            ShopLifecycle.notice(line);
        }
        return false;
    }

    private static boolean confirmed(ServerPlayer player, String key, BigDecimal price, String label) {
        if (!Deal.needsConfirming(price, ShopLifecycle.confirmAbove())) return true;
        if (ShopLifecycle.CONFIRMATIONS.confirmed(player.getUUID(), Confirmations.key(key, price), System.currentTimeMillis())) return true;
        player.sendSystemMessage(MessageUtil.component(SHOP + "confirm_prompt", label, ShopMoney.format(price)));
        return false;
    }

    private static void recordSale(Shops shops, String key, BigDecimal price) {
        shops.sign(key).ifPresent(s -> shops.put(s.withSales(s.sales().plus(price, System.currentTimeMillis()))));
    }

    private static void recordNpcSale(Shops shops, UUID id, BigDecimal price) {
        shops.npc(id).ifPresent(s -> shops.put(s.withSales(s.sales().plus(price, System.currentTimeMillis()))));
    }

    /** Items a full storage block could not take go on the ground beside it, and into the log. */
    private static void dropAtChest(MinecraftServer server, SignShop shop, List<ItemStack> leftovers) {
        if (leftovers.isEmpty()) return;
        Optional<ServerLevel> level = ShopBlocks.level(server, shop.chest().dimension());
        for (ItemStack stack : leftovers) {
            ShopLifecycle.change("Chest of sign shop " + shop.key() + " was full; dropped " + stack.getCount() + "x " + Items.id(stack) + " beside it");
            level.ifPresent(l -> l.addFreshEntity(new ItemEntity(l, shop.chest().x() + 0.5, shop.chest().y() + 1.0, shop.chest().z() + 0.5, stack)));
        }
    }

    private static void saveChest(MinecraftServer server, SignShop shop) {
        ShopBlocks.level(server, shop.chest().dimension())
            .ifPresent(level -> SaveNow.blocks(level, ShopBlocks.chestHalves(level, ShopBlocks.pos(shop.chest()))));
    }

    private static void warnLowStock(MinecraftServer server, SignShop shop, int remaining, String itemName) {
        if (shop.owner() == null || !Deal.lowStock(remaining, shop.lowStockAt(), ShopLifecycle.stockLowThreshold())) return;
        ServerPlayer owner = server.getPlayerList().getPlayer(shop.owner());
        if (owner == null) return;
        owner.sendSystemMessage(Component.literal("§e[Shop] §fYour §e" + itemName + " §fshop at §7(" + shop.sign().x() + ", "
            + shop.sign().y() + ", " + shop.sign().z() + ")§f is running low! §c" + remaining + " §fitem(s) left."));
    }

    private static String side(SignShop shop) {
        return shop.admin() ? "the server" : shop.ownerName() + " (" + shop.owner() + ")";
    }

    private static String transaction(long seq) { return seq > 0 ? ", bank transaction #" + seq : ""; }

    /** The number without the currency symbol, as the old messages put the symbol in front themselves. */
    private static String plain(String formatted) {
        String symbol = Economy.symbol();
        return formatted.startsWith(symbol) ? formatted.substring(symbol.length()) : formatted;
    }

    private static void tell(ServerPlayer player, String key, Object... args) {
        player.sendSystemMessage(MessageUtil.component(key, args));
    }
}
