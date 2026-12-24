package com.zerog.neoessentials.shop;

import com.mojang.brigadier.ParseResults;
import com.mojang.brigadier.context.ContextChain;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.List;

/**
 * The commands a {@code [Command]} sign or an NPC command listing runs when bought, from the
 * console or as the buyer. Every command is parsed for the source it will run as before any money
 * is taken, so a typo or a command the buyer may not use refuses the sale instead of charging for nothing.
 *
 * <p>A console command that needs a player, such as a plain {@code rtp} or {@code spawn}, fails from
 * the console. It is then run once more for the buyer with the console's rights, as
 * {@code execute as <buyer> at <buyer> run ...} would. {@link #run} says how many commands worked, so
 * a sale where none did can be paid back.
 */
final class PaidCommands {
    private static final Logger LOGGER = LoggerFactory.getLogger(PaidCommands.class);

    private PaidCommands() {}

    /** Why the buyer can't buy this, as a translation key, or null when they can. */
    static String refusal(ServerPlayer buyer, List<String> commands, boolean runAsPlayer, String permission, String label) {
        if (commands == null || commands.isEmpty()) return "commands.neoessentials.shop.cmd_not_configured";
        if (permission != null && !permission.isBlank() && !PermissionAPI.hasPermission(buyer.getUUID(), permission)) {
            return "commands.neoessentials.shop.cmd_no_permission";
        }
        MinecraftServer server = buyer.level().getServer();
        if (server == null) return "commands.neoessentials.shop.cmd_unavailable";
        CommandSourceStack source = source(server, buyer, runAsPlayer);
        for (String command : commands) {
            String filled = fill(command, buyer);
            if (!runnable(server, source, filled) && (runAsPlayer || !runnable(server, forBuyer(server, buyer), filled))) {
                LOGGER.warn("Shop sale '{}' refused for {}: '{}' can't run as {}", label, buyer.getGameProfile().name(), filled,
                    runAsPlayer ? "the player" : "the console");
                return "commands.neoessentials.shop.cmd_unavailable";
            }
        }
        return null;
    }

    /**
     * Runs the commands after the buyer has paid. A command that fails is logged.
     *
     * @return how many of the commands worked (ran without an error and reported a result above 0)
     */
    static int run(ServerPlayer buyer, List<String> commands, boolean runAsPlayer, String label) {
        MinecraftServer server = buyer.level().getServer();
        if (server == null) return 0;
        int worked = 0;
        for (String command : commands) {
            String filled = fill(command, buyer);
            Watcher watcher = new Watcher(server);
            boolean ok = perform(server, runAsPlayer ? buyer.createCommandSourceStack() : console(server, watcher), filled, label, buyer);
            if (!ok && !runAsPlayer && watcher.failed) {
                // It failed with an error, most likely a command that needs a player: run it for the
                // buyer, still with the console's rights. A command that worked but reported 0 shows
                // no error and is not run twice.
                ok = perform(server, forBuyer(server, buyer), filled, label, buyer);
                if (ok) LOGGER.debug("Shop sale '{}': '{}' needed a player, ran it for {}", label, filled, buyer.getGameProfile().name());
            }
            if (ok) worked++;
            else LOGGER.warn("Command '{}' of shop sale '{}' did not work for {}", filled, label, buyer.getGameProfile().name());
        }
        return worked;
    }

    private static boolean perform(MinecraftServer server, CommandSourceStack source, String command, String label, ServerPlayer buyer) {
        boolean[] ok = {false};
        try {
            server.getCommands().performPrefixedCommand(source.withCallback((success, result) -> {
                if (success && result > 0) ok[0] = true;
            }), command);
        } catch (RuntimeException e) {
            LOGGER.error("Command '{}' of shop sale '{}' failed for {}", command, label, buyer.getGameProfile().name(), e);
            return false;
        }
        return ok[0];
    }

    /** Passes console output on, and notes whether an error (red) message was among it. */
    private static final class Watcher implements net.minecraft.commands.CommandSource {
        private final MinecraftServer server;
        boolean failed;

        Watcher(MinecraftServer server) { this.server = server; }

        @Override public void sendSystemMessage(net.minecraft.network.chat.Component message) {
            if (message.getStyle().getColor() != null
                && message.getStyle().getColor().equals(net.minecraft.network.chat.TextColor.fromLegacyFormat(net.minecraft.ChatFormatting.RED))) {
                failed = true;
            }
            server.sendSystemMessage(message);
        }
        @Override public boolean acceptsSuccess() { return true; }
        @Override public boolean acceptsFailure() { return true; }
        @Override public boolean shouldInformAdmins() { return true; }
    }

    /** The console, with its output watched for errors. */
    private static CommandSourceStack console(MinecraftServer server, Watcher watcher) {
        return server.createCommandSourceStack().withSource(watcher);
    }

    /** The console's rights, but as and at the buyer. */
    private static CommandSourceStack forBuyer(MinecraftServer server, ServerPlayer buyer) {
        return server.createCommandSourceStack().withEntity(buyer).withPosition(buyer.position())
            .withRotation(buyer.getRotationVector()).withLevel(com.zerog.neoessentials.util.LevelCompat.of(buyer));
    }

    /** Fills in {@code {player}} and {@code {uuid}} and drops a leading slash, as kits and crates do. */
    static String fill(String command, ServerPlayer player) {
        String c = command.startsWith("/") ? command.substring(1) : command;
        return c.replace("{player}", player.getGameProfile().name()).replace("{uuid}", player.getUUID().toString());
    }

    private static CommandSourceStack source(MinecraftServer server, ServerPlayer buyer, boolean runAsPlayer) {
        return runAsPlayer ? buyer.createCommandSourceStack() : server.createCommandSourceStack();
    }

    /** Vanilla's own check in {@code Commands.performCommand}. */
    private static boolean runnable(MinecraftServer server, CommandSourceStack source, String command) {
        ParseResults<CommandSourceStack> parse = server.getCommands().getDispatcher().parse(command, source);
        if (Commands.getParseException(parse) != null) return false;
        return ContextChain.tryFlatten(parse.getContext().build(command)).isPresent();
    }
}
