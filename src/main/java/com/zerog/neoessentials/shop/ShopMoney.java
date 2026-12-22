package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.economy.shop.ShopEconomy;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.money.api.ApiEvents;
import com.zerog.neoessentials.money.api.Extensions;
import com.zerog.neoessentials.shop.api.NeoEssentialsShopEconomy;
import com.zerog.neoessentials.shop.api.ShopEconomyAdapter;
import com.zerog.neoessentials.shop.api.ShopEconomyRegistry;
import com.zerog.neoessentials.vault.api.VaultEconomy;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry;
import com.zerog.neoessentials.vault.impl.NeoEssentialsEconomy;
import com.zerog.neoessentials.vault.impl.VaultShopEconomyAdapter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.UUID;

/**
 * Pays for trades. With the NeoEssentials bank (the usual case) every trade is one payment, so
 * it happens completely or not at all. When another mod's economy has taken over the shops the
 * money is not in the bank, and the trade is a withdraw and a deposit through that mod, as before;
 * a deposit it refuses after the withdraw is written down as money owed. Which economy pays, first
 * match wins:
 * <ol>
 * <li>a {@link ShopEconomy} a mod registered in {@code RegisterEconomyExtensionsEvent} (the public way);</li>
 * <li>an adapter set through the old {@link ShopEconomyRegistry}, other than the Vault bridge;</li>
 * <li>the highest-priority Vault economy, if it is another mod's;</li>
 * <li>the NeoEssentials bank.</li>
 * </ol>
 */
final class ShopMoney {
    private static final Logger LOGGER = LoggerFactory.getLogger(ShopMoney.class);

    private ShopMoney() {}

    sealed interface Outcome {}
    /** @param transaction the bank transaction; null for a free trade or another economy */
    record Paid(Transaction transaction) implements Outcome {
        static final Paid OUTSIDE_THE_BANK = new Paid(null);
        /** The transaction number, 0 without one. */
        long seq() { return transaction == null ? 0 : transaction.seq(); }
    }
    /** @param arg the one argument of the message: the price for not-enough-money messages, else the account or reason */
    record Refused(String key, Object arg) implements Outcome {}
    /** The database did not confirm; hand over nothing. An admin can undo the transaction if it turns out saved. */
    record Unconfirmed(long seq) implements Outcome {}

    /** Whether trades go through the NeoEssentials bank right now. */
    static boolean bankPays() {
        if (Extensions.current().shopEconomy().isPresent()) return false;
        ShopEconomyAdapter adapter = ShopEconomyRegistry.getInstance().getAdapter();
        if (adapter instanceof NeoEssentialsShopEconomy) return true;
        if (!(adapter instanceof VaultShopEconomyAdapter)) return false;
        Optional<VaultEconomy> vault = VaultServiceRegistry.getInstance().getEconomy();
        return vault.isEmpty() || vault.get() instanceof NeoEssentialsEconomy;
    }

    /**
     * Settles a trade between a customer and a shop's side: its owner, or the server when
     * {@code owner} is null.
     *
     * @param customerShort the message when the customer lacks money
     * @param ownerShort    the message when the owner lacks money
     */
    static Outcome settle(boolean customerBuys, UUID customer, UUID owner, BigDecimal price, String reason, String note,
                          String customerShort, String ownerShort) {
        if (!bankPays()) return external(customerBuys, customer, owner, price, note, customerShort, ownerShort);
        Economy economy = Economy.get();
        if (economy == null) {
            return price.signum() == 0 ? Paid.OUTSIDE_THE_BANK : new Refused("commands.neoessentials.shop.economy_disabled", Economy.offReason());
        }
        long units;
        try {
            units = Deal.units(price, economy.currency());
        } catch (ArithmeticException tooLarge) {
            return new Refused("commands.neoessentials.shop.transaction_failed", "");
        }
        Optional<Payment> payment = Deal.payment(customerBuys, customer, owner, economy.currency(), units, reason, note);
        if (payment.isEmpty()) return Paid.OUTSIDE_THE_BANK;
        // The side that receives may never have had an account, such as an owner who has not played
        // since the economy changed. It opens with the payment, so a refused trade opens nothing.
        PaymentResult result = economy.pay(payment.get(), true);
        if (result instanceof PaymentResult.Completed done) return new Paid(done.transaction());
        if (result instanceof PaymentResult.Unconfirmed u) return new Unconfirmed(u.transaction().seq());
        PaymentResult.Rejected r = (PaymentResult.Rejected) result;
        String key = Deal.refusalKey(r, customer, customerShort, ownerShort);
        if (key.equals(customerShort) || key.equals(ownerShort)) return new Refused(key, economy.format(units));
        Object arg = r.account() == null ? r.why().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : economy.name(r.account());
        return new Refused(key, arg);
    }

