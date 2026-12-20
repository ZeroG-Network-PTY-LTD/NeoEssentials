package com.zerog.neoessentials.api;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.money.Amounts;
import com.zerog.neoessentials.money.Economy;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Public API for other mods to use the NeoEssentials economy. Every change is a payment in the
 * bank, to or from the server account, so it shows in the records. The changing methods work from
 * any thread: from another thread the payment runs on the server thread and the call waits for it,
 * up to 10 seconds, then returns false with nothing changed. While the economy is off, balances
 * read as zero and changes return false.
 *
 * <p>Amounts are rounded half up to the currency's decimals, as this class always did, so mods
 * built for it keep working. The new API refuses such amounts instead.
 *
 * @deprecated Use {@link com.zerog.neoessentials.api.economy.NeoEssentialsEconomy#api()}, which
 * says why a payment was refused and records the mod's own reason. Each method here names its
 * replacement. This class keeps working and is not scheduled for removal; see
 * {@code docs/developers/migrating.md}.
 */
@Deprecated(since = "economy API 1.0.0")
public class EconomyAPI {
    private static final Logger LOGGER = LoggerFactory.getLogger(EconomyAPI.class);
    private static final String BY = "api";

    /**
     * A player's balance; zero if they have no account. Never creates one.
     * New: {@code NeoEssentialsEconomy.api().balance(uuid).orElse(BigDecimal.ZERO)}.
     */
    public static BigDecimal getBalance(UUID player) {
        return Economy.balanceOrZero(player);
    }

    /** Sets a player's balance with one payment to or from the server. Ignored if not possible. No new equivalent: features never set balances. */
    public static void setBalance(UUID player, BigDecimal amount) {
        Economy e = Economy.get();
        long units = units(e, amount);
        if (e == null || units < 0) return;
        e.setBalance(player, units, "api.set", BY, "", true).ifPresent(r -> {
            if (!r.ok()) LOGGER.warn("EconomyAPI.setBalance({}, {}) was refused: {}", player, amount, r);
        });
    }

    /**
     * Pays money from the server to a player, opening their account as part of the payment if
     * needed: a refused deposit opens nothing. New: {@code payNow(PaymentRequest.give(...))}.
     */
    public static boolean deposit(UUID player, BigDecimal amount) {
        Economy e = Economy.get();
        long units = units(e, amount);
        return e != null && units > 0 && e.grant(player, units, "api.deposit", BY, "").ok();
    }

    /** Takes money from a player to the server. False if they don't have enough. New: {@code payNow(PaymentRequest.charge(...))}. */
    public static boolean withdraw(UUID player, BigDecimal amount) {
        Economy e = Economy.get();
        long units = units(e, amount);
        return e != null && units > 0 && e.charge(player, units, "api.withdraw", BY, "").ok();
    }

    /** Whether a player accepts payments from other players ({@code /paytoggle}). New: {@code acceptsPayments(uuid)}. */
    public static boolean isPayToggled(UUID player) {
        Economy e = Economy.get();
        return e == null || e.payToggles().accepts(player);
    }

    public static void setPayToggle(UUID player, boolean enabled) {
        Economy e = Economy.get();
        if (e != null) e.payToggles().set(player, enabled);
    }

    /**
     * A player's newest transactions (up to 50) as text, newest first, then what the old economy
     * kept.
     *
     * <p>Since the bank rewrite this reads the ledger (files or MySQL), where before it was a list
     * in memory. For a player with few transactions it can read the whole ledger, so call it off
     * the server thread and come back with the result, for example:
     * <pre>{@code
     * CompletableFuture.supplyAsync(() -> EconomyAPI.getTransactionHistory(uuid))
     *     .thenAcceptAsync(lines -> showTheGui(player, lines), server);
     * }</pre>
     * Safe to call from any thread. Returns an empty list while the economy is off.
     * New: {@code history(uuid, 50)}, which reads off the server thread by itself.
     */
    public static List<String> getTransactionHistory(UUID player) {
        Economy e = Economy.get();
        if (e == null) return List.of();
        List<String> lines = new ArrayList<>();
        try {
            lines.addAll(e.historyLines(player, 50));
        } catch (IOException ex) {
            LOGGER.error("Could not read the transaction history of {}", player, ex);
        }
        lines.addAll(e.oldHistory(player));
        return lines;
    }

    /**
     * Pays another player, with the configured pay tax going to the tax account. New: {@code
     * PaymentRequest.transfer(...)} without tax, or a builder with a second move to {@code AccountRef.tax()}.
     */
    public static boolean payPlayer(UUID sender, UUID receiver, BigDecimal amount) {
        Economy e = Economy.get();
        return e != null && payPlayer(sender, receiver, amount, e.settings().pay().taxPercent());
    }

    /**
     * Pays another player with a given tax rate (0 to 100), in one payment: the sender pays
     * {@code amount}, the receiver gets it minus the tax, and the tax goes to the tax account.
     */
    public static boolean payPlayer(UUID sender, UUID receiver, BigDecimal amount, double taxRate) {
        Economy e = Economy.get();
        long units = units(e, amount);
        if (e == null || units <= 0 || sender.equals(receiver)) return false;
        long fee = Amounts.percent(units, taxRate);
        if (fee >= units) return false;
        Payment payment = Payment.of("pay", sender.toString())
            .move(AccountId.player(sender), AccountId.player(receiver), e.currency(), units - fee);
        if (fee > 0) payment.move(AccountId.player(sender), AccountId.TAX, e.currency(), fee).note("Tax " + e.format(fee));
        return e.pay(payment).ok();
    }

    /** Units, rounded half up to the currency (kept for compatibility); -1 if unusable or the economy is off. */
    private static long units(Economy e, BigDecimal amount) {
        if (e == null || amount == null) return -1;
        try {
            return e.currency().toUnits(amount.setScale(e.currency().decimals(), RoundingMode.HALF_UP));
        } catch (ArithmeticException tooLarge) {
            return -1;
        }
    }
}
