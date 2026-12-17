package com.zerog.neoessentials.shop.api;

import com.zerog.neoessentials.money.Economy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.UUID;

/**
 * Default {@link ShopEconomyAdapter}, on top of the NeoEssentials bank. A debit is a payment to
 * the server account and a credit one from it, so a shop trade shows in the bank records as two
 * transactions. Amounts are rounded half up to the currency's decimals.
 */
public class NeoEssentialsShopEconomy implements ShopEconomyAdapter {

    @Override
    public String getProviderName() {
        return "NeoEssentials built-in economy";
    }

    @Override
    public BigDecimal getBalance(UUID player) {
        return Economy.balanceOrZero(player);
    }

    @Override
    public boolean hasBalance(UUID player, BigDecimal amount) {
        return getBalance(player).compareTo(amount) >= 0;
    }

    @Override
    public boolean debit(UUID player, BigDecimal amount) {
        Economy economy = Economy.get();
        long units = units(economy, amount);
        // A free trade moves nothing.
        return units == 0 || units > 0 && economy.charge(player, units, "shop.debit", player.toString(), "").ok();
    }

    @Override
    public boolean credit(UUID player, BigDecimal amount) {
        Economy economy = Economy.get();
        long units = units(economy, amount);
        return units == 0 || units > 0 && economy.ensureAccount(player, "shop")
            && economy.payOut(player, units, "shop.credit", "shop", "").ok();
    }

    @Override
    public String format(BigDecimal amount) {
        return Economy.symbol() + amount.toPlainString();
    }

    /** Units of the main currency, or -1 if the economy is off or the amount unusable. */
    private static long units(Economy economy, BigDecimal amount) {
        if (economy == null || amount == null) return -1;
        try {
            return economy.currency().toUnits(amount.setScale(economy.currency().decimals(), RoundingMode.HALF_UP));
        } catch (ArithmeticException tooLarge) {
            return -1;
        }
    }
}
