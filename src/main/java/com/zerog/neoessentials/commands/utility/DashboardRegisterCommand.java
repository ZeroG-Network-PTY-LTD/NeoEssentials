package com.zerog.neoessentials.commands.utility;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;

/**
 * {@code /dashboardregister} is gone: dashboard accounts are made automatically the first time a
 * player logs in with {@code /dashboard}. The command stays for one version as a stub that only
 * points players at {@code /dashboard}, so old habits and old docs do not hit "unknown command".
 * Remove it in the next version.
 */
public class DashboardRegisterCommand {

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.getInstance().isCommandEnabled("dashboardregister")) {
            return;
        }
        // Any old subcommand (start, complete <name>, discord, status ...) gets the same answer.
        LiteralArgumentBuilder<CommandSourceStack> root = Commands.literal("dashboardregister")
            .executes(context -> {
                context.getSource().sendSuccess(
                    () -> MessageUtil.component("commands.neoessentials.dashboard.login.register_stub"), false);
                return 1;
            })
            .then(Commands.argument("args", StringArgumentType.greedyString())
                .suggests((context, builder) -> builder.buildFuture())
                .executes(context -> {
                    context.getSource().sendSuccess(
                        () -> MessageUtil.component("commands.neoessentials.dashboard.login.register_stub"), false);
                    return 1;
                }));
        dispatcher.register(root);
    }
}
