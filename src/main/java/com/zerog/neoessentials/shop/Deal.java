package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

/**
 * The decisions of a trade, without game code: whether the goods are there, which payment
 * settles it, and what to tell the customer when the bank says no. The game side
 * ({@link Trades}) counts items, then asks this class, then moves goods.
 */
public final class Deal {
    private Deal() {}

    public static final String BUY = "shop.buy";
    public static final String SELL = "shop.sell";
    public static final String COMMAND = "shop.command";
    public static final String REFUND = "shop.refund";

    public enum Problem {
        /** A player shop's chest is gone or not loaded. */
        NO_CHEST,
        OUT_OF_STOCK,
        CUSTOMER_FULL,
        CUSTOMER_LACKS_ITEMS,
        CHEST_FULL
    }

    /**
     * Whether the goods side of a trade can happen. Money is the bank's to check.
     *
     * @param chestStock   matching items in a player shop's chest; empty for an admin shop, or when the chest is missing
     * @param chestRoom    how many more fit in that chest
     * @param customerHas  matching items the customer carries
     * @param customerRoom how many more fit in the customer's inventory
     */
    public static Optional<Problem> check(boolean customerBuys, boolean adminShop, int quantity, OptionalInt chestStock,
                                          int chestRoom, int customerHas, int customerRoom) {
        if (!adminShop && chestStock.isEmpty()) return Optional.of(Problem.NO_CHEST);
        if (customerBuys) {
            if (!adminShop && chestStock.getAsInt() < quantity) return Optional.of(Problem.OUT_OF_STOCK);
            if (customerRoom < quantity) return Optional.of(Problem.CUSTOMER_FULL);
        } else {
            if (customerHas < quantity) return Optional.of(Problem.CUSTOMER_LACKS_ITEMS);
            if (!adminShop && chestRoom < quantity) return Optional.of(Problem.CHEST_FULL);
        }
        return Optional.empty();
    }

    /** A price in whole units of the currency, rounded half up. @throws ArithmeticException if it is too large */
    public static long units(BigDecimal price, Currency currency) {
        return currency.toUnits(price.setScale(currency.decimals(), RoundingMode.HALF_UP));
    }

    /**
     * The one payment that settles a trade: the customer pays the shop's side when buying, the
     * shop's side pays the customer when selling. The shop's side is its owner, or the server for
     * admin and NPC shops. Empty for a free trade, which moves no money.
     */
    public static Optional<Payment> payment(boolean customerBuys, UUID customer, UUID owner, Currency currency, long units,
                                            String reason, String note) {
        if (units <= 0) return Optional.empty();
        AccountId them = AccountId.player(customer);
        AccountId shop = owner == null ? AccountId.SERVER : AccountId.player(owner);
        Payment payment = Payment.of(reason, customer.toString()).note(note);
        return Optional.of(customerBuys ? payment.move(them, shop, currency, units) : payment.move(shop, them, currency, units));
    }

    /**
     * Undoes a trade's money when the goods could not be moved after all, as its own payment:
     * back to the customer after a buy, back to the shop's side after a sell.
     */
    public static Payment reversal(boolean customerBuys, UUID customer, UUID owner, Currency currency, long units, String note) {
        AccountId them = AccountId.player(customer);
        AccountId shop = owner == null ? AccountId.SERVER : AccountId.player(owner);
        Payment payment = Payment.of(REFUND, customer.toString()).note(note);
        return customerBuys ? payment.move(shop, them, currency, units) : payment.move(them, shop, currency, units);
    }

    /**
     * The translation key for a refused payment. Not enough money is told apart by whose money
     * it was: the customer's ({@code customerShort}) or the shop owner's ({@code ownerShort}).
     */
    public static String refusalKey(PaymentResult.Rejected r, UUID customer, String customerShort, String ownerShort) {
        return switch (r.why()) {
            case INSUFFICIENT_FUNDS -> AccountId.player(customer).equals(r.account()) ? customerShort : ownerShort;
            case ABOVE_MAXIMUM -> "commands.neoessentials.economy.above_maximum";
            case NO_ACCOUNT -> "commands.neoessentials.economy.no_account";
            case CANCELLED -> "commands.neoessentials.economy.cancelled";
            case STORAGE_FAILED -> "commands.neoessentials.economy.storage_failed";
            default -> "commands.neoessentials.economy.refused";
        };
    }

    /** How many sets of {@code quantity} one click trades: one, or a stack's worth on shift-click. */
    public static int sets(boolean stack, int maxStackSize, int quantity) {
        return stack ? Math.max(1, maxStackSize / Math.max(1, quantity)) : 1;
    }

    /** Whether the owner should hear that a chest is running low. {@code shopThreshold} 0 means the default. */
    public static boolean lowStock(int remaining, int shopThreshold, int defaultThreshold) {
        return remaining <= (shopThreshold > 0 ? shopThreshold : defaultThreshold);
    }

    /** Whether a buy is costly enough to need a second click. A threshold of zero never asks. */
    public static boolean needsConfirming(BigDecimal price, BigDecimal threshold) {
        return threshold.signum() > 0 && price.compareTo(threshold) > 0;
    }
}
