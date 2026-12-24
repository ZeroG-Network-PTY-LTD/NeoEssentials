package com.zerog.neoessentials.money.command;

import com.google.gson.JsonObject;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.zerog.neoessentials.api.economy.sell.SellEvent;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.ItemPricing;
import com.zerog.neoessentials.money.SaleSettlement;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.util.ItemNames;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.SaveNow;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.component.DataComponents;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.neoforged.neoforge.common.NeoForge;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * {@code /sell}, {@code /worth} and {@code /setworth}. The server buys items at their price times
 * the seller's multiplier. Prices come from {@link ItemPricing}: other mods' price sources and the
 * {@code /setworth} table, which is all {@code /setworth} edits. Selling is check, take the items,
 * pay, all in one server tick. A refused payment gives the items back. One the database did not
 * confirm keeps them, with an admin notice ({@link SaleSettlement}), because it may have been
 * saved and giving them back could leave the player with both. Taking first matters:
 * other mods' listeners run during the payment ({@code TransactionCommittedEvent}) and may move
 * items, so the slots checked are only right until then. The player's file is saved right after,
 * so a crash can't give the items back while the payment stays in the ledger.
 */
final class SellCommands {
    private SellCommands() {}

    /** The highest price {@code /setworth} takes, so a typo can't make one item worth more than any balance. */
    static final double MAX_WORTH = 1_000_000_000d;

    /** What one sale takes: how many items from which inventory slots. */
    private record Sale(Map<Integer, Integer> slots, int count, long units, String what) {}

