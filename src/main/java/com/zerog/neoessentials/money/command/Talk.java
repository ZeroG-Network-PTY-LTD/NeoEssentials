package com.zerog.neoessentials.money.command;

import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.PaymentResult.Unconfirmed;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.InputValidator;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.util.PlayerLookup;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import com.mojang.brigadier.suggestion.SuggestionProvider;

import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.UUID;
import java.util.function.Predicate;

/** What the economy commands share: the off check, permission checks, finding players, explaining results. */
final class Talk {
    private Talk() {}

    static final SuggestionProvider<CommandSourceStack> ONLINE_PLAYERS = (ctx, builder) -> SharedSuggestionProvider.suggest(
        ctx.getSource().getServer().getPlayerList().getPlayers().stream().map(p -> p.getGameProfile().name()), builder);

    /** The running economy, or null after telling the source why it is off. */
    static Economy economy(CommandSourceStack source) {
        Economy economy = Economy.get();
        if (economy == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.eco.disabled"));
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.off_reason", Economy.offReason()));
        }
        return economy;
    }

    /** OP level 2 or the node; the console always may. */
    static Predicate<CommandSourceStack> allowed(String node) {
        return source -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(source, 2) || source.getPlayer() == null
            || PermissionAPI.hasPermission(source.getPlayer().getUUID(), node);
    }

    static boolean has(CommandSourceStack source, String node) {
        return source.getPlayer() == null || com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(source, 2) || PermissionAPI.hasPermission(source.getPlayer().getUUID(), node);
    }

    /** Who did it, for the records: a player's UUID (shown as their name), else the source's name. */
    static String by(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        return player != null ? player.getUUID().toString() : source.getTextName();
    }

    record Target(UUID uuid, String name, ServerPlayer online) {}

    /** A typed player name, online or offline. Tells the source and returns empty if there is no such player. */
    static Optional<Target> target(CommandSourceStack source, String typed, String notFoundKey) {
        var server = source.getServer();
        InputValidator.ValidationResult valid = InputValidator.validatePlayerName(typed);
        if (!valid.isValid()) {
            source.sendFailure(MessageUtil.error(valid.getErrorMessage()));
            return Optional.empty();
        }
        ServerPlayer online = server.getPlayerList().getPlayerByName(typed);
        if (online != null) return Optional.of(new Target(online.getUUID(), online.getGameProfile().name(), online));
        Optional<UUID> uuid = PlayerLookup.uuid(server, typed);
        if (uuid.isEmpty()) {
            source.sendFailure(MessageUtil.error(notFoundKey, typed));
            return Optional.empty();
        }
        Economy economy = Economy.get();
        if (economy != null) economy.rememberName(uuid.get(), typed);
        return Optional.of(new Target(uuid.get(), typed, null));
    }

    /**
     * Tells the source why a payment did not go through. {@code insufficientKey} is the
     * command's own message for not enough money.
     */
    static void notDone(CommandSourceStack source, Economy economy, PaymentResult result, String insufficientKey, Object... insufficientArgs) {
        if (result instanceof Unconfirmed u) {
            source.sendFailure(MessageUtil.warning("commands.neoessentials.economy.unconfirmed", u.transaction().seq()));
            return;
        }
        if (!(result instanceof Rejected r)) return;
        String who = r.account() == null ? "" : economy.name(r.account());
        switch (r.why()) {
            case INSUFFICIENT_FUNDS -> source.sendFailure(MessageUtil.error(insufficientKey, insufficientArgs));
            case ABOVE_MAXIMUM -> source.sendFailure(MessageUtil.error("commands.neoessentials.economy.above_maximum", who));
            case NO_ACCOUNT -> source.sendFailure(MessageUtil.error("commands.neoessentials.economy.no_account", who));
            case CANCELLED -> source.sendFailure(MessageUtil.error("commands.neoessentials.economy.cancelled"));
            case STORAGE_FAILED -> source.sendFailure(MessageUtil.error("commands.neoessentials.economy.storage_failed"));
            default -> source.sendFailure(MessageUtil.error("commands.neoessentials.economy.refused", r.why().name().toLowerCase().replace('_', ' ')));
        }
    }

    /**
     * Reads the bank's storage for a command. For players it runs off the server thread and
     * answers a moment later. The console and RCON only see what is sent while the command runs,
     * so for them it reads right away; operators use these rarely.
     */
    static <T> void read(CommandSourceStack source, Economy economy, Callable<T> io, Consumer<T> then) {
        Consumer<Exception> failed = e -> source.sendFailure(MessageUtil.error("commands.neoessentials.bank.read_failed", String.valueOf(e.getMessage())));
        if (source.getPlayer() != null) {
            economy.read(io, then, failed);
            return;
        }
        T result;
        try {
            result = io.call();
        } catch (Exception e) {
            failed.accept(e);
            return;
        }
        then.accept(result);
    }

    /** The plain amount for messages that put the currency symbol in themselves. */
    static String plain(Economy economy, long units) {
        return economy.amount(units).toPlainString();
    }

    /**
     * An amount as players see it everywhere, the same as in the records: {@code $1,234.50}. The
     * language files still take the symbol as a separate argument, so callers pass {@link #NO_SYMBOL}
     * there and the symbol is not shown twice.
     */
    static String money(Economy economy, long units) {
        return economy.format(units);
    }

    /** Passed where a message wants the symbol on its own, after {@link #money} already added it. */
    static final String NO_SYMBOL = "";

    /**
     * A price, which may be finer than the currency (0.125 per item): at least the currency's
     * decimals, more only when the price has them. {@code $72.50}, {@code $0.125}.
     */
    static String price(Economy economy, java.math.BigDecimal price) {
        java.math.BigDecimal p = price.stripTrailingZeros();
        int scale = Math.max(economy.currency().decimals(), Math.max(0, p.scale()));
        String digits = String.format(java.util.Locale.ROOT, "%,." + scale + "f", p.abs());
        return (p.signum() < 0 ? "-" : "") + economy.currency().symbol() + digits;
    }
}
