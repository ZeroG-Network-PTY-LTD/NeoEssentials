package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.PaymentResult.Completed;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.Transaction.Posting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;
import java.util.function.Predicate;

/**
 * The only thing that changes balances. Everything else (commands, shops, auctions, Vault) asks it
 * to make a {@link Payment}.
 *
 * <p>Payments run one at a time: check, write to the ledger, then update balances. The ledger write
 * is the moment a payment happens, so a crash leaves it either fully done or not done at all.
 * Safe to use from any thread.
 */
public final class Bank implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Bank.class);

    private final Ledger ledger;
    private final AccountRules rules;
    private final Clock clock;
    private final Map<String, Currency> currencies = new HashMap<>();
    /** Written only while holding the lock on this bank. */
    private final ConcurrentHashMap<Holding, Long> balances;
    private final List<BankListener> listeners = new CopyOnWriteArrayList<>();
    private long lastSeq;

    /** @throws IOException if the ledger can't be read; the economy must not run in that case */
    public Bank(Ledger ledger, AccountRules rules, Collection<Currency> currencies, Clock clock) throws IOException {
        this.ledger = ledger;
        this.rules = rules;
        this.clock = clock;
        for (Currency c : currencies) this.currencies.put(c.id(), c);
        Ledger.State state = ledger.load();
        this.balances = new ConcurrentHashMap<>(state.balances());
        this.lastSeq = state.seq();
    }

    // Reading. None of these ever create an account.

    /** The balance in units, or empty if there is no such account. */
    public OptionalLong balance(AccountId account, Currency currency) {
        Long units = balances.get(new Holding(account, currency.id()));
        return units == null ? OptionalLong.empty() : OptionalLong.of(units);
    }

    /** Every account holding this currency, system accounts included, as of one moment. */
    public synchronized Map<AccountId, Long> balances(Currency currency) {
        Map<AccountId, Long> result = new HashMap<>();
        balances.forEach((holding, units) -> {
            if (holding.currency().equals(currency.id())) result.put(holding.account(), units);
        });
        return result;
    }

    /** An account's transactions, newest first. Reads from disk, so keep it off the server thread. */
    public List<Transaction> history(AccountId account, int limit) throws IOException {
        List<Transaction> found = new ArrayList<>();
        if (limit > 0) {
            ledger.scan(tx -> {
                if (tx.touches(account)) found.add(tx);
                return found.size() < limit;
            });
        }
        return found;
    }

    /** The balances and the transaction they are current to, as of one moment. */
    public synchronized Ledger.State snapshot() {
        return new Ledger.State(lastSeq, Map.copyOf(balances));
    }

    public Collection<Currency> currencies() { return List.copyOf(currencies.values()); }

    /** Transactions after {@code seq}, oldest first. Reads storage, so keep it off the server thread. */
    public void transactionsAfter(long seq, Predicate<Transaction> visitor) throws IOException {
        ledger.readAfter(seq, visitor);
    }

    /** All transactions, newest first. Reads storage, so keep it off the server thread. */
    public void transactionsNewestFirst(Predicate<Transaction> visitor) throws IOException {
        ledger.scan(visitor);
    }

    public void addListener(BankListener listener) { listeners.add(listener); }
    public void removeListener(BankListener listener) { listeners.remove(listener); }

    // Changing.

    /** Opens an account, paying the opening balance (which may be zero) from the server. */
    public synchronized PaymentResult openAccount(AccountId account, Currency currency, long openingUnits, String by) {
        if (!currencies.containsKey(currency.id())) return new Rejected(Reason.UNKNOWN_CURRENCY, null);
        if (openingUnits < 0 || account.isSystem()) return new Rejected(Reason.INVALID_PAYMENT, account);
        Holding holding = new Holding(account, currency.id());
        if (balances.containsKey(holding)) return new Rejected(Reason.ACCOUNT_EXISTS, account);
        return commit("account.open", by, "", 0, opening(Map.of(holding, openingUnits)));
    }

    public synchronized PaymentResult pay(Payment payment) {
        PaymentResult result = tryPay(payment);
        if (result instanceof Rejected why) {
            BankListener.Refusal refusal = new BankListener.Refusal(clock.instant(), payment.reason, payment.by, payment.note, payment.moves, why);
            tell(l -> l.refused(refusal));
        }
        return result;
    }

    private PaymentResult tryPay(Payment payment) {
        if (payment.moves.isEmpty()) return new Rejected(Reason.INVALID_PAYMENT, null);
        Map<Holding, Long> changes = new LinkedHashMap<>();
        try {
            for (Payment.Move m : payment.moves) {
                if (!currencies.containsKey(m.currency())) return new Rejected(Reason.UNKNOWN_CURRENCY, null);
                if (m.units() <= 0 || m.from().equals(m.to())) return new Rejected(Reason.INVALID_PAYMENT, m.from());
                changes.merge(new Holding(m.from(), m.currency()), -m.units(), Math::addExact);
                changes.merge(new Holding(m.to(), m.currency()), m.units(), Math::addExact);
            }
        } catch (ArithmeticException overflow) {
            return new Rejected(Reason.INVALID_PAYMENT, null);
        }
        Rejected problem = check(changes);
        return problem != null ? problem : commit(payment.reason, payment.by, payment.note, 0, changes);
    }

    /**
     * Undoes a transaction by paying everything back. It follows the normal rules, so it is rejected
     * if someone has already spent the money. Reads from disk, so keep it off the server thread.
     */
    public synchronized PaymentResult reverse(long seq, String by) throws IOException {
        Transaction[] original = new Transaction[1];
        boolean[] already = new boolean[1];
        if (seq >= 1 && seq <= lastSeq) {
            ledger.scan(tx -> {
                if (tx.reverses() == seq) already[0] = true;
                if (tx.seq() == seq) original[0] = tx;
                return original[0] == null && !already[0];
            });
        }
        if (already[0]) return new Rejected(Reason.ALREADY_REVERSED, null);
        if (original[0] == null) return new Rejected(Reason.NO_SUCH_TRANSACTION, null);
        Map<Holding, Long> changes = new LinkedHashMap<>();
        for (Posting p : original[0].postings()) changes.put(p.holding(), Math.negateExact(p.change()));
        Rejected problem = check(changes);
        return problem != null ? problem : commit("reversal", by, "Undo of #" + seq, seq, changes);
    }

    /**
     * Brings in balances from the old economy, all in one transaction, so it can't stop halfway.
     * Limits don't apply: people keep what they had, even a negative balance.
     *
     * @return false if the bank already has data, in which case nothing is imported
     */
    public synchronized boolean importOpeningBalances(Map<AccountId, Long> units, Currency currency, String note) throws IOException {
        if (lastSeq > 0 || units.isEmpty()) return false;
        Map<Holding, Long> opening = new LinkedHashMap<>();
        units.forEach((account, amount) -> opening.put(new Holding(account, currency.id()), amount));
        if (!commit("account.import", "server", note, 0, opening(opening)).ok()) {
            throw new IOException("Could not write the imported balances to the ledger");
        }
        return true;
    }

    /** Adds the server's side, so even opening balances add up to zero. */
    private static Map<Holding, Long> opening(Map<Holding, Long> accounts) {
        Map<Holding, Long> changes = new LinkedHashMap<>(accounts);
        accounts.forEach((holding, units) -> {
            if (units != 0) changes.merge(new Holding(AccountId.SERVER, holding.currency()), Math.negateExact(units), Math::addExact);
        });
        return changes;
    }

    private Rejected check(Map<Holding, Long> changes) {
        for (Map.Entry<Holding, Long> e : changes.entrySet()) {
            Holding holding = e.getKey();
            AccountId account = holding.account();
            long change = e.getValue();
            Long current = balances.get(holding);
            if (current == null && !account.isSystem()) return new Rejected(Reason.NO_ACCOUNT, account);
            long after;
            try {
                after = Math.addExact(current == null ? 0 : current, change);
            } catch (ArithmeticException overflow) {
                return new Rejected(Reason.INVALID_PAYMENT, account);
            }
            if (account.isSystem()) continue;
            if (change < 0 && after < rules.minimum(account, holding.currency())) return new Rejected(Reason.INSUFFICIENT_FUNDS, account);
            if (change > 0 && after > rules.maximum(account, holding.currency())) return new Rejected(Reason.ABOVE_MAXIMUM, account);
        }
        return null;
    }

    private PaymentResult commit(String reason, String by, String note, long reverses, Map<Holding, Long> changes) {
        List<Posting> postings = new ArrayList<>(changes.size());
        changes.forEach((holding, change) -> postings.add(new Posting(holding, change)));
        Transaction tx = new Transaction(lastSeq + 1, clock.instant(), reason, by, note, reverses, postings);
        try {
            ledger.append(tx);
        } catch (IOException e) {
            LOGGER.error("Payment refused, the ledger could not be written", e);
            tell(l -> l.notice("Payment refused, the ledger could not be written: " + e.getMessage()));
            return new Rejected(Reason.STORAGE_FAILED, null);
        }
        lastSeq = tx.seq();
        changes.forEach((holding, change) -> balances.merge(holding, change, Math::addExact));
        tell(l -> l.committed(tx));
        if (ledger.checkpointDue()) saveCheckpoint();
        return new Completed(tx);
    }

    private void saveCheckpoint() {
        try {
            ledger.checkpoint(new Ledger.State(lastSeq, Map.copyOf(balances)));
            tell(l -> l.notice("Ledger checkpoint saved after transaction #" + lastSeq));
        } catch (IOException e) {
            // Harmless: the ledger itself is complete, the next start just replays more of it.
            LOGGER.warn("Could not save a ledger checkpoint, will try again", e);
            tell(l -> l.notice("Could not save a ledger checkpoint, will try again: " + e.getMessage()));
        }
    }

    private void tell(Consumer<BankListener> news) {
        for (BankListener listener : listeners) {
            try {
                news.accept(listener);
            } catch (RuntimeException e) {
                LOGGER.error("A bank listener failed, the payment is not affected", e);
            }
        }
    }

    @Override public synchronized void close() throws IOException {
        ledger.close();
    }
}
