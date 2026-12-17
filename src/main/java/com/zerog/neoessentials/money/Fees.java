package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.PaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Prices that features charge for a command, such as {@code /kit}, set in config as a whole or
 * decimal amount of the main currency. Free while the economy is off, as before the bank.
 */
public final class Fees {
    private static final Logger LOGGER = LoggerFactory.getLogger(Fees.class);

    public enum Outcome {
        /** Nothing to pay: no price, or the economy is off. */
        FREE,
        PAID,
        NOT_ENOUGH_MONEY,
        /** Refused for another reason, or not confirmed by the database. Nothing should be handed over. */
        FAILED
    }

    private Fees() {}

    public static Outcome charge(UUID player, double price, String reason, String note) {
        Economy economy = Economy.get();
        if (economy == null || price <= 0) return Outcome.FREE;
        long units = economy.currency().toUnitsRounded(BigDecimal.valueOf(price));
        if (units <= 0) return Outcome.FREE;
        PaymentResult result = economy.charge(player, units, reason, player.toString(), note);
        if (result.ok()) return Outcome.PAID;
        if (result instanceof PaymentResult.Rejected r && r.why() == PaymentResult.Reason.INSUFFICIENT_FUNDS) return Outcome.NOT_ENOUGH_MONEY;
        LOGGER.warn("Could not charge {} for {}: {}", player, reason, result);
        return Outcome.FAILED;
    }

    /** Gives a paid price back, as its own payment, when the paid-for thing could not be handed over. */
    public static void refund(UUID player, double price, String reason, String note) {
        Economy economy = Economy.get();
        if (economy == null) {
            LOGGER.error("Could not refund {} to {} for {}: the economy is off", price, player, reason);
            return;
        }
        long units = economy.currency().toUnitsRounded(BigDecimal.valueOf(price));
        PaymentResult result = economy.payOut(player, units, reason, player.toString(), note);
        if (!result.ok()) LOGGER.error("Could not refund {} to {} for {}: {}", economy.format(units), player, reason, result);
    }
}
