package com.zerog.neoessentials.money.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.DoubleArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.zerog.neoessentials.api.permissions.PermissionAPI;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.BankSettings;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.chat.IgnoreManager;
import com.zerog.neoessentials.economy.events.EconomyTransactionEvent;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.util.MessageUtil;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import net.minecraft.network.chat.MutableComponent;
import net.minecraft.server.level.ServerPlayer;
import net.neoforged.neoforge.common.NeoForge;

import java.time.Clock;
import java.time.Duration;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * {@code /pay} ({@code /p}), {@code /pay confirm}, {@code /pay cancel} and {@code /paytoggle}. {@code /pt} belongs to {@code /powertool}: both
 * used to claim it, which left it running the powertool with the paytoggle permission check.
 */
@SuppressWarnings("deprecation") // EconomyTransactionEvent still fires for old listeners
final class PayCommands {
    /** For players who get asked before paying: {@code /payconfirmtoggle}, or bank.json's {@code pay.confirm}. */
    private static final PayConfirmations CONFIRMATIONS = new PayConfirmations(Clock.systemUTC());

    private PayCommands() {}

    static void registerPay(CommandDispatcher<CommandSourceStack> dispatcher) {
        for (String name : new String[]{"pay", "p"}) {
            dispatcher.register(Commands.literal(name)
                .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 2)
                    || (src.getPlayer() != null && PermissionAPI.hasPermission(src.getPlayer().getUUID(), "neoessentials.economy.pay")))
                // A player really called "confirm" or "cancel" can still be paid: with an amount it is a /pay.
                .then(Commands.literal("confirm")
                    .executes(ctx -> confirm(ctx.getSource()))
                    .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                        .executes(ctx -> pay(ctx.getSource(), "confirm", DoubleArgumentType.getDouble(ctx, "amount")))))
                .then(Commands.literal("cancel")
                    .executes(ctx -> cancel(ctx.getSource()))
                    .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                        .executes(ctx -> pay(ctx.getSource(), "cancel", DoubleArgumentType.getDouble(ctx, "amount")))))
                .then(Commands.argument("player", StringArgumentType.word())
                    .suggests(Talk.ONLINE_PLAYERS)
                    .then(Commands.argument("amount", DoubleArgumentType.doubleArg(0.01))
                        .executes(ctx -> pay(ctx.getSource(), StringArgumentType.getString(ctx, "player"),
                            DoubleArgumentType.getDouble(ctx, "amount"))))));
        }
    }

    static void registerPayToggle(CommandDispatcher<CommandSourceStack> dispatcher) {
        // The default groups and the permission list have pay.toggle; the command list has paytoggle. Either works.
        dispatcher.register(Commands.literal("paytoggle")
            .requires(src -> com.zerog.neoessentials.util.PermissionLevelCompat.hasPermission(src, 2) || (src.getPlayer() != null
                && (PermissionAPI.hasPermission(src.getPlayer().getUUID(), "neoessentials.economy.pay.toggle")
                    || PermissionAPI.hasPermission(src.getPlayer().getUUID(), "neoessentials.economy.paytoggle"))))
            .executes(ctx -> toggle(ctx.getSource())));
    }

    private static int pay(CommandSourceStack source, String typed, double typedAmount) {
        ServerPlayer sender = source.getPlayer();
        if (sender == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
            return 0;
        }
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        OptionalLong amount = Amounts.positive(typedAmount, economy.currency());
        if (amount.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.bad_amount", economy.currency().decimals()));
            return 0;
        }
        return pay(source, sender, economy, typed, amount.getAsLong(), null);
    }

    /**
     * Pays, after every check. {@code confirmedTo} is the player from the question the sender just
     * confirmed ({@code /pay confirm}), null for a typed {@code /pay}. All checks run again either
     * way: the balance, the limit or the recipient's paytoggle may have changed since the question.
     */
    private static int pay(CommandSourceStack source, ServerPlayer sender, Economy economy, String typed, long units, UUID confirmedTo) {
        ServerPlayer onlineRecipient = source.getServer().getPlayerList().getPlayerByName(typed);
        if (onlineRecipient == null && !PermissionAPI.hasPermission(sender.getUUID(), "neoessentials.economy.pay.offline")) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.offline_not_allowed"));
            return 0;
        }
        var target = Talk.target(source, typed, "commands.neoessentials.pay.player_not_found");
        if (target.isEmpty()) return 0;
        var recipient = target.get();
        if (recipient.uuid().equals(sender.getUUID())) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.cannot_pay_self"));
            return 0;
        }
        // Being ignored looks the same as refusing payments, as in Essentials.
        if (!economy.payToggles().accepts(recipient.uuid())
                || (recipient.online() != null && IgnoreManager.isIgnoring(recipient.online(), sender))) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.toggled_off"));
            return 0;
        }
        long limit = economy.payLimit(sender.getUUID());
        if (units > limit && !PermissionAPI.hasPermission(sender.getUUID(), "neoessentials.economy.pay.bypass.limit")) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.exceeds_limit", Talk.money(economy, limit), Talk.NO_SYMBOL));
            return 0;
        }
        long fee = Amounts.percent(units, economy.taxPercent(sender.getUUID()));
        long net = units - fee;
        if (net <= 0) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.economy.bad_amount", economy.currency().decimals()));
            return 0;
        }
        if (confirmedTo != null && !confirmedTo.equals(recipient.uuid())) {
            // The name now belongs to someone else (a name change in between): never pay them unasked.
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.confirm_nothing"));
            return 0;
        }
        BankSettings.PayConfirm confirm = economy.settings().pay().confirm();
        boolean ask = confirmedTo == null && economy.payToggles().confirms(sender.getUUID()) && reaches(economy, units, confirm);
        if (!CONFIRMATIONS.mayPay(ask, sender.getUUID(), recipient.uuid(), typed, units, Duration.ofSeconds(confirm.seconds()))) {
            String asked = Talk.money(economy, units), feeText = Talk.money(economy, fee), netText = Talk.money(economy, net);
            int seconds = confirm.seconds();
            source.sendSuccess(() -> question(asked, recipient.name(), feeText, netText, seconds), false);
            return 0;
        }

        Payment payment = Payment.of("pay", sender.getUUID().toString())
            .move(AccountId.player(sender.getUUID()), AccountId.player(recipient.uuid()), economy.currency(), net);
        if (fee > 0) payment.move(AccountId.player(sender.getUUID()), AccountId.TAX, economy.currency(), fee);
        if (fee > 0) payment.note("Tax " + economy.format(fee));
        PaymentResult result = economy.pay(payment);
        if (!result.ok()) {
            Talk.notDone(source, economy, result, "commands.neoessentials.pay.insufficient_funds");
            return 0;
        }

        String symbol = Talk.NO_SYMBOL;
        String gross = Talk.money(economy, units), feeText = Talk.money(economy, fee), netText = Talk.money(economy, net);
        source.sendSuccess(() -> MessageUtil.success("commands.neoessentials.pay.success_fee", gross, recipient.name(), feeText, netText, symbol), false);
        ServerPlayer receiving = source.getServer().getPlayerList().getPlayer(recipient.uuid());
        if (receiving != null) {
            receiving.sendSystemMessage(MessageUtil.info("commands.neoessentials.pay.received_fee", netText, sender.getGameProfile().name(), feeText, symbol));
        }
        // After the fact: a listener that throws is logged, the payment stands.
        ApiEvents.after(NeoForge.EVENT_BUS, new EconomyTransactionEvent(EconomyTransactionEvent.Type.PAY, sender.getUUID(), recipient.uuid(),
            economy.amount(net), MessageUtil.localize("commands.neoessentials.transaction.pay_description", feeText)));
        return 1;
    }

    /** Whether the payment is big enough to ask about. A {@code fromAmount} too big for the currency never asks. */
    private static boolean reaches(Economy economy, long units, BankSettings.PayConfirm confirm) {
        try {
            return units >= economy.currency().toUnitsRounded(confirm.fromAmount());
        } catch (ArithmeticException tooBig) {
            return false;
        }
    }

    /** The question with its two buttons. Repeating the same /pay also confirms, as before. */
    private static Component question(String amount, String to, String fee, String net, int seconds) {
        MutableComponent line = MessageUtil.info("commands.neoessentials.pay.confirm", amount, to, fee, net, seconds).copy();
        return line.append(" ")
            .append(button("commands.neoessentials.pay.confirm_button", "/pay confirm", ChatFormatting.GREEN))
            .append(" ")
            .append(button("commands.neoessentials.pay.cancel_button", "/pay cancel", ChatFormatting.RED));
    }

    private static Component button(String key, String command, ChatFormatting colour) {
        return Component.literal("[" + MessageUtil.localize(key) + "]").withStyle(style -> style.withColor(colour).withBold(true)
            .withClickEvent(new ClickEvent.RunCommand(command))
            .withHoverEvent(new HoverEvent.ShowText(Component.literal(command))));
    }

    private static int confirm(CommandSourceStack source) {
        ServerPlayer sender = source.getPlayer();
        if (sender == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
            return 0;
        }
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        var asked = CONFIRMATIONS.take(sender.getUUID());
        if (asked.isEmpty()) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.confirm_nothing"));
            return 0;
        }
        return pay(source, sender, economy, asked.get().name(), asked.get().units(), asked.get().to());
    }

    private static int cancel(CommandSourceStack source) {
        ServerPlayer sender = source.getPlayer();
        if (sender == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
            return 0;
        }
        if (!CONFIRMATIONS.cancel(sender.getUUID())) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.pay.confirm_nothing"));
            return 0;
        }
        source.sendSuccess(() -> MessageUtil.info("commands.neoessentials.pay.cancelled"), false);
        return 1;
    }

    private static int toggle(CommandSourceStack source) {
        ServerPlayer player = source.getPlayer();
        if (player == null) {
            source.sendFailure(MessageUtil.error("commands.neoessentials.general.player_only"));
            return 0;
        }
        Economy economy = Talk.economy(source);
        if (economy == null) return 0;
        boolean accept = !economy.payToggles().accepts(player.getUUID());
        economy.payToggles().set(player.getUUID(), accept);
        source.sendSuccess(() -> accept ? MessageUtil.success("commands.neoessentials.paytoggle.enabled")
            : MessageUtil.info("commands.neoessentials.paytoggle.disabled"), false);
        return 1;
    }
}
