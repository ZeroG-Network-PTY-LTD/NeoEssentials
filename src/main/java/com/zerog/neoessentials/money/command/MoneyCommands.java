package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.zerog.neoessentials.config.ConfigManager;
import net.minecraft.commands.CommandSourceStack;

/**
 * Registers the economy commands, each only if its toggle in the {@code commands} settings is on.
 * Nothing is registered when the economy module is switched off ({@code modules.economyEnabled}).
 * With the module on, the commands are registered even if the economy failed to start (for
 * example a broken {@code bank.json} or a failed balance import), and then say why it is off.
 */
public final class MoneyCommands {
    private MoneyCommands() {}

    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        if (!ConfigManager.isEconomyEnabled()) return;
        ConfigManager config = ConfigManager.getInstance();
        if (config.isCommandEnabled("balance")) BalanceCommands.registerBalance(dispatcher);
        if (config.isCommandEnabled("baltop")) BalanceCommands.registerBaltop(dispatcher);
        if (config.isCommandEnabled("pay")) PayCommands.registerPay(dispatcher);
        if (config.isCommandEnabled("paytoggle")) PayCommands.registerPayToggle(dispatcher);
        if (config.isCommandEnabled("eco")) EcoCommand.register(dispatcher);
        if (config.isCommandEnabled("sell")) SellCommands.registerSell(dispatcher);
        if (config.isCommandEnabled("setworth")) SellCommands.registerSetWorth(dispatcher);
        if (config.isCommandEnabled("worth")) SellCommands.registerWorth(dispatcher);
        if (config.isCommandEnabled("bank")) BankCommand.register(dispatcher);
    }
}
