package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.Currency;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.OptionalLong;

/** Turns typed amounts, percentages and prices into whole units of a currency. */
public final class Amounts {
    private Amounts() {}

    /**
     * A typed amount in units. Empty unless it is above zero and has no more decimals than the
     * currency, so nobody pays 0.001 and gets it rounded in their favour.
     */
    public static OptionalLong positive(double typed, Currency currency) {
        if (Double.isNaN(typed) || Double.isInfinite(typed)) return OptionalLong.empty();
        try {
            long units = currency.toUnits(BigDecimal.valueOf(typed).stripTrailingZeros());
            return units > 0 ? OptionalLong.of(units) : OptionalLong.empty();
        } catch (ArithmeticException tooPreciseOrLarge) {
            return OptionalLong.empty();
        }
    }

    /** Like {@link #positive}, but zero is allowed (for setting a balance). */
    public static OptionalLong notNegative(double typed, Currency currency) {
        if (typed == 0) return OptionalLong.of(0);
        return positive(typed, currency);
    }

    /** A percentage of an amount, rounded half up to whole units. */
    public static long percent(long units, double percent) {
        if (percent <= 0) return 0;
        return BigDecimal.valueOf(units).multiply(BigDecimal.valueOf(percent))
            .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact();
    }

    /**
     * What selling {@code count} items at {@code price} each pays, in units. Rounded down, so a
     * price with more decimals than the currency never creates a fraction of a unit.
     */
    public static long sale(BigDecimal price, BigDecimal multiplier, int count, Currency currency) {
        BigDecimal total = price.multiply(multiplier).multiply(BigDecimal.valueOf(count));
        return currency.toUnits(total.setScale(currency.decimals(), RoundingMode.DOWN));
    }

    /**
     * A double from an outside API, rounded half up to the currency (as the old economy did).
     * Empty if it is not a number, infinite or too large, so a caller refuses it instead of
     * using some other amount.
     */
    public static OptionalLong fromApi(double amount, Currency currency) {
        if (Double.isNaN(amount) || Double.isInfinite(amount)) return OptionalLong.empty();
        try {
            return OptionalLong.of(currency.toUnits(BigDecimal.valueOf(amount).setScale(currency.decimals(), RoundingMode.HALF_UP)));
        } catch (ArithmeticException tooLarge) {
            return OptionalLong.empty();
        }
    }
}
