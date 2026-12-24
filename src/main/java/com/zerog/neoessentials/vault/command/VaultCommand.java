package com.zerog.neoessentials.vault.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.util.MessageUtil;
import com.zerog.neoessentials.vault.api.VaultEconomy;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry.Registration;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * {@code /vault [info]} lists the registered providers. {@code /vault convert <from> <to>} moves
 * the balances of online players from one registered economy to another: each player's whole
 * balance is withdrawn from {@code from} and deposited in {@code to}. Needs OP level 3 or
 * {@code neoessentials.vault.admin}.
 */
public final class VaultCommand {
    private static final SuggestionProvider<CommandSourceStack> ECONOMIES = (ctx, b) -> SharedSuggestionProvider.suggest(
        VaultServiceRegistry.getInstance().getEconomyProviders().stream().map(r -> key(r.provider)), b);

    private static final Logger LOGGER = LoggerFactory.getLogger(VaultCommand.class);

    private VaultCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isVaultModuleEnabled() || !ConfigManager.getInstance().isCommandEnabled("vault")) return;
        dispatcher.register(Commands.literal("vault")
            .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 3) || (src.getPlayer() != null
                && PermissionAPI.hasPermission(src.getPlayer().getUUID(), "neoessentials.vault.admin")))
            .executes(ctx -> info(ctx.getSource()))
            .then(Commands.literal("info").executes(ctx -> info(ctx.getSource())))
            .then(Commands.literal("convert")
                .then(Commands.argument("from", StringArgumentType.word()).suggests(ECONOMIES)
                    .then(Commands.argument("to", StringArgumentType.word()).suggests(ECONOMIES)
                        .executes(ctx -> convert(ctx.getSource(), StringArgumentType.getString(ctx, "from"),
                            StringArgumentType.getString(ctx, "to")))))));
    }

    /** What moving one player's balance did. */
    enum Moved {
        MOVED,
        /** Nothing to move, or a step before the withdrawal said no; nothing changed. */
        SKIPPED,
        /** The deposit was refused and the money went back where it was. */
        PUT_BACK,
        /** The deposit was refused and putting the money back was refused too: it is owed. */
        LOST
    }

    /**
     * Adds a player's whole balance in {@code from} to {@code to}. Withdraws first, so a failed
     * deposit can be put back and no money exists twice. If the put-back fails as well, the
     * amount is logged and written to the admin notices, so it can be paid by hand.
     */
    static Moved move(VaultEconomy from, VaultEconomy to, UUID id, Consumer<String> notice) {
        if (!from.hasAccount(id)) return Moved.SKIPPED;
        double balance = from.getBalance(id);
        if (!(balance > 0)) return Moved.SKIPPED;
        if (!to.hasAccount(id) && !to.createPlayerAccount(id)) return Moved.SKIPPED;
        if (!from.withdrawPlayer(id, balance).transactionSuccess()) return Moved.SKIPPED;
        VaultEconomy.EconomyResponse deposit = to.depositPlayer(id, balance);
        if (deposit.transactionSuccess()) return Moved.MOVED;
        VaultEconomy.EconomyResponse back = from.depositPlayer(id, balance);
        if (back.transactionSuccess()) return Moved.PUT_BACK;
        String line = "/vault convert: " + balance + " of " + id + " was taken from " + from.getName() + ", " + to.getName()
            + " refused it (" + deposit.errorMessage + ") and putting it back was refused too (" + back.errorMessage
            + "). Pay " + balance + " to " + id + " by hand.";
        LOGGER.error(line);
        notice.accept(line);
        return Moved.LOST;
    }

    private static String key(VaultEconomy economy) { return economy.getName().replace(" ", ""); }

    private static <T> String list(List<Registration<T>> registrations, Function<T, String> name) {
        String all = registrations.stream().map(r -> name.apply(r.provider) + " [" + r.registeredBy + "]").collect(Collectors.joining(", "));
        return all.isEmpty() ? "none" : all;
    }

    private static int info(CommandSourceStack source) {
        VaultServiceRegistry reg = VaultServiceRegistry.getInstance();
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.header"), false);
        String economy = reg.getEconomy().map(VaultEconomy::getName).orElse("§cnone");
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.economy_line", economy,
            list(reg.getEconomyProviders(), VaultEconomy::getName)), false);
        String permission = reg.getPermission().map(p -> p.getName()).orElse("§cnone");
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.permission_line", permission,
            list(reg.getPermissionProviders(), p -> p.getName())), false);
        String chat = reg.getChat().map(c -> c.getName()).orElse("§cnone");
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.chat_line", chat,
            list(reg.getChatProviders(), c -> c.getName())), false);
        return 1;
    }

    private static int convert(CommandSourceStack source, String fromName, String toName) {
        List<Registration<VaultEconomy>> providers = VaultServiceRegistry.getInstance().getEconomyProviders();
        if (providers.size() < 2) {
            source.sendFailure(MessageUtil.component("commands.neoessentials.vault.convert_need_two"));
            return 0;
        }
        String names = providers.stream().map(r -> key(r.provider)).collect(Collectors.joining(", "));
        Optional<VaultEconomy> from = providers.stream().map(r -> r.provider).filter(p -> key(p).equalsIgnoreCase(fromName)).findFirst();
        Optional<VaultEconomy> to = providers.stream().map(r -> r.provider).filter(p -> key(p).equalsIgnoreCase(toName)).findFirst();
        if (from.isEmpty() || to.isEmpty()) {
            source.sendFailure(MessageUtil.component("commands.neoessentials.vault.convert_economy_not_found", from.isEmpty() ? fromName : toName, names));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.convert_progress", from.get().getName(), to.get().getName()), false);
        int moved = 0, lost = 0;
        try {
            for (ServerPlayer player : source.getServer().getPlayerList().getPlayers()) {
                Moved result = move(from.get(), to.get(), player.getUUID(), Economy::adminNotice);
                if (result == Moved.MOVED) moved++;
                if (result == Moved.LOST) lost++;
            }
        } catch (RuntimeException e) {
            source.sendFailure(MessageUtil.component("commands.neoessentials.vault.convert_failed", String.valueOf(e.getMessage())));
            return 0;
        }
        int done = moved;
        source.sendSuccess(() -> MessageUtil.component("commands.neoessentials.vault.convert_complete", done), false);
        if (lost > 0) {
            int owed = lost;
            source.sendFailure(MessageUtil.error("commands.neoessentials.vault.convert_lost", owed));
        }
        return 1;
    }
}
