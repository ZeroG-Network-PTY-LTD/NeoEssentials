package com.example.neoessentialsexample;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.zerog.neoessentials.vault.api.VaultEconomy;
import com.zerog.neoessentials.vault.api.VaultEconomy.EconomyResponse;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;

import java.util.Optional;
import java.util.UUID;

/**
 * {@code /examplevault <player> <amount>} (op level 2): pays through the Vault bridge from a
 * thread of this mod, not the server thread. It deposits the amount and then withdraws half of
 * it again. Each Vault call waits while NeoEssentials runs the payment on the server thread (up
 * to 10 seconds), which is why it must never be made from the server thread's own waiting work.
 * The results go back to the sender on the server thread.
 */
final class ExampleVaultCommand {
    static final String THREAD_NAME = "example-vault-thread";

    private ExampleVaultCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("examplevault")
            .requires(source -> source.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.GAMEMASTERS)))
            .then(Commands.argument("player", EntityArgument.player())
                .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0))
                    .executes(ExampleVaultCommand::run))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer player = EntityArgument.getPlayer(ctx, "player");
        UUID playerId = player.getUUID();
        String name = player.getGameProfile().name();
        double amount = DoubleArgumentType.getDouble(ctx, "amount");
        double half = amount / 2;
        MinecraftServer server = source.getServer();

        // A plain Java thread, the way a mod with its own worker or web server would call Vault.
        Thread worker = new Thread(() -> {
            String thread = Thread.currentThread().getName();
            Optional<VaultEconomy> found = VaultServiceRegistry.getInstance().getEconomy();
            if (found.isEmpty()) {
                ExampleAddon.LOGGER.warn("[example] no Vault economy is registered (thread {})", thread);
                server.execute(() -> source.sendFailure(Component.literal("No Vault economy is registered.")));
                return;
            }
            VaultEconomy economy = found.get();

            // Each call waits here while NeoEssentials runs it on the server thread.
            EconomyResponse deposit = economy.depositPlayer(playerId, amount);
            String depositLine = "vault deposit " + economy.format(amount) + " to " + name + " on thread " + thread + ": " + describe(economy, deposit);
            ExampleAddon.LOGGER.info("[example] {}", depositLine);

            EconomyResponse withdraw = economy.withdrawPlayer(playerId, half);
            String withdrawLine = "vault withdraw " + economy.format(half) + " from " + name + " on thread " + thread + ": " + describe(economy, withdraw);
            ExampleAddon.LOGGER.info("[example] {}", withdrawLine);

            // Back to the server thread to talk to the sender.
            server.execute(() -> {
                send(source, depositLine, deposit.transactionSuccess());
                send(source, withdrawLine, withdraw.transactionSuccess());
            });
        }, THREAD_NAME);
        worker.setDaemon(true);
        worker.start();

        source.sendSuccess(() -> Component.literal("Paying " + name + " through Vault on " + THREAD_NAME + "..."), false);
        return 1;
    }

    private static String describe(VaultEconomy economy, EconomyResponse response) {
        String text = response.type + ", balance " + economy.format(response.balance);
        return response.errorMessage.isEmpty() ? text : text + " (" + response.errorMessage + ")";
    }

    private static void send(CommandSourceStack source, String line, boolean ok) {
        if (ok) source.sendSuccess(() -> Component.literal(line), true);
        else source.sendFailure(Component.literal(line));
    }
}
