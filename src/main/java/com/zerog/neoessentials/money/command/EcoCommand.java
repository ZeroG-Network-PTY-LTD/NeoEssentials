package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.context.ParsedCommandNode;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.ArgumentCommandNode;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.commands.arguments.selector.EntitySelector;
import net.minecraft.server.level.ServerPlayer;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * {@code /eco} ({@code /economy}): {@code give|take|set <player> <amount>}, {@code reset <player>}
 * and {@code history [player]}. Each change is one payment to or from the server account.
 *
 * <p>{@code <player>} is a name, online or offline, or a vanilla selector such as {@code @p},
 * {@code @a} or {@code @a[distance=..10]}, so command blocks and quest mods can pay players. The
 * selector is the game's own, with its own rules: only sources with OP level 2 (command blocks,
 * the console, RCON, operators) may use one. A selector changes every player it matches, one
 * payment each, and the reply sums them up.
 */
final class EcoCommand {
    private static final int HISTORY_LINES = 20;
    static final String PLAYER = "player";

    enum Action { GIVE, TAKE, SET, RESET }

    private EcoCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : new String[]{"eco", "economy"}) {
            dispatcher.register(Commands.literal(name)
                .requires(Talk.allowed("neoessentials.economy.eco"))
                .then(withAmount("give", Action.GIVE, 0.01))
                .then(withAmount("take", Action.TAKE, 0.01))
                .then(withAmount("set", Action.SET, 0.0))
                .then(Commands.literal("reset")
                    .then(Commands.argument(PLAYER, EntityArgument.players())
                        .executes(ctx -> change(ctx, Action.RESET, 0))))
                .then(Commands.literal("history")
                    .executes(ctx -> history(ctx.getSource(), ctx.getSource().getPlayerOrException().getUUID(),
                        ctx.getSource().getPlayerOrException().getGameProfile().name(), false))
                    .then(Commands.argument(PLAYER, EntityArgument.players())
                        .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 2))
                        .executes(ctx -> {
                            if (Talk.economy(ctx.getSource()) == null) return 0;
                            List<Talk.Target> targets = targets(ctx, "commands.neoessentials.eco.player_not_found");
                            // With several players, each history carries its own name. For a player
                            // source the history is read off the server thread and arrives later, so
                            // the name is sent with it, not before it.
                            boolean named = targets.size() > 1;
                            for (Talk.Target t : targets) history(ctx.getSource(), t.uuid(), t.name(), named);
                            return targets.size();
                        }))));
        }
    }

    private static LiteralArgumentBuilder<CommandSourceStack> withAmount(String literal, Action action, double min) {
        return Commands.literal(literal)
            .then(Commands.argument(PLAYER, EntityArgument.players())
                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(min))
                    .executes(ctx -> change(ctx, action, DoubleArgumentType.getDouble(ctx, "amount")))));
    }

    /**
     * The players a {@code <player>} argument means. A typed name works as it always did, online or
     * offline. A selector is resolved by the game, which also checks the source may use one (and
     * throws its own message if not). Empty after telling the source: a selector that matched
     * nobody, or a name that is no player.
     */
    static List<Talk.Target> targets(CommandContext<CommandSourceStack> ctx, String notFoundKey) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        EntitySelector selector = ctx.getArgument(PLAYER, EntitySelector.class);
        String typed = typed(ctx, PLAYER);
        if (!selector.usesSelector()) {
            return Talk.target(source, typed, notFoundKey).map(List::of).orElse(List.of());
        }
        List<Talk.Target> found = new ArrayList<>();
        for (ServerPlayer p : selector.findPlayers(source)) found.add(new Talk.Target(p.getUUID(), p.getGameProfile().name(), p));
        if (found.isEmpty()) source.sendFailure(MessageUtil.error("commands.neoessentials.eco.no_match", typed));
        return found;
    }

    /** What was typed for an argument, as written ({@code Steve}, {@code @a[limit=2]}); empty if it is not there. */
    static String typed(CommandContext<?> ctx, String argument) {
        for (ParsedCommandNode<?> node : ctx.getNodes()) {
            if (node.getNode() instanceof ArgumentCommandNode<?, ?> arg && arg.getName().equals(argument)) {
                return node.getRange().get(ctx.getInput());
            }
        }
        return "";
    }

    private static int change(CommandContext<CommandSourceStack> ctx, Action action, double typedAmount) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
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
        List<Talk.Target> targets = targets(ctx, "commands.neoessentials.eco.player_not_found");
        if (targets.isEmpty()) return 0;

        String plain = Talk.money(economy, units), symbol = Talk.NO_SYMBOL;
        List<UUID> players = targets.stream().map(Talk.Target::uuid).toList();
        Tally tally = changeAll(money(economy), action, players, units, Talk.by(source),
            (player, refused) -> {
                String failedKey = action == Action.TAKE ? "commands.neoessentials.eco.take_failed" : "commands.neoessentials.eco.give_failed";
                Talk.notDone(source, economy, refused, failedKey, Talk.plain(economy, units), nameOf(targets, player));
            },
            player -> {
                ServerPlayer online = source.getServer().getPlayerList().getPlayer(player);
                if (online != null) online.sendSystemMessage(MessageUtil.info(notifyKey(action), plain, symbol));
            });

        if (tally.done() == 0) return 0;
        // One player, by name or by a selector that matched one: the same reply as always.
        if (players.size() == 1) {
            String name = targets.get(0).name();
            switch (action) {
                case GIVE -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.give", plain, name, symbol), false);
                case TAKE -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.take", plain, name, symbol), false);
                case SET -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.set", name, plain, symbol), false);
                case RESET -> source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.eco.reset", name, plain, symbol), false);
            }
            return 1;
        }
        String total = Talk.money(economy, tally.total());
        source.sendSuccess(() -> MessageUtil.success(tally.replyKey(action), plain, tally.done(), total), false);
        if (tally.failed() > 0) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.eco.many_failed", tally.failed(), tally.matched()));
        }
        return tally.done();
    }

    private static String nameOf(List<Talk.Target> targets, UUID player) {
        for (Talk.Target t : targets) if (t.uuid().equals(player)) return t.name();
        return player.toString();
    }

    private static String notifyKey(Action action) {
        return switch (action) {
            case GIVE -> "commands.neoessentials.eco.received_give";
            case TAKE -> "commands.neoessentials.eco.take_notify";
            case SET -> "commands.neoessentials.eco.set_notify";
            case RESET -> "commands.neoessentials.eco.reset_notify";
        };
    }

    // The money side, without the game, so it can be tested on a bank of its own.

    /** What {@code /eco} needs from the economy. In the game it is the running {@link Economy}. */
    interface Money {
        Currency currency();

        /** With {@code openMissing}, a player without an account gets one only if the payment goes through. */
        PaymentResult pay(Payment payment, boolean openMissing);

        /** Empty if the balance already is the target. Opens a missing account the same way. */
        Optional<PaymentResult> setBalance(UUID player, long target, String reason, String by, String note, boolean openMissing);
    }

    static Money money(Economy economy) {
        return new Money() {
            @Override public Currency currency() { return economy.currency(); }
            @Override public PaymentResult pay(Payment payment, boolean openMissing) { return economy.pay(payment, openMissing); }
            @Override public Optional<PaymentResult> setBalance(UUID player, long target, String reason, String by, String note, boolean openMissing) {
                return economy.setBalance(player, target, reason, by, note, openMissing);
            }
        };
    }

    /**
     * One change to one player. A player without an account gets one as part of the payment, so a
     * refused change (too much, cancelled by a mod, not enough money to take) opens nothing (#139).
     * Empty for a set or reset to the balance the player already has.
     */
    static Optional<PaymentResult> apply(Money money, Action action, UUID player, long units, String by) {
        AccountId account = AccountId.player(player);
        Currency currency = money.currency();
        return switch (action) {
            case GIVE -> Optional.of(money.pay(Payment.of("admin.give", by).move(AccountId.SERVER, account, currency, units).note(""), true));
            case TAKE -> Optional.of(money.pay(Payment.of("admin.take", by).move(account, AccountId.SERVER, currency, units).note(""), true));
            case SET -> money.setBalance(player, units, "admin.set", by, "Set to " + currency.format(units), true);
            case RESET -> money.setBalance(player, units, "admin.reset", by, "Reset to the starting balance", true);
        };
    }

    /**
     * How a change to several players went. {@code total} is what was given or taken altogether.
     *
     * @param matched how many players the name or selector meant
     */
    record Tally(int matched, int done, int failed, long total) {
        /** The reply for a change to several players, or {@code no_match} when there was nobody. */
        String replyKey(Action action) {
            if (matched == 0) return "commands.neoessentials.eco.no_match";
            return switch (action) {
                case GIVE -> "commands.neoessentials.eco.give_many";
                case TAKE -> "commands.neoessentials.eco.take_many";
                case SET -> "commands.neoessentials.eco.set_many";
                case RESET -> "commands.neoessentials.eco.reset_many";
            };
        }
    }

    /**
     * Makes the change for each player, one payment each. A refusal for one player does not stop
     * the others. An empty list changes nothing.
     *
     * @param refused told about each player whose change did not go through
     * @param changed told about each player whose change did
     */
    static Tally changeAll(Money money, Action action, List<UUID> players, long units, String by,
                           BiConsumer<UUID, PaymentResult> refused, Consumer<UUID> changed) {
        int done = 0, failed = 0;
        long total = 0;
        for (UUID player : players) {
            Optional<PaymentResult> result = apply(money, action, player, units, by);
            if (result.isPresent() && !result.get().ok()) {
                failed++;
                refused.accept(player, result.get());
                continue;
            }
            done++;
            if (action == Action.GIVE || action == Action.TAKE) total = Math.addExact(total, units);
            changed.accept(player);
        }
        return new Tally(players.size(), done, failed, total);
    }

    /**
     * The newest bank transactions, then the old economy's free-text history. Read off the server thread.
     *
     * @param named whether to start with the player's name, for a history that is one of several;
     *              sent together with the history, so it stays above the right one
     */
    static int history(CommandSourceStack source, UUID player, String name, boolean named) {
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        Talk.read(source, economy, () -> economy.historyLines(player, HISTORY_LINES), lines -> {
            if (named) source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.eco.history_for", name), false);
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
