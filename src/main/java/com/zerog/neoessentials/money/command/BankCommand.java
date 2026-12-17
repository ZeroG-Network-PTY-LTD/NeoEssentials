package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.List;

/**
 * Operator tools for the bank's records: {@code /bank tx <number>} shows a transaction,
 * {@code /bank statement <player> [count]} a player's newest transactions, and
 * {@code /bank undo <number>} pays a transaction back as a new one. The full records are text
 * files in {@code neoessentials/bank/records/}.
 */
final class BankCommand {
    private BankCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("bank")
            .requires(Talk.allowed("neoessentials.economy.bank.lookup"))
            .then(Commands.literal("tx")
                .then(Commands.argument("number", LongArgumentType.longArg(1))
                    .executes(ctx -> transaction(ctx.getSource(), LongArgumentType.getLong(ctx, "number")))))
            .then(Commands.literal("statement")
                .then(Commands.argument("player", StringArgumentType.word()).suggests(Talk.ONLINE_PLAYERS)
                    .executes(ctx -> statement(ctx.getSource(), StringArgumentType.getString(ctx, "player"), 10))
                    .then(Commands.argument("count", IntegerArgumentType.integer(1, 100))
                        .executes(ctx -> statement(ctx.getSource(), StringArgumentType.getString(ctx, "player"),
                            IntegerArgumentType.getInteger(ctx, "count"))))))
            .then(Commands.literal("undo")
                .requires(Talk.allowed("neoessentials.economy.bank.undo"))
                .then(Commands.argument("number", LongArgumentType.longArg(1))
                    .executes(ctx -> undo(ctx.getSource(), LongArgumentType.getLong(ctx, "number"))))));
    }

    private static int transaction(CommandSourceStack source, long seq) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        Talk.read(source, economy, () -> economy.transactionLines(seq), lines -> {
            if (lines.isEmpty()) source.sendFailure(MessageUtil.error("commands.neoessentials.bank.not_found", seq));
            else send(source, lines);
        });
        return 1;
    }

    private static int statement(CommandSourceStack source, String typed, int count) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        var target = Talk.target(source, typed, "commands.neoessentials.eco.player_not_found");
        if (target.isEmpty()) return 0;
        var balance = economy.balance(target.get().uuid());
        if (balance.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.no_account", target.get().name()));
            return 0;
        }
        String header = MessageUtil.localize("commands.neoessentials.bank.statement_header", target.get().name(),
            economy.format(balance.getAsLong()), target.get().uuid());
        Talk.read(source, economy, () -> economy.historyLines(target.get().uuid(), count), lines -> {
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", header), false);
            send(source, lines);
        });
        return 1;
    }

    private static int undo(CommandSourceStack source, long seq) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        String by = Talk.by(source);
        Talk.read(source, economy, () -> economy.undo(seq, by), result -> {
            if (result instanceof PaymentResult.Completed done) {
                source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.bank.undone", seq, done.transaction().seq()), true);
            } else if (result instanceof PaymentResult.Rejected r) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.bank.undo_refused", seq,
                    r.why().name().toLowerCase().replace('_', ' ') + (r.account() == null ? "" : " (" + economy.name(r.account()) + ")")));
            } else {
                Talk.notDone(source, economy, result, "commands.neoessentials.economy.storage_failed");
            }
        });
        return 1;
    }

    private static void send(CommandSourceStack source, List<String> lines) {
        for (String line : lines) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", line), false);
    }
}
