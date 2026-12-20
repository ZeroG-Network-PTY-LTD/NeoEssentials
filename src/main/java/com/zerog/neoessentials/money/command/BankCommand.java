package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.api.PaymentGate;
import net.minecraft.commands.SharedSuggestionProvider;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

import java.util.List;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * Operator tools for the bank's records: {@code /bank tx <number>} shows a transaction,
 * {@code /bank statement <player> [count]} a player's newest transactions ({@code server} and
 * {@code tax} name the server's own accounts, {@code "system:<name>"} in quotes any other), and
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
                .then(Commands.argument("player", StringArgumentType.string())
                    .suggests((ctx, builder) -> SharedSuggestionProvider.suggest(Stream.concat(Stream.of("server", "tax"),
                        ctx.getSource().getServer().getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().getName())), builder))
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

    /**
     * {@code server}, {@code tax} or {@code system:<name>}: one of the server's own accounts. These
     * names win over a player who happens to be called "server" or "tax"; this is an operator tool
     * and the records name such a player by UUID anyway.
     */
    private static Optional<AccountId> systemAccount(String typed) {
        if (typed.equals("server")) return Optional.of(AccountId.SERVER);
        if (typed.equals("tax")) return Optional.of(AccountId.TAX);
        if (typed.startsWith("system:") && typed.length() > "system:".length()) {
            try {
                return Optional.of(AccountId.parse(typed));
            } catch (IllegalArgumentException e) {
                return Optional.empty();
            }
        }
        return Optional.empty();
    }

    private static int systemStatement(CommandSourceStack source, Economy economy, AccountId account, int count) {
        String header = MessageUtil.localize("commands.neoessentials.bank.statement_header", economy.name(account),
            economy.format(economy.balance(account).orElse(0)), account);
        Talk.read(source, economy, () -> economy.historyLines(account, count), lines -> {
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", header), false);
            send(source, lines);
        });
        return 1;
    }

    private static int statement(CommandSourceStack source, String typed, int count) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        Optional<AccountId> system = systemAccount(typed);
        if (system.isPresent()) return systemStatement(source, economy, system.get(), count);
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
        // Find it off the server thread (it reads the ledger), then undo it on the server thread,
        // where other mods get their say (PaymentAttemptEvent) like for any payment.
        Talk.read(source, economy, () -> economy.findUndo(seq), found -> {
            if (found.refused() != null) {
                refused(source, economy, seq, found.refused(), "");
                return;
            }
            PaymentGate.Outcome outcome = economy.undo(found.original(), by);
            PaymentResult result = outcome.result();
            if (result instanceof PaymentResult.Completed done) {
                source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.bank.undone", seq, done.transaction().seq()), true);
            } else if (result instanceof PaymentResult.Rejected r) {
                refused(source, economy, seq, r, outcome.message());
            } else {
                Talk.notDone(source, economy, result, "commands.neoessentials.economy.storage_failed");
            }
        });
        return 1;
    }

    /** @param message why a mod cancelled it, or empty */
    private static void refused(CommandSourceStack source, Economy economy, long seq, PaymentResult.Rejected r, String message) {
        String why = message.isEmpty() ? r.why().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : message;
        source.sendFailure(MessageUtil.error("commands.neoessentials.bank.undo_refused", seq,
            why + (r.account() == null ? "" : " (" + economy.name(r.account()) + ")")));
    }

    private static void send(CommandSourceStack source, List<String> lines) {
        for (String line : lines) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.history.entry", line), false);
    }
}
