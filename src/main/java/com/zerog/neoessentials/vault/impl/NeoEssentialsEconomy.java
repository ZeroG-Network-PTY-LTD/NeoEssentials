package com.zerog.neoessentials.vault.impl;

import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.vault.api.VaultEconomy;

import java.util.UUID;

/**
 * The built-in economy for the Vault API, on top of the bank. A deposit is a payment from the
 * server account and a withdrawal one to it, recorded with the reason {@code vault.*}.
 * Amounts are rounded half up to the currency's decimals.
 */
public class NeoEssentialsEconomy extends VaultEconomy {
    private static final String BY = "vault";

    @Override public String getName() { return "NeoEssentials Economy"; }

    @Override public boolean isEnabled() { return Economy.get() != null; }

    @Override public String format(double amount) {
        Economy e = Economy.get();
        if (e == null) return Economy.symbol() + String.format(java.util.Locale.ROOT, "%,.2f", amount);
        java.util.OptionalLong units = Amounts.fromApi(amount, e.currency());
        return units.isPresent() ? e.format(units.getAsLong()) : e.currency().symbol() + amount;
    }

    @Override public String currencyNameSingular() {
        Economy e = Economy.get();
        return e == null ? Economy.symbol() : e.settings().main().name();
    }

    @Override public String currencyNamePlural() {
        Economy e = Economy.get();
        return e == null ? Economy.symbol() : e.settings().main().namePlural();
    }

    @Override public int fractionalDigits() {
        Economy e = Economy.get();
        return e == null ? 2 : e.currency().decimals();
    }

    @Override public boolean hasAccount(UUID playerId) {
        Economy e = Economy.get();
        return e != null && e.hasAccount(playerId);
    }

    @Override public boolean createPlayerAccount(UUID playerId) {
        Economy e = Economy.get();
        return e != null && e.ensureAccount(playerId, BY);
    }

    @Override public double getBalance(UUID playerId) {
        return Economy.balanceOrZero(playerId).doubleValue();
    }

    @Override public EconomyResponse withdrawPlayer(UUID playerId, double amount) {
        Economy e = Economy.get();
        if (e == null) return fail(amount, playerId, "The economy is off");
        if (amount < 0) return fail(amount, playerId, "Cannot withdraw a negative amount");
        long units = units(e, amount);
        if (units < 0) return fail(amount, playerId, "Not a number or too large");
        if (units == 0) return new EconomyResponse(amount, getBalance(playerId), EconomyResponse.ResponseType.SUCCESS, "");
        return answer(e.charge(playerId, units, "vault.withdraw", BY, ""), amount, playerId);
    }

    @Override public EconomyResponse depositPlayer(UUID playerId, double amount) {
        Economy e = Economy.get();
        if (e == null) return fail(amount, playerId, "The economy is off");
        if (amount < 0) return fail(amount, playerId, "Cannot deposit a negative amount");
        long units = units(e, amount);
        if (units < 0) return fail(amount, playerId, "Not a number or too large");
        if (units == 0) {
            if (!e.ensureAccount(playerId, BY)) return fail(amount, playerId, "Could not open an account");
            return new EconomyResponse(amount, getBalance(playerId), EconomyResponse.ResponseType.SUCCESS, "");
        }
        // A player without an account gets one as part of the payment, so a refused deposit opens nothing.
        return answer(e.grant(playerId, units, "vault.deposit", BY, ""), amount, playerId);
    }

    private EconomyResponse answer(PaymentResult result, double amount, UUID playerId) {
        if (result.ok()) return new EconomyResponse(amount, getBalance(playerId), EconomyResponse.ResponseType.SUCCESS, "");
        if (result instanceof PaymentResult.Unconfirmed u) {
            return fail(amount, playerId, "Not confirmed by the database (transaction #" + u.transaction().seq() + "), check with /bank tx");
        }
        return fail(amount, playerId, ((PaymentResult.Rejected) result).why().name().toLowerCase().replace('_', ' '));
    }

    /** The amount in units, or -1 if it is not a number or too large. */
    private static long units(Economy e, double amount) {
        return Amounts.fromApi(amount, e.currency()).orElse(-1);
    }

    private EconomyResponse fail(double amount, UUID playerId, String message) {
        return new EconomyResponse(amount, getBalance(playerId), EconomyResponse.ResponseType.FAILURE, message);
    }
}
