package com.zerog.neoessentials.bank;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/**
 * A currency. The bank counts every amount as a whole number of its smallest unit (cents, for two
 * decimals), so no arithmetic can lose or invent a fraction. Convert at the edges, with this class.
 */
public record Currency(String id, String symbol, int decimals) {
    public Currency {
        if (!id.matches("[a-z0-9_]+")) throw new IllegalArgumentException("Bad currency id: " + id);
        Objects.requireNonNull(symbol);
        if (decimals < 0 || decimals > 6) throw new IllegalArgumentException("Decimals must be 0 to 6: " + decimals);
    }

    /** @throws ArithmeticException if the amount has too many decimals, or is too large */
    public long toUnits(BigDecimal amount) {
        return amount.movePointRight(decimals).longValueExact();
    }

    /** Like {@link #toUnits}, but rounds away extra decimals. For imported data, not for payments. */
    public long toUnitsRounded(BigDecimal amount) {
        return toUnits(amount.setScale(decimals, RoundingMode.HALF_EVEN));
    }

    public BigDecimal toAmount(long units) {
        return BigDecimal.valueOf(units, decimals);
    }

    public String format(long units) {
        BigDecimal amount = toAmount(units);
        return (units < 0 ? "-" : "") + symbol + String.format(java.util.Locale.ROOT, "%,." + decimals + "f", amount.abs());
    }
}
