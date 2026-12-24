package com.zerog.neoessentials.kits.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import com.mojang.brigadier.suggestion.Suggestions;
import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import com.zerog.neoessentials.kits.Kit;
import com.zerog.neoessentials.kits.KitManager;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.money.Fees;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.server.level.ServerPlayer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Set;
import java.util.concurrent.CompletableFuture;
import com.zerog.neoessentials.logging.LogCategory;
import com.zerog.neoessentials.logging.NeoLog;

/**
 * Handles the /delkit command for deleting kits.
 */
public class DelKitCommand {
    private static final Logger LOGGER = LoggerFactory.getLogger(DelKitCommand.class);
    
    private static final SuggestionProvider<CommandSourceStack> SUGGEST_KITS = 
        (context, builder) -> suggestKits(context, builder);
    
    public static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        // Check if kit module is enabled
        if (!com.zerog.neoessentials.config.ConfigManager.isKitSystemEnabled()) {
            return; // Don't register kit commands if module is disabled
        }
        
        if (!com.zerog.neoessentials.config.ConfigManager.getInstance().isCommandEnabled("delkit")) {
            return;
        }

        registerDelKitCommand(dispatcher, "delkit");
        registerDelKitCommand(dispatcher, "deletekit");
        registerDelKitCommand(dispatcher, "removekit");
        registerDelKitCommand(dispatcher, "rkit");
    }
    
    private static void registerDelKitCommand(CommandDispatcher<CommandSourceStack> dispatcher, String commandName) {
        dispatcher.register(Commands.literal(commandName)
            .requires(source -> {
                if (source.getEntity() instanceof ServerPlayer player) {
                    return PermissionAPI.hasPermission(player.getUUID(), "neoessentials.kits.delete");
                }
                return com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(source, 4); // Console/OP fallback
            })
            .then(Commands.argument("kitname", StringArgumentType.word())
                .suggests(SUGGEST_KITS)
                .executes(DelKitCommand::deleteKit)
                .then(Commands.literal("confirm")
                    .executes(DelKitCommand::confirmDeleteKit)
                )
            )
        );
    }
    
    private static CompletableFuture<Suggestions> suggestKits(CommandContext<CommandSourceStack> context, 
                                                            SuggestionsBuilder builder) {
        try {
            KitManager kitManager = KitManager.getInstance();
            Set<String> kitNames = kitManager.getAllKitNames();
            return SharedSuggestionProvider.suggest(kitNames, builder);
        } catch (Exception e) {
            LOGGER.warn("Error suggesting kits for delkit command: {}", e.getMessage());
            return builder.buildFuture();
        }
    }
    
    private static int deleteKit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String kitName = StringArgumentType.getString(context, "kitname");
        
        try {
            KitManager kitManager = KitManager.getInstance();
            Kit kit = kitManager.getKit(kitName);
            
            if (kit == null) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.not_found", kitName));
                return 0;
            }
            
            // Show kit info and ask for confirmation
            source.sendSuccess(() -> MessageUtil.warning("commands.neoessentials.delkit.confirm_prompt", 
                kitName, kit.getDisplayName(), kit.getItems().size()), false);
            source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.delkit.confirm_instructions", 
                kitName), false);
            
            return 1;
            
        } catch (Exception e) {
            LOGGER.error("Error processing delkit command for kit '{}': {}", kitName, e.getMessage(), e);
            source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.error"));
            return 0;
        }
    }
    
    private static int confirmDeleteKit(CommandContext<CommandSourceStack> context) {
        CommandSourceStack source = context.getSource();
        String kitName = StringArgumentType.getString(context, "kitname");
        
        ServerPlayer payer = source.getEntity() instanceof ServerPlayer player ? player : null;
        Fees.Charge paid = null;
        try {
            KitManager kitManager = KitManager.getInstance();
            Kit kit = kitManager.getKit(kitName);
            
            if (kit == null) {
                source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.not_found", kitName));
                return 0;
            }

            // The delkit cost, exactly, once the kit is known to exist; given back below if it can't be deleted.
            if (payer != null) {
                paid = Fees.charge(payer.getUUID(), com.zerog.neoessentials.config.ConfigManager.getKitCommandCost("delkit"),
                    "kit.delkit", "/delkit " + kitName);
                if (paid.outcome() == Fees.Outcome.NOT_ENOUGH_MONEY) {
                    source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.not_enough_money", paid.price()));
                    return 0;
                }
                if (paid.outcome() == Fees.Outcome.FAILED) {
                    source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.charge_failed"));
                    return 0;
                }
            }
            
            boolean success = kitManager.deleteKit(kitName);
            
            if (success) {
                source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.delkit.deleted", 
                    kitName), false);
                
                // Log the deletion
                String playerName = "Console";
                if (source.getEntity() instanceof ServerPlayer player) {
                    playerName = player.getName().getString();
                }
                NeoLog.info(LOGGER, LogCategory.KITS, "Kit '{}' deleted by {}", kitName, playerName);
                
                return 1;
            } else {
                if (paid != null) Fees.refund(payer.getUUID(), paid, "kit.refund", "/delkit " + kitName + ": the kit could not be deleted");
                source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.failed"));
                return 0;
            }
            
        } catch (Exception e) {
            LOGGER.error("Error confirming delkit for kit '{}': {}", kitName, e.getMessage(), e);
            if (paid != null) Fees.refund(payer.getUUID(), paid, "kit.refund", "/delkit " + kitName + ": " + e.getMessage());
            source.sendFailure(MessageUtil.error("commands.neoessentials.delkit.error"));
            return 0;
        }
    }
}