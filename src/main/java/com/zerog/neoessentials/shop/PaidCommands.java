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
        MinecraftServer server = buyer.getServer();
        if (server == null) return "commands.neoessentials.shop.cmd_unavailable";
        CommandSourceStack source = source(server, buyer, runAsPlayer);
        for (String command : commands) {
            String filled = fill(command, buyer);
            if (!runnable(server, source, filled)) {
                LOGGER.warn("Shop sale '{}' refused for {}: '{}' can't run as {}", label, buyer.getGameProfile().getName(), filled,
                    runAsPlayer ? "the player" : "the console");
                return "commands.neoessentials.shop.cmd_unavailable";
            }
        }
        return null;
    }

    /** Runs the commands after the buyer has paid. A command that fails is logged; the sale stands. */
    static void run(ServerPlayer buyer, List<String> commands, boolean runAsPlayer, String label) {
        MinecraftServer server = buyer.getServer();
        if (server == null) return;
        CommandSourceStack source = source(server, buyer, runAsPlayer);
        for (String command : commands) {
            String filled = fill(command, buyer);
            try {
                server.getCommands().performPrefixedCommand(source, filled);
            } catch (RuntimeException e) {
                LOGGER.error("Command '{}' of shop sale '{}' failed for {}", filled, label, buyer.getGameProfile().getName(), e);
            }
        }
    }

    /** Fills in {@code {player}} and {@code {uuid}} and drops a leading slash, as kits and crates do. */
    static String fill(String command, ServerPlayer player) {
        String c = command.startsWith("/") ? command.substring(1) : command;
        return c.replace("{player}", player.getGameProfile().getName()).replace("{uuid}", player.getUUID().toString());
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
