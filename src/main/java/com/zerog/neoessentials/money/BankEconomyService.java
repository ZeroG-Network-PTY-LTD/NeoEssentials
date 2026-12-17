package com.zerog.neoessentials.money;

import com.zerog.neoessentials.api.economy.EconomyService;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.OptionalLong;
import java.util.UUID;

/**
 * {@link EconomyService} for other mods ({@code NeoEssentialsAPI.getEconomyService()}), on top of the
 * bank. Deposits and withdrawals are payments from and to the server account, recorded with the
 * reason {@code api.*}. Everything answers false or zero while the economy is off.
 */
public final class BankEconomyService implements EconomyService {
    private static final Logger LOGGER = LoggerFactory.getLogger(BankEconomyService.class);
    private static final String BY = "api";

    @Override public double getBalance(UUID playerId) {
        Economy e = Economy.get();
        return e == null ? 0 : e.amount(e.balance(playerId).orElse(0)).doubleValue();
    }

    @Override public boolean deposit(UUID playerId, double amount) {
        Economy e = Economy.get();
        if (e == null || amount <= 0) return false;
        return units(e, amount) > 0 && e.ensureAccount(playerId, BY) && e.payOut(playerId, units(e, amount), "api.deposit", BY, "").ok();
    }

    @Override public boolean withdraw(UUID playerId, double amount) {
        Economy e = Economy.get();
        if (e == null || amount <= 0 || units(e, amount) <= 0) return false;
        return e.charge(playerId, units(e, amount), "api.withdraw", BY, "").ok();
    }

    @Override public boolean setBalance(UUID playerId, double amount) {
        Economy e = Economy.get();
        if (e == null || amount < 0 || !e.ensureAccount(playerId, BY)) return false;
        return e.setBalance(playerId, units(e, amount), "api.set", BY, "").map(PaymentResult::ok).orElse(true);
    }

    @Override public boolean resetBalance(UUID playerId) {
        Economy e = Economy.get();
        if (e == null || !e.ensureAccount(playerId, BY)) return false;
        return e.setBalance(playerId, e.startingBalance(), "api.reset", BY, "").map(PaymentResult::ok).orElse(true);
    }

    @Override public boolean hasAccount(UUID playerId) {
        Economy e = Economy.get();
        return e != null && e.hasAccount(playerId);
    }

    @Override public boolean createAccount(UUID playerId) {
        Economy e = Economy.get();
        return e != null && e.openAccount(playerId, BY).ok();
    }

    /** The bank keeps every account, so deleting one pays its money back to the server and leaves it at zero. */
    @Override public boolean deleteAccount(UUID playerId) {
        Economy e = Economy.get();
        if (e == null) return false;
        OptionalLong units = e.balance(playerId);
        if (units.isEmpty()) return false;
        if (units.getAsLong() == 0) return true;
        AccountId account = AccountId.player(playerId);
        Payment payment = units.getAsLong() > 0
            ? Payment.of("account.close", BY).move(account, AccountId.SERVER, e.currency(), units.getAsLong())
            : Payment.of("account.close", BY).move(AccountId.SERVER, account, e.currency(), -units.getAsLong());
        return e.pay(payment.note("Closed through the API")).ok();
    }

    @Override public String format(double amount) {
        Economy e = Economy.get();
        if (e == null) return String.format("%s%.2f", Economy.symbol(), amount);
        try {
            return e.format(Amounts.fromApi(amount, e.currency()));
        } catch (ArithmeticException tooLarge) {
            return e.currency().symbol() + amount;
        }
    }

    @Override public String getCurrencySymbol() { return Economy.symbol(); }

    private static long units(Economy e, double amount) {
        try {
            return Amounts.fromApi(amount, e.currency());
        } catch (ArithmeticException tooLarge) {
            LOGGER.warn("Economy API amount {} is too large", amount);
            return 0;
        }
    }
}