    private static Outcome external(boolean customerBuys, UUID customer, UUID owner, BigDecimal price, String note,
                                    String customerShort, String ownerShort) {
        ShopEconomyAdapter eco = outside();
        BigDecimal amount = price.setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() == 0) return Paid.OUTSIDE_THE_BANK;
        UUID payer = customerBuys ? customer : owner;
        UUID payee = customerBuys ? owner : customer;
        if (payer != null) {
            if (!eco.hasBalance(payer, amount)) return new Refused(customerBuys ? customerShort : ownerShort, eco.format(amount));
            if (!eco.debit(payer, amount)) return new Refused("commands.neoessentials.shop.payment_failed", "");
        }
        if (payee != null && !eco.credit(payee, amount)) {
            ShopLifecycle.notice("Shop payment of " + amount.toPlainString() + " to " + payee + " was refused by " + eco.getProviderName()
                + " after it was taken from the other side; the money is owed to " + payee + ". " + note);
        }
        return Paid.OUTSIDE_THE_BANK;
    }

    /**
     * Undoes the money of a trade whose goods could not be moved after all. In the bank it is an
     * undo of the trade's transaction, which other mods can't cancel ({@link Economy#refund}).
     * One that fails is written down for an admin.
     *
     * @return whether the money is back
     */
    static boolean reverse(Paid paid, boolean customerBuys, UUID customer, UUID owner, BigDecimal price, String note) {
        if (paid.transaction() != null) {
            Economy economy = Economy.get();
            PaymentResult result = economy == null ? null : economy.refund(paid.transaction(), Deal.REFUND, customer.toString(), note);
            if (result instanceof PaymentResult.Completed) return true;
            ShopLifecycle.notice("Undoing shop payment #" + paid.seq() + " failed (" + (result == null ? "the economy is off" : result)
                + "); settle it by hand. " + note);
            return false;
        }
        if (bankPays()) return true; // a free trade moved no money
        ShopEconomyAdapter eco = outside();
        BigDecimal amount = price.setScale(2, RoundingMode.HALF_UP);
        UUID from = customerBuys ? owner : customer;
        UUID to = customerBuys ? customer : owner;
        if (amount.signum() == 0) return true;
        if (from != null && !eco.debit(from, amount)) {
            ShopLifecycle.notice("Could not take back " + amount.toPlainString() + " from " + from + " to undo a shop payment. " + note);
            return false;
        }
        if (to != null && !eco.credit(to, amount)) {
            ShopLifecycle.notice("Undoing a shop payment: " + amount.toPlainString() + " to " + to + " was refused; it is owed. " + note);
            return false;
        }
        return true;
    }

    /** The economy for trades outside the bank: a mod's registered one first, else the old registry's adapter. */
    static ShopEconomyAdapter outside() {
        Optional<Extensions.Shop> registered = Extensions.current().shopEconomy();
        return registered.isPresent() ? new Registered(registered.get()) : ShopEconomyRegistry.getInstance().getAdapter();
    }

    /**
     * A mod's {@link ShopEconomy} where the trade code expects an adapter. Whatever the mod throws
     * is logged and counts as a failure (a balance of zero), so a bug in it can't break a trade
     * halfway without the owed money being written down.
     */
    record Registered(Extensions.Shop shop) implements ShopEconomyAdapter {
        @Override public String getProviderName() {
            return guarded("name", () -> shop.economy().name(), shop.id());
        }

        @Override public BigDecimal getBalance(UUID player) {
            BigDecimal balance = guarded("balance", () -> shop.economy().balance(player), BigDecimal.ZERO);
            return balance == null ? BigDecimal.ZERO : balance;
        }

        @Override public boolean hasBalance(UUID player, BigDecimal amount) {
            return guarded("has", () -> shop.economy().has(player, amount), false);
        }

        @Override public boolean debit(UUID player, BigDecimal amount) {
            return guarded("withdraw", () -> shop.economy().withdraw(player, amount), false);
        }

        @Override public boolean credit(UUID player, BigDecimal amount) {
            return guarded("deposit", () -> shop.economy().deposit(player, amount), false);
        }

        @Override public String format(BigDecimal amount) {
            return guarded("format", () -> shop.economy().format(amount), amount.toPlainString());
        }

        private <T> T guarded(String what, java.util.function.Supplier<T> call, T failed) {
            try {
                return call.get();
            } catch (Throwable t) {
                ApiEvents.rethrowIfFatal(t);
                LOGGER.error("The shop economy {} failed in {}; counted as a failure", shop.id(), what, t);
                return failed;
            }
        }
    }

    /** An amount for messages, such as {@code $1,250.00}. */
    static String format(BigDecimal amount) {
        Economy economy = Economy.get();
        if (bankPays() && economy != null) {
            Currency c = economy.currency();
            try {
                return c.format(Deal.units(amount, c));
            } catch (ArithmeticException tooLarge) {
                return c.symbol() + amount.toPlainString();
            }
        }
        return outside().format(amount);
    }

    /** A player's balance for display, in the economy the shops use. */
    static BigDecimal balance(UUID player) {
        return bankPays() ? Economy.balanceOrZero(player) : outside().getBalance(player);
    }
}
