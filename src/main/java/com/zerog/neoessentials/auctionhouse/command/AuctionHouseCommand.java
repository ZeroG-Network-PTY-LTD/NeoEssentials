package com.zerog.neoessentials.auctionhouse.command;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.zerog.neoessentials.auctionhouse.AuctionHouse;
import com.zerog.neoessentials.auctionhouse.gui.AuctionMenu;
import com.zerog.neoessentials.config.ConfigManager;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;

/** {@code /ah} and its alias {@code /auctionhouse}: the same subcommands, arguments and messages as before. */
public final class AuctionHouseCommand {
    private AuctionHouseCommand() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isAuctionHouseModuleEnabled()) return;
        boolean ahEnabled = ConfigManager.getInstance().isCommandEnabled("ah");
        boolean auctionhouseEnabled = ConfigManager.getInstance().isCommandEnabled("auctionhouse");
        // As before, the alias only exists alongside /ah.
        if (!ahEnabled) return;

        dispatcher.register(Commands.literal("ah")
            .executes(ctx -> menu(ctx.getSource(), AuctionMenu.View.BROWSE))
            .then(Commands.literal("sell")
                .requires(CommandSourceStack::isPlayer)
                .then(Commands.argument("price", DoubleArgumentType.doubleArg(0.01))
                    .executes(ctx -> sell(ctx.getSource(), DoubleArgumentType.getDouble(ctx, "price")))))
            .then(Commands.literal("selling")
                .requires(CommandSourceStack::isPlayer)
                .executes(ctx -> menu(ctx.getSource(), AuctionMenu.View.MINE)))
            .then(Commands.literal("expired")
                .requires(CommandSourceStack::isPlayer)
                .executes(ctx -> menu(ctx.getSource(), AuctionMenu.View.BOX)))
            .then(Commands.literal("reload")
                .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 2))
                .executes(ctx -> reload(ctx.getSource())))
            .then(Commands.literal("help")
                .executes(ctx -> {
                    ctx.getSource().sendSuccess(() -> MessageUtil.component("commands.neoessentials.ah.help"), false);
                    return Command.SINGLE_SUCCESS;
                })));
        if (auctionhouseEnabled) dispatcher.register(Commands.literal("auctionhouse").redirect(dispatcher.getRoot().getChild("ah")));
    }

    /** The player, or null after telling a console it can't do this. */
    private static ServerPlayer player(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) source.sendFailure(MessageUtil.error("commands.neoessentials.ah.players_only"));
        return player;
    }

    /** The running auction house, or null after saying why it is off. */
    private static AuctionHouse house(CommandSourceStack source) {
        AuctionHouse house = AuctionHouse.get();
        if (house == null) source.sendFailure(MessageUtil.error("commands.neoessentials.ah.off", AuctionHouse.offReason()));
        return house;
    }

    private static int menu(CommandSourceStack source, AuctionMenu.View view) {
        ServerPlayer player = player(source);
        if (player == null || house(source) == null) return 0;
        AuctionMenu.open(player, view);
        return Command.SINGLE_SUCCESS;
    }

    private static int sell(CommandSourceStack source, double price) {
        ServerPlayer player = player(source);
        AuctionHouse house = player == null ? null : house(source);
        if (house == null) return 0;
        house.sell(player, price);
        return Command.SINGLE_SUCCESS;
    }

    private static int reload(CommandSourceStack source) {
        String problem = AuctionHouse.reload(source.getServer());
        if (problem == null) {
            source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.ah.reload.success"), true);
            return Command.SINGLE_SUCCESS;
        }
        source.sendFailure(MessageUtil.error("commands.neoessentials.ah.reload.failed", problem));
        return 0;
    }
}
