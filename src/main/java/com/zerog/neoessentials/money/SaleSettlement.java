package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.PaymentResult;

import java.math.BigDecimal;
import java.util.function.Consumer;

/**
 * The money side of {@code /sell}, without game code: the total, and what happens to the items
 * once the bank has answered. The command takes the items first, then pays, then asks this.
 */
public final class SaleSettlement {
    private SaleSettlement() {}

    /** What to do with the items that were taken for the sale. */
    public enum Items {
        /** The server keeps them: the payment is done, or may be. */
        KEEP,
        /** Back to the player: the payment was refused, nothing changed. */
        GIVE_BACK
    }

    /**
     * Adds one group of items with the same price to a sale's total, in units.
     *
     * @throws ArithmeticException if the total no longer fits, so the sale must be refused
     */
    public static long add(long total, BigDecimal price, BigDecimal multiplier, int count, Currency currency) {
        return Math.addExact(total, Amounts.sale(price, multiplier, count, currency));
    }

    /**
     * Decides the items after the payment. An {@code Unconfirmed} payment may have been saved, so
     * giving the items back could leave the player with both. The server keeps them and an admin
     * notice names the transaction and the items: if the bank later finds it was not saved, an
     * admin gives them back by hand.
     *
     * @param seller for the notice, such as {@code Steve (uuid)}
     * @param items  what was sold, such as {@code 64x minecraft:diamond}
     * @param total  the payment, formatted
     */
    public static Items settle(PaymentResult result, String seller, String items, String total, Consumer<String> adminNotice) {
        if (result instanceof PaymentResult.Completed) return Items.KEEP;
        if (result instanceof PaymentResult.Unconfirmed u) {
            long seq = u.transaction().seq();
            adminNotice.accept("UNCONFIRMED /sell #" + seq + " for " + seller + ": " + items + " for " + total
                + ". The items were kept by the server. If #" + seq + " turns out not saved, give the items back by hand.");
            return Items.KEEP;
        }
        return Items.GIVE_BACK;
    }
}
