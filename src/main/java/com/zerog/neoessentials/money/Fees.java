package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.util.OptionalLong;
import java.util.UUID;

/**
 * Prices that features charge for a command, such as {@code /kit}, set in config as a whole or
 * decimal amount of the main currency. Charged exactly, rounded half up to the currency's
 * decimals. Free while the economy is off, as before the bank.
 */
public final class Fees {
    private static final Logger LOGGER = LoggerFactory.getLogger(Fees.class);

    public enum Outcome {
        /** Nothing to pay: no price, or the economy is off. */
        FREE,
        PAID,
        NOT_ENOUGH_MONEY,
        /**
         * Refused for another reason, not confirmed by the database, or a price in config that is
         * not a usable amount. Nothing should be handed over.
         */
        FAILED
    }

    /**
     * What charging a fee did.
     *
     * @param transaction the payment, for {@link #refund}; null unless {@link Outcome#PAID}
     * @param price       the price for messages, such as {@code $2.50}
     */
    public record Charge(Outcome outcome, Transaction transaction, String price) {
        public boolean paid() { return outcome == Outcome.PAID; }
    }

    private Fees() {}

    /** @param price from config; zero or less is free */
    public static Charge charge(UUID player, double price, String reason, String note) {
        Economy economy = Economy.get();
        if (economy == null) return new Charge(Outcome.FREE, null, plain(price));
        OptionalLong units = units(price, economy.currency());
        if (units.isEmpty()) {
            LOGGER.error("The price {} of {} in config is not a usable amount; nothing is charged or handed over", price, reason);
            return new Charge(Outcome.FAILED, null, plain(price));
        }
        String shown = economy.format(units.getAsLong());
        if (units.getAsLong() == 0) return new Charge(Outcome.FREE, null, shown);
        PaymentResult result = economy.charge(player, units.getAsLong(), reason, player.toString(), note);
        if (result instanceof PaymentResult.Completed done) return new Charge(Outcome.PAID, done.transaction(), shown);
        if (result instanceof PaymentResult.Rejected r && r.why() == PaymentResult.Reason.INSUFFICIENT_FUNDS) {
            return new Charge(Outcome.NOT_ENOUGH_MONEY, null, shown);
        }
        LOGGER.warn("Could not charge {} for {}: {}", player, reason, result);
        return new Charge(Outcome.FAILED, null, shown);
    }

    /**
     * A config price in units of the currency, rounded half up. Empty if it is not a number,
     * infinite or too large. Zero (free) for zero, below zero, or a price that rounds to nothing.
     */
    static OptionalLong units(double price, Currency currency) {
        if (Double.isNaN(price) || Double.isInfinite(price)) return OptionalLong.empty();
        if (price <= 0) return OptionalLong.of(0);
        return Amounts.fromApi(price, currency);
    }

    /**
     * Gives a paid fee back when the paid-for thing could not be handed over. It undoes the charge
     * exactly and other mods can't cancel it (see {@link Economy#refund}). One the bank refuses is
     * written to the admin notices as money owed. Does nothing unless the charge was paid.
     */
    public static void refund(UUID player, Charge charge, String reason, String note) {
        if (!charge.paid()) return;
        Economy economy = Economy.get();
        PaymentResult result = economy == null ? null : economy.refund(charge.transaction(), reason, "server", note);
        if (result != null && result.ok()) return;
        String why = result == null ? "the economy is off" : String.valueOf(result);
        LOGGER.error("Could not refund {} to {} for {}: {}", charge.price(), player, reason, why);
        Economy.adminNotice("Refund of " + charge.price() + " (transaction #" + charge.transaction().seq() + ") owed to " + player
            + " for " + reason + " failed (" + why + "); pay it back by hand. " + note);
    }

    private static String plain(double price) {
        return Economy.symbol() + (Double.isFinite(price) ? BigDecimal.valueOf(price).stripTrailingZeros().toPlainString() : String.valueOf(price));
    }
}
