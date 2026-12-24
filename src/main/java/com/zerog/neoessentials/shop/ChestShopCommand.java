package com.zerog.neoessentials.shop;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.LevelCompat;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.Place;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.core.BlockPos;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.block.entity.SignBlockEntity;
import net.minecraft.world.phys.BlockHitResult;
import net.minecraft.world.phys.HitResult;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Supplier;

/**
 * {@code /chestshop} (alias {@code /cshop}): managing sign shops. Most subcommands act on the
 * shop sign the player looks at. Commands, arguments and permission nodes are the same as before.
 */
public final class ChestShopCommand {
    private static final String CS = "commands.neoessentials.chestshop.";

    private ChestShopCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isShopModuleEnabled() || !ConfigManager.getInstance().isCommandEnabled("chestshop")) return;
        dispatcher.register(Commands.literal("chestshop")
            .then(Commands.literal("list")
                .executes(ctx -> list(ctx.getSource(), null))
                .then(Commands.argument("player", StringArgumentType.word())
                    .executes(ctx -> list(ctx.getSource(), StringArgumentType.getString(ctx, "player")))))
            .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
            .then(Commands.literal("menu").executes(ctx -> menu(ctx.getSource())))
            .then(Commands.literal("link").executes(ctx -> link(ctx.getSource())))
            .then(Commands.literal("convert").executes(ctx -> convert(ctx.getSource())))
            .then(Commands.literal("remove")
                .executes(ctx -> removeLookedAt(ctx.getSource()))
                .then(xyz(ctx -> removeAt(ctx.getSource(), at(ctx)))))
            .then(Commands.literal("setprice")
                .then(Commands.argument("type", StringArgumentType.word())
                    .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("buy", "sell", "both"), b))
                    .then(Commands.argument("price", DoubleArgumentType.doubleArg(0))
                        .executes(ctx -> setPrice(ctx.getSource(), StringArgumentType.getString(ctx, "type"),
                            DoubleArgumentType.getDouble(ctx, "price"))))))
            .then(Commands.literal("command")
                .then(Commands.literal("add").then(Commands.argument("command", StringArgumentType.greedyString())
                    .executes(ctx -> editCommands(ctx.getSource(), "add", StringArgumentType.getString(ctx, "command")))))
                .then(Commands.literal("clear").executes(ctx -> editCommands(ctx.getSource(), "clear", null)))
                .then(Commands.literal("list").executes(ctx -> editCommands(ctx.getSource(), "list", null)))
                .then(Commands.literal("runas").then(Commands.argument("mode", StringArgumentType.word())
                    .suggests((ctx, b) -> SharedSuggestionProvider.suggest(List.of("console", "player"), b))
                    .executes(ctx -> editCommands(ctx.getSource(), "runas", StringArgumentType.getString(ctx, "mode")))))
                .then(Commands.literal("permission").then(Commands.argument("node", StringArgumentType.word())
                    .executes(ctx -> editCommands(ctx.getSource(), "permission", StringArgumentType.getString(ctx, "node"))))))
            .then(Commands.literal("stats").executes(ctx -> stats(ctx.getSource())))
            .then(Commands.literal("limit").executes(ctx -> limit(ctx.getSource())))
            .then(Commands.literal("export").executes(ctx -> export(ctx.getSource())))
            .then(Commands.literal("import")
                .executes(ctx -> importCsv(ctx.getSource(), false))
                .then(Commands.literal("create").executes(ctx -> importCsv(ctx.getSource(), true))))
            .then(Commands.literal("reload")
                .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) || has(src, "neoessentials.shop.admin.reload"))
                .executes(ctx -> reload(ctx.getSource())))
            .then(Commands.literal("pricing").executes(ctx -> pricing(ctx.getSource())))
            .then(Commands.literal("hologram")
                .then(Commands.literal("enable").executes(ctx -> hologram(ctx.getSource(), lookedAt(ctx.getSource()), "enable", null, "look_at_sign")))
                .then(Commands.literal("disable").executes(ctx -> hologram(ctx.getSource(), lookedAt(ctx.getSource()), "disable", null, "look_at_sign")))
                .then(Commands.literal("enablepos").then(xyz(ctx -> hologram(ctx.getSource(), atSign(ctx), "enable", null, "hologram_no_shop_at_pos"))))
                .then(Commands.literal("move")
                    .executes(ctx -> hologram(ctx.getSource(), lookedAt(ctx.getSource()), "move", null, "look_at_sign"))
                    .then(Commands.argument("x", DoubleArgumentType.doubleArg(-16, 16))
                        .then(Commands.argument("y", DoubleArgumentType.doubleArg(-16, 16))
                            .then(Commands.argument("z", DoubleArgumentType.doubleArg(-16, 16))
                                .executes(ctx -> hologram(ctx.getSource(), lookedAt(ctx.getSource()), "move", new double[] {
                                    DoubleArgumentType.getDouble(ctx, "x"), DoubleArgumentType.getDouble(ctx, "y"),
                                    DoubleArgumentType.getDouble(ctx, "z")}, "look_at_sign"))))))
                .then(Commands.literal("movepos").then(xyz(ctx -> hologram(ctx.getSource(), atSign(ctx), "move", null, "hologram_no_shop_at_pos")))))
            .executes(ctx -> help(ctx.getSource())));
        if (ConfigManager.getInstance().isCommandEnabled("cshop")) {
            dispatcher.register(Commands.literal("cshop").redirect(dispatcher.getRoot().getChild("chestshop")));
        }
    }

    private interface Run {
        int run(CommandContext<CommandSourceStack> ctx) throws com.mojang.brigadier.exceptions.CommandSyntaxException;
    }

    private static com.mojang.brigadier.builder.RequiredArgumentBuilder<CommandSourceStack, Integer> xyz(Run run) {
        return Commands.argument("x", IntegerArgumentType.integer())
            .then(Commands.argument("y", IntegerArgumentType.integer())
                .then(Commands.argument("z", IntegerArgumentType.integer()).executes(run::run)));
    }

    private static BlockPos at(CommandContext<CommandSourceStack> ctx) {
        return new BlockPos(IntegerArgumentType.getInteger(ctx, "x"), IntegerArgumentType.getInteger(ctx, "y"),
            IntegerArgumentType.getInteger(ctx, "z"));
    }

    // list, info, stats, limit

    private static int list(CommandSourceStack src, String name) {
        Shops shops = running(src);
        if (shops == null) return 0;
        java.util.UUID owner;
        String shownName;
        if (name == null) {
            ServerPlayer self = src.getPlayer();
            if (self == null) return fail(src, CS + "error", "players only");
            owner = self.getUUID();
            shownName = self.getGameProfile().name();
        } else {
            if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) && !has(src, "neoessentials.shop.list.others")) return fail(src, CS + "no_permission_list_others");
            ServerPlayer target = src.getServer().getPlayerList().getPlayerByName(name);
            if (target == null) return fail(src, CS + "player_not_found", name);
            owner = target.getUUID();
            shownName = name;
        }
        List<SignShop> mine = shops.ownedBy(owner);
        say(src, CS + "list_header", shownName, mine.size());
        if (mine.isEmpty()) say(src, CS + "list_empty");
        String symbol = Economy.symbol();
        for (SignShop s : mine) {
            say(src, CS + "list_entry", s.sign().dimension().replace("minecraft:", ""), s.sign().x(), s.sign().y(), s.sign().z(),
                s.quantity(), s.commandShop() ? "[Command] " + s.commands().label() : s.item() == null ? "?" : s.item().replace("minecraft:", ""),
                s.buy() != null ? symbol + s.buy().toPlainString() : "§7-", s.sell() != null ? symbol + s.sell().toPlainString() : "§7-");
        }
        return mine.size();
    }

    private static int info(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return fail(src, CS + "error", "players only");
        Optional<SignShop> found = lookedAt(src);
        if (found.isEmpty()) return fail(src, CS + "no_shop_at_sign");
        SignShop shop = found.get();
        String symbol = Economy.symbol();
        say(src, CS + "info_header");
        say(src, CS + "info_owner", shop.ownerName(), shop.admin() ? " §2[Admin]" : "");
        if (shop.commandShop()) {
            say(src, CS + "info_command", shop.commands().label(), shop.commands().commands().size());
            // The commands may reveal ranks or permissions: only for those who manage the sign.
            if (com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) || manages(player, shop)) listCommands(src, shop);
        } else {
            say(src, CS + "info_item", shop.quantity(), shop.item() == null ? "?" : shop.item().replace("minecraft:", ""));
        }
        if (shop.buy() != null) say(src, CS + "info_buy", symbol, shop.buy().toPlainString());
        if (shop.sell() != null) say(src, CS + "info_sell", symbol, shop.sell().toPlainString());
        say(src, CS + "info_sign", shop.sign().x(), shop.sign().y(), shop.sign().z());
        return 1;
    }

    /** Opens the owner window of the shop sign the player looks at: for its owner and shop admins. */
    private static int menu(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return fail(src, CS + "error", "players only");
        Optional<SignShop> found = lookedAt(src);
        if (found.isEmpty()) return fail(src, CS + "no_shop_at_sign");
        if (!OwnerMenuRules.mayOpen(ShopEdits.who(player, found.get()))) return fail(src, "commands.neoessentials.shop.menu_not_allowed");
        OwnerMenu.open(player, found.get());
        return 1;
    }

    /** Links or unlinks the block the player looks at to the shop whose storage it touches. See {@link ShopLinks}. */
    private static int link(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return fail(src, CS + "error", "players only");
        Optional<BlockPos> pos = lookedAtBlock(player);
        if (pos.isEmpty()) return fail(src, "commands.neoessentials.shop.link_look");
        return ShopLinks.toggle(player, LevelCompat.of(player), pos.get()) ? 1 : 0;
    }

    private static int stats(CommandSourceStack src) {
        Shops shops = running(src);
        ServerPlayer player = src.getPlayer();
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "error", "players only");
        List<SignShop> mine = shops.ownedBy(player.getUUID());
        long sales = mine.stream().mapToLong(s -> s.sales().count()).sum();
        say(src, CS + "stats_header");
        say(src, CS + "stats_total", mine.size(), mine.size(), 0);
        say(src, CS + "stats_sales", sales);
        mine.stream().max(Comparator.comparingLong(s -> s.sales().count())).ifPresent(top -> say(src, CS + "stats_top_seller",
            top.commandShop() ? top.commands().label() : top.item() == null ? "?" : top.item().replace("minecraft:", ""), top.sales().count()));
        return 1;
    }

    private static int limit(CommandSourceStack src) {
        Shops shops = running(src);
        ServerPlayer player = src.getPlayer();
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "error", "players only");
        int max = ShopLifecycle.maxShopsPerPlayer();
        say(src, CS + "limit_status", shops.ownedBy(player.getUUID()).size(), max < 0 ? "unlimited" : String.valueOf(max));
        return 1;
    }

    // convert, remove, setprice, command

    private static int convert(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        if (player == null) return fail(src, CS + "error", "players only");
        if (!PermissionAPI.hasPermission(player.getUUID(), SignEvents.CREATE)) return fail(src, CS + "no_permission");
        Optional<BlockPos> pos = lookedAtBlock(player);
        if (pos.isEmpty()) return fail(src, CS + "look_at_generic_sign");
        ServerLevel level = LevelCompat.of(player);
        if (!(level.getBlockEntity(pos.get()) instanceof SignBlockEntity sign)) return fail(src, CS + "not_a_sign");
        SignEvents.register(player, level, pos.get(), ShopBlocks.readSign(sign));
        return 1;
    }

    private static int removeLookedAt(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "remove_player_only");
        Optional<SignShop> shop = lookedAt(src);
        if (shop.isEmpty()) {
            shop = lookedAtBlock(player).flatMap(pos -> ShopBlocks.shopsAtChest(shops, LevelCompat.of(player), pos).stream().findFirst());
        }
        if (shop.isEmpty()) return fail(src, CS + "remove_look_required");
        if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(player, 3) && !PermissionAPI.hasPermission(player.getUUID(), SignEvents.ADMIN_REMOVE)
            && !shop.get().ownedBy(player.getUUID())) {
            return fail(src, CS + "remove_no_permission");
        }
        SignShop removed = shop.get();
        if (shops.sign(removed.key()).isEmpty()) return fail(src, CS + "remove_failed");
        SignEvents.remove(removed, "/chestshop remove by " + player.getGameProfile().name() + " (" + player.getUUID() + ")");
        src.sendSuccess(() -> MessageUtil.component(CS + "remove_success", removed.ownerName(), removed.sign().x(), removed.sign().y(),
            removed.sign().z()), true);
        return 1;
    }

    private static int removeAt(CommandSourceStack src, BlockPos pos) {
        Shops shops = running(src);
        if (shops == null) return 0;
        if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) && !has(src, SignEvents.ADMIN_REMOVE)) return fail(src, CS + "no_permission");
        Place place = ShopBlocks.place(src.getLevel(), pos);
        Optional<SignShop> shop = shops.sign(place);
        if (shop.isEmpty()) return fail(src, CS + "remove_not_found_at", pos.getX(), pos.getY(), pos.getZ());
        SignEvents.remove(shop.get(), "/chestshop remove " + place.shortText() + " by " + src.getTextName());
        src.sendSuccess(() -> MessageUtil.component(CS + "remove_success", shop.get().ownerName(), pos.getX(), pos.getY(), pos.getZ()), true);
        return 1;
    }

    private static int setPrice(CommandSourceStack src, String type, double value) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "error", "players only");
        boolean admin = com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) || has(src, "neoessentials.shop.admin.setprice");
        if (!admin && !has(src, "neoessentials.shop.setprice")) return fail(src, CS + "no_permission");
        Optional<SignShop> found = lookedAt(src);
        if (found.isEmpty()) return fail(src, CS + "no_shop_at_sign");
        SignShop shop = found.get();
        if (!admin && !shop.ownedBy(player.getUUID())) return fail(src, CS + "setprice_not_owner");
        BigDecimal price = BigDecimal.valueOf(value);
        SignShop changed = switch (type.toLowerCase(Locale.ROOT)) {
            case "buy" -> shop.withPrices(price, shop.sell());
            case "sell" -> shop.commandShop() ? null : shop.withPrices(shop.buy(), price);
            case "both" -> shop.commandShop() ? null : shop.withPrices(price, price);
            default -> null;
        };
        if (changed == null) return fail(src, CS + "setprice_invalid_type");
        shops.put(changed);
        ShopBlocks.writeSign(src.getServer(), changed);
        ShopHolograms.refresh(changed);
        ShopLifecycle.change(player.getGameProfile().name() + " (" + player.getUUID() + ") set the " + type + " price to "
            + price.toPlainString() + ": " + SignEvents.describe(changed));
        say(src, CS + "setprice_success", type, Economy.symbol(), price.toPlainString());
        return 1;
    }

    private static int editCommands(CommandSourceStack src, String action, String value) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "error", "players only");
        Optional<SignShop> found = lookedAt(src);
        if (found.isEmpty()) return fail(src, CS + "look_at_sign");
        SignShop shop = found.get();
        if (!shop.commandShop()) return fail(src, CS + "cmd_not_command_shop");
        if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) && !manages(player, shop)) return fail(src, CS + "no_permission");
        SignShop.CommandSale sale = shop.commands();
        if (action.equals("list")) {
            listCommands(src, shop);
            if (sale.commands().isEmpty()) say(src, CS + "cmd_list_empty");
            return 1;
        }
        List<String> commands = new ArrayList<>(sale.commands());
        boolean asPlayer = sale.runAsPlayer();
        String permission = sale.permission();
        switch (action) {
            case "add" -> commands.add(value);
            case "clear" -> commands.clear();
            case "runas" -> {
                String mode = value.toLowerCase(Locale.ROOT);
                if (!mode.equals("console") && !mode.equals("player")) return fail(src, "commands.neoessentials.npcshop.editlisting_bad_runas");
                asPlayer = mode.equals("player");
            }
            default -> permission = value.equalsIgnoreCase("none") ? null : value;
        }
        SignShop changed = shop.withCommands(new SignShop.CommandSale(commands, asPlayer, permission, sale.label()));
        shops.put(changed);
        ShopLifecycle.change(player.getGameProfile().name() + " (" + player.getUUID() + ") changed the commands (" + action
            + (value == null ? "" : " " + value) + ") of " + SignEvents.describe(changed) + "; now: " + String.join(" | ", commands));
        say(src, CS + "cmd_edit_success", action, commands.size());
        return 1;
    }

    private static void listCommands(CommandSourceStack src, SignShop shop) {
        SignShop.CommandSale sale = shop.commands();
        say(src, CS + "cmd_list_header", sale.label(), sale.runAsPlayer() ? "player" : "console", sale.permission() != null ? sale.permission() : "none");
        for (int i = 0; i < sale.commands().size(); i++) say(src, CS + "cmd_list_entry", i + 1, sale.commands().get(i));
    }

    // export, import, reload, pricing

    private static int export(CommandSourceStack src) {
        Shops shops = running(src);
        if (shops == null) return 0;
        if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) && !has(src, "neoessentials.shop.admin.csv.export")) return fail(src, CS + "no_permission");
        // Every sign shop is written, command shops and shops still waiting for an item too.
        java.util.Collection<SignShop> all = shops.signs();
        String csv = ShopCsv.export(all);
        int count = all.size();
        Path file = ShopLifecycle.csvPath();
        String shown = ShopCsv.shown(file, Path.of(""));
        MinecraftServer server = src.getServer();
        background("NeoEssentials-Shop-Export", () -> {
            try {
                if (file.getParent() != null) Files.createDirectories(file.getParent());
                Files.writeString(file, csv, StandardCharsets.UTF_8);
                server.execute(() -> src.sendSuccess(() -> MessageUtil.component(CS + "export_success", count, shown), true));
            } catch (Exception e) {
                server.execute(() -> src.sendFailure(MessageUtil.component(CS + "export_failed", e.getMessage())));
            }
        });
        return 1;
    }

    private static int importCsv(CommandSourceStack src, boolean create) {
        Shops shops = running(src);
        if (shops == null) return 0;
        if (!com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) && !has(src, "neoessentials.shop.admin.csv.import")) return fail(src, CS + "no_permission");
        Path file = ShopLifecycle.csvPath();
        String shown = ShopCsv.shown(file, Path.of(""));
        MinecraftServer server = src.getServer();
        background("NeoEssentials-Shop-Import", () -> {
            String csv;
            try {
                if (!Files.exists(file)) {
                    server.execute(() -> src.sendFailure(MessageUtil.component(CS + "import_file_not_found", shown)));
                    return;
                }
                csv = Files.readString(file, StandardCharsets.UTF_8);
            } catch (Exception e) {
                server.execute(() -> src.sendFailure(MessageUtil.component(CS + "import_failed", e.getMessage())));
                return;
            }
            server.execute(() -> {
                ShopCsv.Applied applied = applyCsv(csv, create, "/chestshop import by " + src.getTextName());
                src.sendSuccess(() -> MessageUtil.component(CS + "import_success", applied.details(), shown), true);
            });
        });
        return 1;
    }

    /** Applies CSV prices to the shops. Server thread; also the dashboard. */
    static ShopCsv.Applied applyCsv(String csv, boolean create, String by) {
        Shops shops = Shops.get();
        ShopCsv.Rows rows = ShopCsv.parse(csv);
        ShopCsv.Applied applied = ShopCsv.apply(rows.rows(), shops.signs(), create);
        for (SignShop changed : applied.changed()) {
            shops.put(changed);
            ShopBlocks.writeSign(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), changed);
            ShopHolograms.refresh(changed);
        }
        ShopLifecycle.change("CSV import by " + by + ": " + applied.details() + (rows.skipped().isEmpty() ? ""
            : "; unreadable rows: " + String.join(" / ", rows.skipped())));
        return new ShopCsv.Applied(applied.changed(), applied.updated(), applied.created(), applied.skipped() + rows.skipped().size(),
            rows.skipped().isEmpty() ? applied.details() : applied.details() + " Unreadable=" + rows.skipped().size());
    }

    private static int reload(CommandSourceStack src) {
        ShopLifecycle.reload(src.getServer(), problem -> {
            if (problem != null) src.sendFailure(MessageUtil.component(CS + "error", problem));
            else src.sendSuccess(() -> MessageUtil.component(CS + "reload_success", Shops.get().signCount()), true);
        });
        return 1;
    }

    private static int pricing(CommandSourceStack src) {
        Pricing pricing = ShopLifecycle.pricing();
        say(src, CS + "pricing_header");
        say(src, CS + "pricing_enabled", pricing.enabled());
        say(src, CS + "pricing_rules", pricing.ruleCount());
        if (!pricing.enabled()) say(src, CS + "pricing_off_hint");
        return 1;
    }

    // hologram

    private static Optional<SignShop> atSign(CommandContext<CommandSourceStack> ctx) {
        Shops shops = Shops.get();
        if (shops == null) return Optional.empty();
        return shops.sign(ShopBlocks.place(ctx.getSource().getLevel(), at(ctx)));
    }

    /**
     * @param offset where to move it relative to the sign; null moves it to where the player stands
     */
    private static int hologram(CommandSourceStack src, Optional<SignShop> found, String action, double[] offset, String missing) {
        ServerPlayer player = src.getPlayer();
        Shops shops = running(src);
        if (shops == null) return 0;
        if (player == null) return fail(src, CS + "error", "players only");
        if (found.isEmpty()) return fail(src, CS + missing);
        SignShop shop = found.get();
        if (!manages(player, shop)) return fail(src, CS + "hologram_owner_only_" + action);
        SignShop.Hologram h = shop.hologram();
        SignShop changed;
        switch (action) {
            case "enable" -> {
                if (h.enabled()) {
                    say(src, CS + "hologram_already_enabled");
                    return 1;
                }
                changed = shop.withHologram(new SignShop.Hologram(true, h.x(), h.y(), h.z()));
            }
            case "disable" -> {
                if (!h.enabled()) {
                    say(src, CS + "hologram_already_disabled");
                    return 1;
                }
                changed = shop.withHologram(new SignShop.Hologram(false, h.x(), h.y(), h.z()));
            }
            default -> {
                if (!h.enabled()) return fail(src, CS + "hologram_not_enabled");
                double[] o = offset != null ? offset : new double[] {player.getX() - shop.sign().x(), player.getY() - shop.sign().y(),
                    player.getZ() - shop.sign().z()};
                changed = shop.withHologram(new SignShop.Hologram(true, o[0], o[1], o[2]));
            }
        }
        shops.put(changed);
        ShopHolograms.refresh(changed);
        SignShop.Hologram now = changed.hologram();
        switch (action) {
            case "enable" -> say(src, CS + "hologram_enabled");
            case "disable" -> say(src, CS + "hologram_removed");
            default -> say(src, CS + "hologram_moved", String.format(Locale.ROOT, "%.2f", now.x()), String.format(Locale.ROOT, "%.2f", now.y()),
                String.format(Locale.ROOT, "%.2f", now.z()));
        }
        return 1;
    }

    private static int help(CommandSourceStack src) {
        for (String k : List.of("help_header", "help_list", "help_info", "help_menu", "help_link", "help_setprice", "help_command", "help_stats", "help_limit",
            "help_pricing", "help_hologram_enable", "help_hologram_disable", "help_hologram_move", "help_hologram_movepos", "help_export",
            "help_import", "help_convert", "help_remove", "help_remove_coords", "help_reload", "help_signs_hint")) {
            say(src, CS + k);
        }
        return 1;
    }

    // Helpers

    /**
     * Whether a player manages a shop: its owner, or for an admin shop anyone who may make admin
     * shops. Staff do not manage players' holograms or commands for them.
     */
    static boolean manages(ServerPlayer player, SignShop shop) {
        return shop.admin() ? PermissionAPI.hasPermission(player.getUUID(), SignEvents.CREATE_ADMIN) : shop.ownedBy(player.getUUID());
    }

    private static Optional<SignShop> lookedAt(CommandSourceStack src) {
        ServerPlayer player = src.getPlayer();
        Shops shops = Shops.get();
        if (player == null || shops == null) return Optional.empty();
        return lookedAtBlock(player).flatMap(pos -> shops.sign(ShopBlocks.place(LevelCompat.of(player), pos)));
    }

    private static Optional<BlockPos> lookedAtBlock(ServerPlayer player) {
        HitResult hit = player.pick(5.0, 0.0f, false);
        return hit.getType() == HitResult.Type.BLOCK ? Optional.of(((BlockHitResult) hit).getBlockPos()) : Optional.empty();
    }

    private static Shops running(CommandSourceStack src) {
        Shops shops = Shops.get();
        if (shops == null) src.sendFailure(MessageUtil.component(CS + "error", "the shops are not running"));
        return shops;
    }

    private static boolean has(CommandSourceStack src, String node) {
        return src.getEntity() != null && PermissionAPI.hasPermission(src.getEntity().getUUID(), node);
    }

    private static void background(String name, Runnable work) {
        Thread t = new Thread(work, name);
        t.setDaemon(true);
        t.start();
    }

    private static void say(CommandSourceStack src, String key, Object... args) {
        Supplier<Component> message = () -> MessageUtil.component(key, args);
        src.sendSuccess(message, false);
    }

    private static int fail(CommandSourceStack src, String key, Object... args) {
        src.sendFailure(MessageUtil.component(key, args));
        return 0;
    }
}
