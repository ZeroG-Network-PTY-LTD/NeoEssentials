package com.example.neoessentialsexample;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.CurrencyInfo;
import com.zerog.neoessentials.api.economy.EconomyApi;
import com.zerog.neoessentials.api.economy.NeoEssentialsEconomy;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.PaymentResult;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.permissions.Permission;
import net.minecraft.server.permissions.PermissionLevel;
import net.minecraft.commands.arguments.EntityArgument;
import net.minecraft.network.chat.Component;
import net.minecraft.server.level.ServerPlayer;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;

/**
 * {@code /examplepay <payer> <payee> <amount> [note]}: charges the payer the amount plus a 5% fee,
 * pays the amount to the payee and the fee to the server account. One payment with two moves, so
 * either both happen or neither does. A note containing {@code blocked-by-example} is refused by
 * {@link PaymentListeners#blockMarkedPayments}.
 */
final class ExamplePayCommand {
    /** Namespaced with this mod's id; the bank records file it under reasons/mod-neoessentials_example/. */
    private static final PaymentReason REASON = PaymentReason.of(ExampleAddon.MOD_ID, "command.transfer");
    private static final BigDecimal FEE_RATE = new BigDecimal("0.05");

    private ExamplePayCommand() {}

    static void register(CommandDispatcher<CommandSourceStack> dispatcher) {
        dispatcher.register(Commands.literal("examplepay")
            .requires(source -> source.permissions().hasPermission(new Permission.HasCommandLevel(PermissionLevel.GAMEMASTERS)))
            .then(Commands.argument("payer", EntityArgument.player())
                .then(Commands.argument("payee", EntityArgument.player())
                    .then(Commands.argument("amount", StringArgumentType.word())
                        .executes(ctx -> run(ctx, ""))
                        .then(Commands.argument("note", StringArgumentType.greedyString())
                            .executes(ctx -> run(ctx, StringArgumentType.getString(ctx, "note"))))))));
    }

    private static int run(CommandContext<CommandSourceStack> ctx, String note) throws CommandSyntaxException {
        CommandSourceStack source = ctx.getSource();
        ServerPlayer payer = EntityArgument.getPlayer(ctx, "payer");
        ServerPlayer payee = EntityArgument.getPlayer(ctx, "payee");
        EconomyApi economy = NeoEssentialsEconomy.api();
        Optional<CurrencyInfo> currency = economy.mainCurrency();
        if (currency.isEmpty()) {
            source.sendFailure(Component.literal("No economy: " + economy.unavailableReason()));
            return 0;
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(StringArgumentType.getString(ctx, "amount"));
        } catch (NumberFormatException e) {
            source.sendFailure(Component.literal("Not an amount: " + StringArgumentType.getString(ctx, "amount")));
            return 0;
        }
        // The bank never rounds; the fee is rounded down here to what the currency can hold.
        BigDecimal fee = amount.multiply(FEE_RATE).setScale(currency.get().decimals(), RoundingMode.DOWN);

        PaymentRequest request;
        try {
            PaymentRequest.Builder builder = PaymentRequest.builder(REASON)
                .move(AccountRef.player(payer.getUUID()), AccountRef.player(payee.getUUID()), amount)
                .note(note);
            if (fee.signum() > 0) builder.move(AccountRef.player(payer.getUUID()), AccountRef.server(), fee);
            if (source.getPlayer() != null) builder.causedBy(source.getPlayer().getUUID());
            request = builder.build();
        } catch (IllegalArgumentException e) {
            source.sendFailure(Component.literal(e.getMessage()));
            return 0;
        }

        PaymentResult result = economy.payNow(request);
        if (result instanceof PaymentResult.Completed done) {
            source.sendSuccess(() -> Component.literal("Paid " + economy.format(amount) + " from " + payer.getGameProfile().name()
                + " to " + payee.getGameProfile().name() + " (fee " + economy.format(fee) + "), transaction #" + done.transaction()), true);
            return 1;
        }
        if (result instanceof PaymentResult.Refused refused) {
            source.sendFailure(Component.literal("Refused (" + refused.refusal() + "): " + refused.message()));
            return 0;
        }
        // Unconfirmed: the bank settles it; a TransactionCommittedEvent follows if it was saved.
        source.sendFailure(Component.literal("Not confirmed yet; check the records."));
        return 0;
    }
}
