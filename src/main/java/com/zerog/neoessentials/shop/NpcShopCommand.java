package com.zerog.neoessentials.shop;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.BoolArgumentType;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.util.ItemNames;
import com.zerog.neoessentials.util.LevelCompat;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.IdentifierArgument;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * {@code /npcshop}: making and stocking NPC shops (op level 3 or {@code neoessentials.shop.npc.manage}).
 * A {@code <shop>} argument is {@code this} (the shop NPC within 5 blocks), the id or its start, or the name.
 * Slots count from 1.
 */
public final class NpcShopCommand {
    private static final String PERM = "neoessentials.shop.npc.manage";
    private static final String NS = "commands.neoessentials.npcshop.";

    private NpcShopCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isShopModuleEnabled() || !ConfigManager.getInstance().isCommandEnabled("npcshop")) return;
        dispatcher.register(Commands.literal("npcshop")
            .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) || (src.getEntity() != null && PermissionAPI.hasPermission(src.getEntity().getUUID(), PERM)))
            .then(Commands.literal("create").then(Commands.argument("name", StringArgumentType.greedyString())
                .executes(ctx -> create(ctx.getSource(), StringArgumentType.getString(ctx, "name")))))
            .then(Commands.literal("remove").executes(ctx -> remove(ctx.getSource())))
            .then(Commands.literal("additem").then(shopArg()
                .then(Commands.argument("item", IdentifierArgument.id())
                    .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                    .then(Commands.argument("buyPrice", DoubleArgumentType.doubleArg(-1))
                        .then(Commands.argument("sellPrice", DoubleArgumentType.doubleArg(-1))
                            .then(Commands.argument("quantity", IntegerArgumentType.integer(1))
                                .executes(ctx -> addItem(ctx, IdentifierArgument.getId(ctx, "item").toString(),
                                    IntegerArgumentType.getInteger(ctx, "quantity")))))))))
            .then(Commands.literal("additemhand").then(shopArg()
                .then(Commands.argument("buyPrice", DoubleArgumentType.doubleArg(-1))
                    .then(Commands.argument("sellPrice", DoubleArgumentType.doubleArg(-1))
                        .executes(NpcShopCommand::addItemHand)))))
            .then(Commands.literal("addcommand").then(shopArg()
                .then(Commands.argument("icon", IdentifierArgument.id())
                    .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ITEM.keySet(), b))
                    .then(Commands.argument("price", DoubleArgumentType.doubleArg(0))
                        .then(Commands.argument("command", StringArgumentType.greedyString())
                            .executes(NpcShopCommand::addCommand))))))
            .then(Commands.literal("editlisting").then(shopArg()
                .then(Commands.argument("index", IntegerArgumentType.integer(1))
                    .then(Commands.literal("price").then(Commands.argument("buyPrice", DoubleArgumentType.doubleArg(-1))
                        .then(Commands.argument("sellPrice", DoubleArgumentType.doubleArg(-1)).executes(ctx -> edit(ctx, "price")))))
                    .then(Commands.literal("name").then(Commands.argument("name", StringArgumentType.greedyString())
                        .executes(ctx -> edit(ctx, "name"))))
                    .then(Commands.literal("addcommand").then(Commands.argument("command", StringArgumentType.greedyString())
                        .executes(ctx -> edit(ctx, "addcommand"))))
                    .then(Commands.literal("clearcommands").executes(ctx -> edit(ctx, "clearcommands")))
                    .then(Commands.literal("runas").then(Commands.argument("runas", StringArgumentType.word())
                        .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("console", "player"), b))
                        .executes(ctx -> edit(ctx, "runas"))))
                    .then(Commands.literal("permission").then(Commands.argument("permission", StringArgumentType.word())
                        .executes(ctx -> edit(ctx, "permission")))))))
            .then(Commands.literal("removeitem").then(shopArg()
                .then(Commands.argument("index", IntegerArgumentType.integer(1)).executes(NpcShopCommand::removeItem))))
            .then(Commands.literal("list").executes(ctx -> list(ctx.getSource())))
            .then(Commands.literal("info").then(shopArg().executes(NpcShopCommand::info)))
            .then(Commands.literal("reload").executes(ctx -> reload(ctx.getSource())))
            .then(Commands.literal("respawn").then(shopArg().executes(ctx -> respawn(ctx, null, null))))
            .then(Commands.literal("entitytype").then(shopArg()
                .then(Commands.argument("entityType", IdentifierArgument.id())
                    .suggests((ctx, b) -> SharedSuggestionProvider.suggestResource(BuiltInRegistries.ENTITY_TYPE.keySet(), b))
                    .executes(ctx -> respawn(ctx, IdentifierArgument.getId(ctx, "entityType").toString(), null))
                    .then(Commands.argument("ai", BoolArgumentType.bool())
                        .executes(ctx -> respawn(ctx, IdentifierArgument.getId(ctx, "entityType").toString(),
                            BoolArgumentType.getBool(ctx, "ai")))))))
            .executes(ctx -> help(ctx.getSource())));
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, String> shopArg() {
        return Commands.argument("shopId", StringArgumentType.word()).suggests(NpcShopCommand::suggestShops);
    }

    private static CompletableFuture<Suggestions> suggestShops(CommandContext<CommandSourceStack> ctx, SuggestionsBuilder builder) {
        List<String> options = new ArrayList<>(List.of("this"));
        Shops shops = Shops.get();
        if (shops != null) {
            for (NpcShop s : shops.npcs()) {
                if (!s.name().contains(" ")) options.add(s.name());
                options.add(s.shortId());
            }
        }
        return SharedSuggestionProvider.suggest(options, builder);
    }

    // create, remove, list, info

    private static int create(CommandSourceStack src, String name) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, NS + "error", "players only");
        ServerLevel level = LevelCompat.of(player);
        NpcShop shop = new NpcShop(UUID.randomUUID(), null, name, player.getUUID(),
            new NpcShop.Spot(level.dimension().identifier().toString(), player.getX(), player.getY(), player.getZ()),
            null, false, List.of(), true, Sales.NONE);
        shop = shop.withEntity(NpcEntities.spawn(level, shop));
        shops.put(shop);
        NpcShop made = shop;
        changed(src, "made NPC shop", made);
        src.sendSuccess(() -> MessageUtil.component(NS + "created", name, made.id(), made.shortId()), true);
        return 1;
    }

    private static int remove(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, NS + "error", "players only");
        Optional<Entity> npc = nearestNpc(player);
        if (npc.isEmpty()) return fail(src, NS + "remove_none_nearby");
        Optional<UUID> id = NpcEntities.shopId(npc.get());
        npc.get().discard();
        Optional<NpcShop> removed = id.flatMap(shops::removeNpc);
        if (removed.isPresent()) {
            changed(src, "removed NPC shop", removed.get());
            src.sendSuccess(() -> MessageUtil.component(NS + "removed"), true);
        } else {
            src.sendSuccess(() -> MessageUtil.component(NS + "entity_removed_unlinked"), true);
        }
        return 1;
    }

    private static int list(CommandSourceStack src) {
        Shops shops = running(src);
        if (shops == null) return 0;
        List<NpcShop> all = shops.npcs().stream().sorted(Comparator.comparing(NpcShop::name)).toList();
        say(src, NS + "list_header", all.size());
        if (all.isEmpty()) say(src, NS + "list_empty");
        for (NpcShop s : all) {
            say(src, NS + "list_entry", s.name(), s.shortId(), s.listings().size(), String.format(Locale.ROOT, "%.0f", s.spawn().x()),
                String.format(Locale.ROOT, "%.0f", s.spawn().y()), String.format(Locale.ROOT, "%.0f", s.spawn().z()),
                s.spawn().dimension().replace("minecraft:", ""));
        }
        return all.size();
    }

    private static int info(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> found = resolve(ctx);
        if (found.isEmpty()) return 0;
        NpcShop shop = found.get();
        say(src, NS + "info_header");
        say(src, NS + "info_name", shop.name());
        say(src, NS + "info_id", shop.id());
        say(src, NS + "info_pos", (int) Math.floor(shop.spawn().x()), (int) Math.floor(shop.spawn().y()), (int) Math.floor(shop.spawn().z()));
        say(src, NS + "info_items", shop.listings().size());
        for (int i = 0; i < shop.listings().size(); i++) {
            NpcShop.Listing l = shop.listings().get(i);
            int slot = i + 1;
            if (l.commandListing()) {
                say(src, NS + "info_command_listing", slot, NpcMenu.label(l), l.forSale() ? l.buy().toPlainString() : "§7-",
                    l.runAsPlayer() ? "player" : "console", l.permission() != null ? l.permission() : "none");
                for (String command : l.commands()) say(src, NS + "info_command_line", command);
            } else {
                say(src, NS + "info_listing", slot, l.quantity(), NpcMenu.label(l), l.forSale() ? l.buy().toPlainString() : "§7-",
                    l.bought() ? l.sell().toPlainString() : "§7-");
            }
        }
        return 1;
    }

    // listings

    private static int addItem(CommandContext<CommandSourceStack> ctx, String item, int quantity) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> shop = resolve(ctx);
        if (shop.isEmpty()) return 0;
        BigDecimal buy = price(ctx, "buyPrice"), sell = price(ctx, "sellPrice");
        if (buy == null && sell == null) return fail(src, NS + "additem_both_disabled");
        String id = item.contains(":") ? item : "minecraft:" + item;
        if (ItemNames.resolve(id) == null) return fail(src, NS + "addcommand_bad_icon", item);
        if (shop.get().listings().size() >= NpcShop.MAX_LISTINGS) return fail(src, NS + "shop_full");
        NpcShop changed = shop.get().plusListing(NpcShop.Listing.item(id, null, buy, sell, quantity));
        Shops.get().put(changed);
        changed(src, "added " + quantity + "x " + id + " (buy " + buy + ", sell " + sell + ") to", changed);
        say(src, NS + "additem_success", item, changed.name(), changed.listings().size());
        return 1;
    }

    private static int addItemHand(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        ServerPlayer player = src.getPlayer();
        if (player == null) return fail(src, NS + "error", "players only");
        Optional<NpcShop> shop = resolve(ctx);
        if (shop.isEmpty()) return 0;
        ItemStack held = player.getMainHandItem();
        if (held.isEmpty()) return fail(src, NS + "additemhand_empty");
        BigDecimal buy = price(ctx, "buyPrice"), sell = price(ctx, "sellPrice");
        if (buy == null && sell == null) return fail(src, NS + "additem_both_disabled");
        if (shop.get().listings().size() >= NpcShop.MAX_LISTINGS) return fail(src, NS + "shop_full");
        NpcShop changed = shop.get().plusListing(NpcShop.Listing.item(ItemNames.id(held), Items.components(held), buy, sell, held.getCount()));
        Shops.get().put(changed);
        changed(src, "added " + held.getCount() + "x " + ItemNames.id(held) + " from hand (buy " + buy + ", sell " + sell + ") to", changed);
        say(src, NS + "additem_success", held.getCount() + "x " + held.getHoverName().getString(), changed.name(), changed.listings().size());
        return 1;
    }

    private static int addCommand(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> shop = resolve(ctx);
        if (shop.isEmpty()) return 0;
        String icon = IdentifierArgument.getId(ctx, "icon").toString();
        if (ItemNames.resolve(icon) == null) return fail(src, NS + "addcommand_bad_icon", icon);
        if (shop.get().listings().size() >= NpcShop.MAX_LISTINGS) return fail(src, NS + "shop_full");
        String command = StringArgumentType.getString(ctx, "command");
        NpcShop changed = shop.get().plusListing(NpcShop.Listing.command(icon,
            BigDecimal.valueOf(DoubleArgumentType.getDouble(ctx, "price")), command));
        Shops.get().put(changed);
        changed(src, "added command listing '" + command + "' to", changed);
        say(src, NS + "addcommand_success", changed.name(), changed.listings().size(), changed.shortId());
        return 1;
    }

    private static int edit(CommandContext<CommandSourceStack> ctx, String field) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> shop = resolve(ctx);
        if (shop.isEmpty()) return 0;
        int slot = IntegerArgumentType.getInteger(ctx, "index");
        if (slot > shop.get().listings().size()) return fail(src, NS + "removeitem_invalid_index", slot, shop.get().listings().size());
        NpcShop.Listing listing = shop.get().listings().get(slot - 1);
        if (!field.equals("name") && !field.equals("price") && !listing.commandListing()) return fail(src, NS + "editlisting_not_command", slot);
        NpcShop.Listing updated;
        switch (field) {
            case "name" -> updated = listing.withName(StringArgumentType.getString(ctx, "name"));
            case "price" -> updated = listing.withPrices(price(ctx, "buyPrice"), price(ctx, "sellPrice"));
            case "addcommand" -> {
                List<String> commands = new ArrayList<>(listing.commands());
                commands.add(StringArgumentType.getString(ctx, "command"));
                updated = listing.withCommands(commands);
            }
            case "clearcommands" -> updated = listing.withCommands(List.of());
            case "runas" -> {
                String mode = StringArgumentType.getString(ctx, "runas").toLowerCase(Locale.ROOT);
                if (!mode.equals("console") && !mode.equals("player")) return fail(src, NS + "editlisting_bad_runas");
                updated = listing.withRunAsPlayer(mode.equals("player"));
            }
            default -> {
                String node = StringArgumentType.getString(ctx, "permission");
                updated = listing.withPermission(node.equalsIgnoreCase("none") ? null : node);
            }
        }
        NpcShop changed = shop.get().withListing(slot - 1, updated);
        Shops.get().put(changed);
        changed(src, "edited slot " + slot + " (" + field + ") of", changed);
        say(src, NS + "editlisting_success", slot, field);
        return 1;
    }

    private static int removeItem(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> shop = resolve(ctx);
        if (shop.isEmpty()) return 0;
        int slot = IntegerArgumentType.getInteger(ctx, "index");
        if (slot > shop.get().listings().size()) return fail(src, NS + "removeitem_invalid_index", slot, shop.get().listings().size());
        NpcShop changed = shop.get().withoutListing(slot - 1);
        Shops.get().put(changed);
        changed(src, "removed slot " + slot + " from", changed);
        say(src, NS + "removeitem_success", slot);
        return 1;
    }

    // reload, respawn, entitytype

    private static int reload(CommandSourceStack src) {
        ShopLifecycle.reload(src.getServer(), problem -> {
            if (problem != null) src.sendFailure(MessageUtil.component(NS + "error", problem));
            else src.sendSuccess(() -> MessageUtil.component(NS + "reload_success", Shops.get().npcCount()), true);
        });
        return 1;
    }

    /**
     * {@code respawn} (type null) puts back a lost NPC; {@code entitytype} changes the type, and
     * the AI if given, and replaces the NPC.
     */
    private static int respawn(CommandContext<CommandSourceStack> ctx, String type, Boolean ai) {
        CommandSourceStack src = ctx.getSource();
        Optional<NpcShop> found = resolve(ctx);
        if (found.isEmpty()) return 0;
        NpcShop shop = found.get();
        if (type != null) {
            if (NpcEntities.type(type).isEmpty()) return fail(src, NS + "entitytype_unknown", type);
            shop = shop.withType(type, ai != null ? ai : shop.ai());
            Shops.get().put(shop);
        }
        Optional<ServerLevel> level = ShopBlocks.level(src.getServer(), shop.spawn().dimension());
        if (level.isEmpty()) {
            if (type == null) return fail(src, NS + "respawn_dimension_missing", shop.spawn().dimension());
            NpcShop typed = shop;
            src.sendSuccess(() -> MessageUtil.component(NS + "entitytype_success_no_respawn", typed.name(), type), true);
            return 1;
        }
        Entity old = shop.entity() == null ? null : level.get().getEntity(shop.entity());
        if (type == null && old != null && old.isAlive()) return fail(src, NS + "respawn_already_exists");
        if (old != null) old.discard();
        NpcShop placed = shop.withEntity(NpcEntities.spawn(level.get(), shop));
        Shops.get().put(placed);
        changed(src, type == null ? "respawned the NPC of" : "set entity type " + type + " (AI " + placed.ai() + ") of", placed);
        if (type == null) src.sendSuccess(() -> MessageUtil.component(NS + "respawn_success", placed.name()), true);
        else src.sendSuccess(() -> MessageUtil.component(NS + "entitytype_success", placed.name(), type, placed.ai()), true);
        return 1;
    }

    private static int help(CommandSourceStack src) {
        for (String k : List.of("help_header", "help_create", "help_remove", "help_additem", "help_additemhand", "help_addcommand",
            "help_editlisting", "help_removeitem", "help_list", "help_info", "help_reload", "help_respawn", "help_entitytype",
            "help_price_hint", "help_shop_arg")) {
            say(src, NS + k);
        }
        return 1;
    }

    // Helpers

    /** {@code -1} (any negative) turns a side off. */
    private static BigDecimal price(CommandContext<CommandSourceStack> ctx, String arg) {
        double value = DoubleArgumentType.getDouble(ctx, arg);
        return value >= 0 ? BigDecimal.valueOf(value) : null;
    }

    private static Optional<NpcShop> resolve(CommandContext<CommandSourceStack> ctx) {
        CommandSourceStack src = ctx.getSource();
        Shops shops = running(src);
        if (shops == null) return Optional.empty();
        String text = StringArgumentType.getString(ctx, "shopId");
        if (text.equalsIgnoreCase("this")) {
            Optional<NpcShop> near = src.getPlayer() == null ? Optional.empty()
                : nearestNpc(src.getPlayer()).flatMap(NpcEntities::shopId).flatMap(shops::npc);
            if (near.isEmpty()) fail(src, NS + "remove_none_nearby");
            return near;
        }
        Optional<NpcShop> found = Optional.empty();
        try {
            found = shops.npc(UUID.fromString(text));
        } catch (IllegalArgumentException notAnId) {
            // a prefix or a name
        }
        if (found.isEmpty()) found = shops.npcs().stream().filter(s -> s.id().toString().startsWith(text)).findFirst();
        if (found.isEmpty()) found = shops.npcs().stream().filter(s -> s.name().equalsIgnoreCase(text)).findFirst();
        if (found.isEmpty()) fail(src, NS + "not_found", text);
        return found;
    }

    /** The shop NPC nearest the player within 5 blocks. */
    private static Optional<Entity> nearestNpc(ServerPlayer player) {
        return LevelCompat.of(player).getEntitiesOfClass(Entity.class, player.getBoundingBox().inflate(5),
                e -> NpcEntities.shopId(e).isPresent()).stream()
            .min(Comparator.comparingDouble(e -> e.distanceToSqr(player)));
    }

    private static void changed(CommandSourceStack src, String what, NpcShop shop) {
        ShopLifecycle.change(src.getTextName() + " " + what + " " + shop.name() + " (" + shop.id() + "), now " + shop.listings().size() + " listings");
    }

    private static Shops running(CommandSourceStack src) {
        Shops shops = Shops.get();
        if (shops == null) src.sendFailure(MessageUtil.component(NS + "error", "the shops are not running"));
        return shops;
    }

    private static void say(CommandSourceStack src, String key, Object... args) {
        src.sendSuccess(() -> MessageUtil.component(key, args), false);
    }

    private static int fail(CommandSourceStack src, String key, Object... args) {
        src.sendFailure(MessageUtil.component(key, args));
        return 0;
    }
}
