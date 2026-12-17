package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.money.Economy;
import com.zerog.neoessentials.shop.api.NeoEssentialsShopEconomy;
import com.zerog.neoessentials.shop.api.ShopEconomyAdapter;
import com.zerog.neoessentials.shop.api.ShopEconomyRegistry;
import com.zerog.neoessentials.vault.api.VaultEconomy;
import com.zerog.neoessentials.vault.api.VaultServiceRegistry;
import com.zerog.neoessentials.vault.impl.NeoEssentialsEconomy;
import com.zerog.neoessentials.vault.impl.VaultShopEconomyAdapter;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Optional;
import java.util.UUID;

/**
 * Pays for trades. With the NeoEssentials bank (the usual case) every trade is one payment, so
 * it happens completely or not at all. When another mod's economy has taken over the shops
 * (through {@link ShopEconomyRegistry} or a higher-priority Vault economy) the money is not in the
 * bank, and the trade is a withdraw and a deposit through that mod, as before; a deposit it
 * refuses after the withdraw is written down as money owed.
 */
final class ShopMoney {
    private ShopMoney() {}

    sealed interface Outcome {}
    /** @param seq the bank transaction, 0 for a free trade or another economy */
    record Paid(long seq) implements Outcome {}
    /** @param arg the one argument of the message: the price for not-enough-money messages, else the account or reason */
    record Refused(String key, Object arg) implements Outcome {}
    /** The database did not confirm; hand over nothing. An admin can undo the transaction if it turns out saved. */
    record Unconfirmed(long seq) implements Outcome {}

    /** Whether trades go through the NeoEssentials bank right now. */
    static boolean bankPays() {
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
            return price.signum() == 0 ? new Paid(0) : new Refused("commands.neoessentials.shop.economy_disabled", Economy.offReason());
        }
        long units;
        try {
            units = Deal.units(price, economy.currency());
        } catch (ArithmeticException tooLarge) {
            return new Refused("commands.neoessentials.shop.transaction_failed", "");
        }
        // The side that receives may never have had an account, such as an owner who has not played since the economy changed.
        UUID receiver = customerBuys ? owner : customer;
        if (receiver != null) economy.ensureAccount(receiver, "shop");
        Optional<Payment> payment = Deal.payment(customerBuys, customer, owner, economy.currency(), units, reason, note);
        if (payment.isEmpty()) return new Paid(0);
        PaymentResult result = economy.pay(payment.get());
        if (result instanceof PaymentResult.Completed done) return new Paid(done.transaction().seq());
        if (result instanceof PaymentResult.Unconfirmed u) return new Unconfirmed(u.transaction().seq());
        PaymentResult.Rejected r = (PaymentResult.Rejected) result;
        String key = Deal.refusalKey(r, customer, customerShort, ownerShort);
        if (key.equals(customerShort) || key.equals(ownerShort)) return new Refused(key, economy.format(units));
        Object arg = r.account() == null ? r.why().name().toLowerCase(java.util.Locale.ROOT).replace('_', ' ') : economy.name(r.account());
        return new Refused(key, arg);
    }

    private static Outcome external(boolean customerBuys, UUID customer, UUID owner, BigDecimal price, String note,
                                    String customerShort, String ownerShort) {
        ShopEconomyAdapter eco = ShopEconomyRegistry.getInstance().getAdapter();
        BigDecimal amount = price.setScale(2, RoundingMode.HALF_UP);
        if (amount.signum() == 0) return new Paid(0);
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
        return new Paid(0);
    }

    /**
     * Undoes the money of a trade whose goods could not be moved after all, as its own payment.
     * One that fails is written down for an admin.
     */
    static void reverse(boolean customerBuys, UUID customer, UUID owner, BigDecimal price, String note) {
        if (bankPays()) {
            Economy economy = Economy.get();
            long units = economy == null ? 0 : Deal.units(price, economy.currency());
            if (units <= 0) return;
            PaymentResult result = economy.pay(Deal.reversal(customerBuys, customer, owner, economy.currency(), units, note));
            if (!(result instanceof PaymentResult.Completed)) {
                ShopLifecycle.notice("Undoing a shop payment of " + economy.format(units) + " failed (" + result + "); settle it by hand. " + note);
            }
            return;
        }
        ShopEconomyAdapter eco = ShopEconomyRegistry.getInstance().getAdapter();
        BigDecimal amount = price.setScale(2, RoundingMode.HALF_UP);
        UUID from = customerBuys ? owner : customer;
        UUID to = customerBuys ? customer : owner;
        if (from != null && !eco.debit(from, amount)) {
            ShopLifecycle.notice("Could not take back " + amount.toPlainString() + " from " + from + " to undo a shop payment. " + note);
            return;
        }
        if (to != null && !eco.credit(to, amount)) ShopLifecycle.notice("Undoing a shop payment: " + amount.toPlainString() + " to " + to + " was refused; it is owed. " + note);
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
        return ShopEconomyRegistry.getInstance().getAdapter().format(amount);
    }

    /** A player's balance for display, in the economy the shops use. */
    static BigDecimal balance(UUID player) {
        return bankPays() ? Economy.balanceOrZero(player) : ShopEconomyRegistry.getInstance().getAdapter().getBalance(player);
    }
}
