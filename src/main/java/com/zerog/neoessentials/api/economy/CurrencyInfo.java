package com.zerog.neoessentials.api.economy;

import java.math.BigDecimal;
import java.util.Locale;

/**
 * A currency of the bank, as configured in {@code bank.json}.
 *
 * @param decimals how many decimals amounts may have, 0 to 6; a payment with more is refused
 * @param main     whether this is the currency commands, shops and Vault use
 */
public record CurrencyInfo(String id, String symbol, String name, String namePlural, int decimals, boolean main) {

    /** An amount as players see it, such as {@code $1,250.00} or {@code -$3.50}. */
    public String format(BigDecimal amount) {
        String digits = String.format(Locale.ROOT, "%,." + decimals + "f", amount.abs());
        return (amount.signum() < 0 ? "-" : "") + symbol + digits;
    }
}