    static void registerSell(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("sell")
            .requires(Talk.allowed("neoessentials.sell"))
            // Bare /sell sells the held item, still behind neoessentials.sell.hand.
            .executes(ctx -> {
                if (!Talk.has(ctx.getSource(), "neoessentials.sell.hand")) {
                    ctx.getSource().sendFailure(MessageUtil.error("commands.neoessentials.sell.usage"));
                    return 0;
                }
                return sellHand(ctx.getSource(), 0);
            })
            .then(Commands.literal("hand").requires(Talk.allowed("neoessentials.sell.hand"))
                .executes(ctx -> sellHand(ctx.getSource(), 0))
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes(ctx -> sellHand(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "amount")))))
            .then(sellAll("inventory"))
            .then(sellAll("all"))
            .then(sellAll("invent"))
            .then(Commands.argument("item", StringArgumentType.word())
                .suggests((ctx, b) -> {
                    Economy economy = Economy.get();
                    return SharedSuggestionProvider.suggest(economy == null ? List.of() : economy.prices().all().keySet(), b);
                })
                .executes(ctx -> sellItem(ctx.getSource(), StringArgumentType.getString(ctx, "item"), 0))
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes(ctx -> sellItem(ctx.getSource(), StringArgumentType.getString(ctx, "item"),
                        IntegerArgumentType.getInteger(ctx, "amount"))))));
    }

    private static LiteralArgumentBuilder<CommandSourceStack> sellAll(String literal) {
        return Commands.literal(literal).requires(Talk.allowed("neoessentials.sell.bulk")).executes(ctx -> sellInventory(ctx.getSource()));
    }

    static void registerSetWorth(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("setworth")
            .requires(Talk.allowed("neoessentials.setworth"))
            .then(Commands.argument("item", IdentifierArgument.id())
                .then(Commands.literal("remove")
                    .executes(ctx -> setWorth(ctx.getSource(), IdentifierArgument.getId(ctx, "item").toString(), -1)))
                .then(Commands.argument("price", DoubleArgumentType.doubleArg(0, MAX_WORTH))
                    .executes(ctx -> setWorth(ctx.getSource(), IdentifierArgument.getId(ctx, "item").toString(),
                        DoubleArgumentType.getDouble(ctx, "price"))))));
    }

    static void registerWorth(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("worth")
            .requires(Talk.allowed("neoessentials.worth"))
            .executes(ctx -> worthHand(ctx.getSource(), 0))
            .then(Commands.literal("hand")
                .executes(ctx -> worthHand(ctx.getSource(), 0))
                .then(Commands.argument("amount", IntegerArgumentType.integer(1))
                    .executes(ctx -> worthHand(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "amount")))))
            // Greedy, so "copper ingot 64" and "thermal:copper_ingot" both work.
            .then(Commands.argument("item", StringArgumentType.greedyString())
                .executes(ctx -> {
                    String[] parts = StringArgumentType.getString(ctx, "item").trim().split("\\s+");
                    if (parts.length >= 2 && parts[parts.length - 1].matches("\\d{1,9}")) {
                        String item = String.join(" ", java.util.Arrays.copyOf(parts, parts.length - 1));
                        return worthItem(ctx.getSource(), item, Integer.parseInt(parts[parts.length - 1]));
                    }
                    return worthItem(ctx.getSource(), String.join(" ", parts), 1);
                })));
    }

    // Selling

    private static int sellHand(CommandSourceStack source, int amount) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.no_item_in_hand"));
            return 0;
        }
        return sellType(source, player, held.getItem(), amount > 0 ? amount : held.getCount());
    }

    private static int sellItem(CommandSourceStack source, String typed, int amount) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        ItemStack type = ItemNames.resolve(typed);
        if (type == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.worth.unknown_item", typed));
            return 0;
        }
        return sellType(source, player, type.getItem(), amount > 0 ? amount : Integer.MAX_VALUE);
    }

    private static int sellType(CommandSourceStack source, ServerPlayer player, Item item, int wanted) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        String id = ItemNames.id(new ItemStack(item));
        boolean named = allowNamed();
        Inventory inv = player.getInventory();
        Map<Integer, Integer> slots = new LinkedHashMap<>();
        // Stacks of one item can be priced differently by a mod's price source (by their data); same prices sum before rounding, as before.
        Map<BigDecimal, Integer> byPrice = new LinkedHashMap<>();
        int count = 0, namedOnly = 0, unpriced = 0;
        for (int i = 0; i < inv.getContainerSize() && count < wanted; i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty() || s.getItem() != item) continue;
            if (!named && s.has(DataComponents.CUSTOM_NAME)) {
                namedOnly += s.getCount();
                continue;
            }
            Optional<BigDecimal> price = ItemPricing.unitPrice(economy, s, player.getUUID());
            if (price.isEmpty()) {
                unpriced += s.getCount();
                continue;
            }
            int take = Math.min(s.getCount(), wanted - count);
            slots.put(i, take);
            byPrice.merge(price.get(), take, Integer::sum);
            count += take;
        }
        if (count == 0) {
            if (namedOnly > 0) source.sendFailure(MessageUtil.error("commands.neoessentials.sell.cannot_sell_named"));
            else if (unpriced > 0 || ItemPricing.unitPrice(economy, new ItemStack(item), player.getUUID()).isEmpty()) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.sell.no_price", id));
            } else source.sendFailure(MessageUtil.error("commands.neoessentials.sell.not_in_inventory", id));
            return 0;
        }
        BigDecimal multiplier = economy.sellMultiplier(player.getUUID());
        long units = 0;
        try {
            for (Map.Entry<BigDecimal, Integer> e : byPrice.entrySet()) units = SaleSettlement.add(units, e.getKey(), multiplier, e.getValue(), economy.currency());
        } catch (ArithmeticException tooMuch) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.too_much"));
            return 0;
        }
        Sale sale = new Sale(slots, count, units, count + "x " + id);
        if (!complete(source, economy, player, sale)) return 0;
        int sold = count;
        long paid = units;
        BigDecimal shownPrice = byPrice.keySet().iterator().next();
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.sell.item_sold", sold, id,
            Talk.money(economy, paid), Talk.price(economy, shownPrice)), false);
        return 1;
    }

    private static int sellInventory(CommandSourceStack source) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        boolean named = allowNamed();
        BigDecimal multiplier = economy.sellMultiplier(player.getUUID());
        Inventory inv = player.getInventory();
        Map<Integer, Integer> slots = new LinkedHashMap<>();
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> skippedNamed = new ArrayList<>();
        long units = 0;
        int count = 0;
        for (int i = 0; i < inv.getContainerSize(); i++) {
            ItemStack s = inv.getItem(i);
            if (s.isEmpty()) continue;
            Optional<BigDecimal> price = ItemPricing.unitPrice(economy, s, player.getUUID());
            if (price.isEmpty()) continue;
            if (!named && s.has(DataComponents.CUSTOM_NAME)) {
                skippedNamed.add(s.getHoverName().getString());
                continue;
            }
            try {
                units = SaleSettlement.add(units, price.get(), multiplier, s.getCount(), economy.currency());
            } catch (ArithmeticException tooMuch) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.sell.too_much"));
                return 0;
            }
            slots.put(i, s.getCount());
            counts.merge(ItemNames.id(s), s.getCount(), Integer::sum);
            count += s.getCount();
        }
        if (slots.isEmpty() && skippedNamed.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.nothing_to_sell"));
            return 0;
        }
        if (!slots.isEmpty()) {
            List<String> parts = new ArrayList<>();
            counts.forEach((id, n) -> parts.add(n + "x " + id));
            if (!complete(source, economy, player, new Sale(slots, count, units, String.join(", ", parts)))) return 0;
        }
        int types = counts.size();
        long paid = units;
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.sell.inventory_sold", types, Talk.money(economy, paid)), false);
        if (!skippedNamed.isEmpty()) {
            source.sendSuccess(() -> MessageUtil.warning("commands.neoessentials.sell.named_items_skipped", skippedNamed.size()), false);
        }
        return 1;
    }

    /**
     * Asks other mods ({@link SellEvent.Pre}), checks every slot still holds what was priced
     * (refused if not), takes the items, then pays. A refused payment gives
     * them back. An unconfirmed one keeps them and writes an admin notice with the transaction
     * number and the items. A completed one is told to other mods ({@link SellEvent.Post}).
     */
    private static boolean complete(CommandSourceStack source, Economy economy, ServerPlayer player, Sale sale) {
        // Items worth less than one unit in total are not taken for nothing.
        if (sale.units() <= 0) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.nothing_to_sell"));
            return false;
        }
        Inventory inv = player.getInventory();
        Map<Integer, ItemStack> planned = new LinkedHashMap<>();
        sale.slots().forEach((slot, n) -> planned.put(slot, inv.getItem(slot).copyWithCount(n)));
        BigDecimal price = economy.amount(sale.units());
        SellEvent.Pre pre = new SellEvent.Pre(player, new ArrayList<>(planned.values()), price);
        if (ApiEvents.cancelled(NeoForge.EVENT_BUS, pre)) {
            source.sendFailure(pre.cancelMessage().isEmpty() ? MessageUtil.error("commands.neoessentials.sell.cancelled_by_mod")
                : Component.literal(pre.cancelMessage()));
            return false;
        }
        // A Pre listener (or what it set off) may have moved items; the price is only right for what was priced.
        if (!SaleSettlement.stillThere(planned, inv::getItem, ItemStack::isSameItemSameComponents, ItemStack::getCount)) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.inventory_changed"));
            return false;
        }
        Map<Integer, ItemStack> taken = new LinkedHashMap<>();
        sale.slots().forEach((slot, n) -> taken.put(slot, inv.removeItem(slot, n)));
        // Nothing runs between the check and the take, but never pay for less than was priced.
        if (!SaleSettlement.stillThere(planned, slot -> taken.getOrDefault(slot, ItemStack.EMPTY),
                ItemStack::isSameItemSameComponents, ItemStack::getCount)) {
            putBack(inv, taken);
            source.sendFailure(MessageUtil.error("commands.neoessentials.sell.inventory_changed"));
            return false;
        }
        PaymentResult result;
        try {
            result = economy.payOut(player.getUUID(), sale.units(), "sell", player.getUUID().toString(), sale.what());
        } catch (RuntimeException | Error e) {
            putBack(inv, taken);
            throw e;
        }
        String seller = player.getGameProfile().name() + " (" + player.getUUID() + ")";
        SaleSettlement.Items items = SaleSettlement.settle(result, seller, sale.what(), economy.format(sale.units()), Economy::adminNotice);
        if (items == SaleSettlement.Items.GIVE_BACK) {
            putBack(inv, taken);
            Talk.notDone(source, economy, result, "commands.neoessentials.economy.storage_failed");
            return false;
        }
        inv.setChanged();
        SaveNow.player(player);
        if (result instanceof PaymentResult.Unconfirmed u) {
            source.sendFailure(MessageUtil.warning("commands.neoessentials.sell.unconfirmed", u.transaction().seq()));
            return false;
        }
        long seq = ((PaymentResult.Completed) result).transaction().seq();
        ApiEvents.after(NeoForge.EVENT_BUS, new SellEvent.Post(player, new ArrayList<>(taken.values()), price, seq));
        return true;
    }

    /** Back where each part came from; if that slot holds something else now, anywhere, or dropped if full. */
    private static void putBack(Inventory inv, Map<Integer, ItemStack> taken) {
        taken.forEach((slot, part) -> {
            ItemStack there = inv.getItem(slot);
            if (there.isEmpty()) inv.setItem(slot, part);
            else if (ItemStack.isSameItemSameComponents(there, part) && there.getCount() + part.getCount() <= there.getMaxStackSize()) {
                there.grow(part.getCount());
            } else inv.placeItemBackInInventory(part, net.minecraft.util.Prediction.SERVER_ONLY);
        });
        inv.setChanged();
    }

    // Prices

    private static int setWorth(CommandSourceStack source, String typed, double price) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        ItemStack stack = itemOrHand(source, typed);
        if (stack == null) return 0;
        String id = ItemNames.id(stack);
        if (price < 0) {
            if (!economy.prices().remove(id)) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.worth.no_price", id));
                return 0;
            }
            source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.sell.setworth_removed", id), true);
            return 1;
        }
        BigDecimal value = BigDecimal.valueOf(price);
        economy.prices().set(id, value);
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.sell.setworth_success", id,
            Talk.price(economy, value)), true);
        return 1;
    }

    /** {@code hand} (which the id argument reads as {@code minecraft:hand}) means the held item. */
    private static ItemStack itemOrHand(CommandSourceStack source, String typed) {
        if (typed.equalsIgnoreCase("hand") || typed.equalsIgnoreCase("minecraft:hand")) {
            ServerPlayer player = player(source);
            if (player == null) return null;
            if (player.getMainHandItem().isEmpty()) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.sell.no_item_in_hand"));
                return null;
            }
            return player.getMainHandItem();
        }
        ItemStack stack = ItemNames.resolve(typed);
        if (stack == null) source.sendFailure(MessageUtil.error("commands.neoessentials.worth.unknown_item", typed));
        return stack;
    }

    private static int worthHand(CommandSourceStack source, int amount) {
        ServerPlayer player = player(source);
        if (player == null) return 0;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.worth.no_item_in_hand"));
            return 0;
        }
        return showWorth(source, held, amount > 0 ? amount : held.getCount());
    }

    private static int worthItem(CommandSourceStack source, String typed, int amount) {
        ItemStack stack = ItemNames.resolve(typed.trim().toLowerCase(java.util.Locale.ROOT).replace(' ', '_'));
        if (stack == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.worth.unknown_item", typed));
            return 0;
        }
        return showWorth(source, stack, Math.max(1, amount));
    }

    private static int showWorth(CommandSourceStack source, ItemStack stack, int amount) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        String id = ItemNames.id(stack);
        ServerPlayer asking = source.getPlayer();
        Optional<BigDecimal> price = ItemPricing.unitPrice(economy, stack, asking == null ? null : asking.getUUID());
        if (price.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.worth.no_price", id));
            return 0;
        }
        String total = Talk.price(economy, price.get().multiply(BigDecimal.valueOf(amount)));
        source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.worth.result", amount, id,
            total, Talk.price(economy, price.get())), false);
        return 1;
    }

    private static ServerPlayer player(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
        return player;
    }

    /** {@code economy.allowSellNamedItems} in main.json; off unless set. */
    private static boolean allowNamed() {
        try {
            JsonObject economy = ConfigManager.getInstance().getConfig(ConfigManager.MAIN_CONFIG).getAsJsonObject("economy");
            return economy != null && economy.has("allowSellNamedItems") && economy.get("allowSellNamedItems").getAsBoolean();
        } catch (RuntimeException e) {
            return false;
        }
    }
}
