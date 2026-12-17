package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

/** {@code /balance} ({@code /bal}, {@code /money}) and {@code /baltop} ({@code /balancetop}, {@code /btop}). */
final class BalanceCommands {
    private static final int PAGE_SIZE = 10;
    private static final long CACHE_MILLIS = 60_000;

    private record Entry(UUID player, String name, long units) {}
    private record Ranking(List<Entry> entries, long total, long madeAt, Economy economy, long changes) {}
    private static volatile Ranking ranking;
    private static final AtomicBoolean building = new AtomicBoolean();

    private BalanceCommands() {}

    static void registerBalance(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("balance")
            .executes(ctx -> own(ctx.getSource()))
            .then(Commands.argument("player", StringArgumentType.word())
                .requires(Talk.allowed("neoessentials.economy.balance.others"))
                .suggests(Talk.ONLINE_PLAYERS)
                .executes(ctx -> other(ctx.getSource(), StringArgumentType.getString(ctx, "player")))));
        dispatcher.register(Commands.literal("bal").executes(ctx -> own(ctx.getSource())));
        dispatcher.register(Commands.literal("money").executes(ctx -> own(ctx.getSource())));
    }

    static void registerBaltop(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : new String[]{"baltop", "balancetop", "btop"}) {
            dispatcher.register(Commands.literal(name)
                .requires(Talk.allowed("neoessentials.economy.baltop"))
                .executes(ctx -> baltop(ctx.getSource(), 1))
                .then(Commands.argument("page", IntegerArgumentType.integer(1))
                    .executes(ctx -> baltop(ctx.getSource(), IntegerArgumentType.getInteger(ctx, "page")))));
        }
    }

    private static int own(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.balance.player_not_found"));
            return 0;
        }
        if (!PermissionAPI.hasPermission(player.getUUID(), "neoessentials.economy.balance")) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.no_permission"));
            return 0;
        }
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        // Normally opened at join; this covers an economy that started after the player joined.
        economy.ensureAccount(player.getUUID(), player.getUUID().toString());
        return show(source, economy, economy.balance(player.getUUID()), player.getGameProfile().getName());
    }

    private static int other(CommandSourceStack source, String typed) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        var target = Talk.target(source, typed, "commands.neoessentials.balance.player_not_found");
        if (target.isEmpty()) return 0;
        return show(source, economy, economy.balance(target.get().uuid()), target.get().name());
    }

    private static int show(CommandSourceStack source, Economy economy, OptionalLong units, String name) {
        if (units.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.no_account", name));
            return 0;
        }
        String amount = Talk.plain(economy, units.getAsLong());
        source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.balance", amount, economy.currency().symbol()), false);
        return 1;
    }

    private static int baltop(CommandSourceStack source, int page) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        Ranking r = ranking;
        if (r == null || r.economy() != economy) {
            rebuild(economy);
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.baltop.building"), false);
            return 1;
        }
        boolean current = r.changes() == economy.changes() && System.currentTimeMillis() - r.madeAt() < CACHE_MILLIS;
        if (!current) rebuild(economy);
        if (r.entries().isEmpty()) {
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.baltop.empty"), false);
            return 1;
        }
        int pages = (r.entries().size() + PAGE_SIZE - 1) / PAGE_SIZE;
        int shown = Math.min(page, pages);
        long age = (System.currentTimeMillis() - r.madeAt()) / 1000;
        String symbol = economy.currency().symbol();
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.baltop.header", shown, pages, age), false);
        for (int i = (shown - 1) * PAGE_SIZE; i < Math.min(shown * PAGE_SIZE, r.entries().size()); i++) {
            Entry e = r.entries().get(i);
            int rank = i + 1;
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.baltop.entry", rank, e.name(),
                Talk.plain(economy, e.units()), symbol), false);
        }
        source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.baltop.total", Talk.plain(economy, r.total()), symbol), false);
        if (!current) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.baltop.refreshing"), false);
        return 1;
    }

    /**
     * Makes the ranking again off the server thread, at most one at a time: the exempt check can
     * load every offline player from the permission plugin (LuckPerms reads its storage for each).
     * The list shown meanwhile is the last one, with its age in the header.
     */
    private static void rebuild(Economy economy) {
        if (!building.compareAndSet(false, true)) return;
        try {
            economy.read(() -> ranking(economy), made -> {
                ranking = made;
                building.set(false);
            }, failed -> building.set(false));
        } catch (RejectedExecutionException stopped) {
            building.set(false);
        }
    }

    /**
     * Players with {@code neoessentials.economy.baltop.exempt} are left out. Made again after any
     * transaction, or after a minute for permission changes.
     */
    private static Ranking ranking(Economy economy) {
        long changes = economy.changes();
        List<Entry> entries = new ArrayList<>();
        long total = 0;
        for (Map.Entry<UUID, Long> e : economy.playerBalances().entrySet()) {
            if (PermissionAPI.hasPermission(e.getKey(), "neoessentials.economy.baltop.exempt")) continue;
            entries.add(new Entry(e.getKey(), economy.name(e.getKey()), e.getValue()));
            total += e.getValue();
        }
        entries.sort((a, b) -> Long.compare(b.units(), a.units()));
        return new Ranking(List.copyOf(entries), total, System.currentTimeMillis(), economy, changes);
    }
}
