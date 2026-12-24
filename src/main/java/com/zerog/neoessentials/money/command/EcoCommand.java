package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * {@code /eco} ({@code /economy}): {@code give|take|set <player> <amount>}, {@code reset <player>}
 * and {@code history [player]}. Each change is one payment to or from the server account.
 */
final class EcoCommand {
    private static final int HISTORY_LINES = 20;

    private enum Action { GIVE, TAKE, SET, RESET }

    private EcoCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : new String[]{"eco", "economy"}) {
            dispatcher.register(Commands.literal(name)
                .requires(Talk.allowed("neoessentials.economy.eco"))
                .then(withAmount("give", Action.GIVE, 0.01))
                .then(withAmount("take", Action.TAKE, 0.01))
                .then(withAmount("set", Action.SET, 0.0))
                .then(Commands.literal("reset")
                    .then(Commands.argument("player", StringArgumentType.word()).suggests(Talk.ONLINE_PLAYERS)
                        .executes(ctx -> change(ctx.getSource(), Action.RESET, StringArgumentType.getString(ctx, "player"), 0))))
                .then(Commands.literal("history")
                    .executes(ctx -> history(ctx.getSource(), ctx.getSource().getPlayerOrException().getUUID(),
                        ctx.getSource().getPlayerOrException().getGameProfile().name()))
                    .then(Commands.argument("player", StringArgumentType.word())
                        .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 2))
                        .suggests(Talk.ONLINE_PLAYERS)
                        .executes(ctx -> {
                            var target = Talk.target(ctx.getSource(), StringArgumentType.getString(ctx, "player"),
                                "commands.neoessentials.eco.player_not_found");
                            return target.map(t -> history(ctx.getSource(), t.uuid(), t.name())).orElse(0);
                        }))));
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> withAmount(String literal, Action action, double min) {
        return Commands.literal(literal)
            .then(Commands.argument("player", StringArgumentType.word()).suggests(Talk.ONLINE_PLAYERS)
                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(min))
                    .executes(ctx -> change(ctx.getSource(), action, StringArgumentType.getString(ctx, "player"),
                        DoubleArgumentType.getDouble(ctx, "amount")))));
    }

    private static int change(CommandSourceStack source, Action action, String typed, double typedAmount) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        var found = Talk.target(source, typed, "commands.neoessentials.eco.player_not_found");
        if (found.isEmpty()) return 0;
        UUID player = found.get().uuid();
        String name = found.get().name();
        OptionalLong amount = switch (action) {
            case RESET -> OptionalLong.of(economy.startingBalance());
            case SET -> Amounts.notNegative(typedAmount, economy.currency());
            default -> Amounts.positive(typedAmount, economy.currency());
        };
        if (amount.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.bad_amount", economy.currency().decimals()));
            return 0;
        }
        long units = amount.getAsLong();
        String by = Talk.by(source);
        // Like the old economy, an admin may give to a player who has no account yet: it is opened first.
        if (!economy.hasAccount(player)) {
            PaymentResult opened = economy.openAccount(player, by);
            if (!opened.ok() && !economy.hasAccount(player)) {
                // Cancelled by a mod (AccountOpeningEvent) or not saved.
                Talk.notDone(source, economy, opened, "commands.neoessentials.economy.storage_failed");
                return 0;
            }
        }
        Optional<PaymentResult> result = switch (action) {
            case GIVE -> Optional.of(economy.payOut(player, units, "admin.give", by, ""));
            case TAKE -> Optional.of(economy.charge(player, units, "admin.take", by, ""));
            case SET -> economy.setBalance(player, units, "admin.set", by, "Set to " + economy.format(units));
            case RESET -> economy.setBalance(player, units, "admin.reset", by, "Reset to the starting balance");
        };
        if (result.isPresent() && !result.get().ok()) {
            String failedKey = action == Action.TAKE ? "commands.neoessentials.eco.take_failed" : "commands.neoessentials.eco.give_failed";
            Talk.notDone(source, economy, result.get(), failedKey, Talk.plain(economy, units), name);
            return 0;
        }
        String plain = Talk.money(economy, units), symbol = Talk.NO_SYMBOL;
        switch (action) {
            case GIVE -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.give", plain, name, symbol), false);
            case TAKE -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.take", plain, name, symbol), false);
            case SET -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.set", name, plain, symbol), false);
            case RESET -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.reset", name, plain, symbol), false);
        }
        ServerPlayer online = source.getServer().getPlayerList().getPlayer(player);
        if (online != null) {
            String key = switch (action) {
                case GIVE -> "commands.neoessentials.eco.received_give";
                case TAKE -> "commands.neoessentials.eco.take_notify";
                case SET -> "commands.neoessentials.eco.set_notify";
                case RESET -> "commands.neoessentials.eco.reset_notify";
            };
            online.sendSystemMessage(MessageUtil.info(key, plain, symbol));
        }
        return 1;
    }

    /** The newest bank transactions, then the old economy's free-text history. Read off the server thread. */
    static int history(CommandSourceStack source, UUID player, String name) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        Talk.read(source, economy, () -> economy.historyLines(player, HISTORY_LINES), lines -> {
            var old = economy.oldHistory(player);
            if (lines.isEmpty() && old.isEmpty()) {
                source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.empty"), false);
                return;
            }
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.header"), false);
            for (String line : lines) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", line), false);
            if (!old.isEmpty()) {
                source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.old_header"), false);
                for (String line : old) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", line), false);
            }
        });
        return 1;
    }
}
