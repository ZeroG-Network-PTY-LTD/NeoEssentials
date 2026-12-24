package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.PaymentResult.Completed;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.PaymentResult.Unconfirmed;
import com.zerog.neoessentials.bank.Transaction.Posting;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.Supplier;

/**
 * The only thing that changes balances. Everything else (commands, shops, auctions, Vault) asks it
 * to make a {@link Payment}.
 *
 * <p>Payments run one at a time: check, write to the ledger, then update balances. The ledger write
 * is the moment a payment happens, so a crash leaves it either fully done or not done at all.
 * Safe to use from any thread.
 *
 * <p>With a {@link Ledger#shared shared} ledger, other servers append too. A payment is checked
 * against the balances after the newest transaction this bank knows, and the ledger only accepts it
 * as the very next one. If another server got there first, the bank reads what it missed, checks
 * the payment again and retries. Other servers' transactions are also picked up about once a second.
 *
 * <p>A shared ledger lives on a database, which can stop answering. Each try then waits for the
 * database's timeout, and payments usually run on the server thread. So once the bank knows the
 * storage is down, it refuses payments at once with {@code STORAGE_FAILED}, without trying the
 * storage. The sync thread keeps reading the ledger meanwhile, off the server thread, and the first
 * read that works lets payments through again. Refusing early moves no money, like any refusal.
 */
public final class Bank implements AutoCloseable {
    private static final Logger LOGGER = LoggerFactory.getLogger(Bank.class);
    /** Each lost race means another server made progress, so this is only reached under extreme load. */
    private static final int MAX_ATTEMPTS = 100;

    private final Ledger ledger;
    private final AccountRules rules;
    private final Clock clock;
    private final Map<String, Currency> currencies = new HashMap<>();
    /** Written only while holding the lock on this bank. */
    private final ConcurrentHashMap<Holding, Long> balances;
    private final List<BankListener> listeners = new CopyOnWriteArrayList<>();
    private final ScheduledExecutorService syncer;
    /** Transactions undone since this bank started, so {@link #reverse} can check under the lock without reading the ledger. */
    private final Set<Long> reversed = new HashSet<>();
    /** The newest transaction when this bank started; {@link #reversed} knows every undo after it. */
    private final long startSeq;
    private long lastSeq;
    /** A transaction the ledger may or may not have saved. No payments until that's known. */
    private Transaction inDoubt;
    private long lastSyncError;
    /**
     * Shared ledger only: the storage failed and no read has worked since, so payments are refused
     * without trying it. Set under the lock or by the sync thread; read without the lock.
     */
    private volatile boolean storageDown;
    /** Held by {@link #sync()}, never by payments. */
    private final Object syncing = new Object();

    /** @throws IOException if the ledger can't be read; the economy must not run in that case */
    public Bank(Ledger ledger, AccountRules rules, Collection<Currency> currencies, Clock clock) throws IOException {
        this.ledger = ledger;
        this.rules = rules;
        this.clock = clock;
        for (Currency c : currencies) this.currencies.put(c.id(), c);
        Ledger.State state = ledger.load();
        this.balances = new ConcurrentHashMap<>(state.balances());
        this.lastSeq = state.seq();
        this.startSeq = state.seq();
        if (ledger.shared()) {
            syncer = Executors.newSingleThreadScheduledExecutor(r -> {
                Thread t = new Thread(r, "NeoEssentials-Bank-Sync");
                t.setDaemon(true);
                return t;
            });
            syncer.scheduleWithFixedDelay(this::sync, 1, 1, TimeUnit.SECONDS);
        } else {
            syncer = null;
        }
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

    /** An account's transactions, newest first. Reads storage, so keep it off the server thread. */
    public List<Transaction> history(AccountId account, int limit) throws IOException {
        return limit > 0 ? ledger.history(account, limit) : List.of();
    }

    /** The newest transaction this bank knows. */
    public synchronized long lastSeq() { return lastSeq; }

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

    /**
     * Whether payments are refused at once because the shared storage stopped answering. It
     * clears by itself once the sync thread can read the ledger again.
     */
    public boolean storageDown() { return storageDown; }

    public void addListener(BankListener listener) { listeners.add(listener); }
    public void removeListener(BankListener listener) { listeners.remove(listener); }

    // Changing.

    /** Opens an account, paying the opening balance (which may be zero) from the server. */
    public synchronized PaymentResult openAccount(AccountId account, Currency currency, long openingUnits, String by) {
        if (!currencies.containsKey(currency.id())) return new Rejected(Reason.UNKNOWN_CURRENCY, null);
        if (openingUnits < 0 || account.isSystem()) return new Rejected(Reason.INVALID_PAYMENT, account);
        Holding holding = new Holding(account, currency.id());
        return commit(() -> balances.containsKey(holding) ? new Rejected(Reason.ACCOUNT_EXISTS, account) : null,
            "account.open", by, "", 0, opening(Map.of(holding, openingUnits)));
    }

    public synchronized PaymentResult pay(Payment payment) {
        return pay(payment, Map.of());
    }

    /**
     * Makes a payment, first opening each holding of {@code openIfMissing} that doesn't exist yet
     * with its opening units, as an {@code account.open} transaction like {@link #openAccount}.
     * The payment is checked as if those holdings were open before anything is written, all under
     * the lock, so a refused payment opens nothing. Only the storage failing between an opening
     * and the payment, or another server sharing the ledger spending the payer's money in that
     * moment, can leave an opening behind.
     */
    public synchronized PaymentResult pay(Payment payment, Map<Holding, Long> openIfMissing) {
        PaymentResult result = tryPay(payment, openIfMissing);
        if (result instanceof Rejected why) {
            BankListener.Refusal refusal = new BankListener.Refusal(clock.instant(), payment.reason, payment.by, payment.note, payment.moves, why);
            tell(l -> l.refused(refusal));
        }
        return result;
    }

    private PaymentResult tryPay(Payment payment, Map<Holding, Long> openIfMissing) {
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
        for (Map.Entry<Holding, Long> o : openIfMissing.entrySet()) {
            if (!currencies.containsKey(o.getKey().currency())) return new Rejected(Reason.UNKNOWN_CURRENCY, null);
            if (o.getValue() < 0 || o.getKey().account().isSystem()) return new Rejected(Reason.INVALID_PAYMENT, o.getKey().account());
        }
        Map<Holding, Long> toOpen = missing(openIfMissing);
        if (!toOpen.isEmpty()) {
            Rejected problem = check(changes, toOpen);
            // Another server may have just paid or opened one of them; don't refuse on old news.
            if (problem != null && ledger.shared() && catchUpQuietly()) {
                toOpen = missing(openIfMissing);
                problem = check(changes, toOpen);
            }
            if (problem != null) return problem;
            Rejected notOpened = open(toOpen, payment.by);
            if (notOpened != null) return notOpened;
        }
        return commit(() -> check(changes), payment.reason, payment.by, payment.note, 0, changes);
    }

    private Map<Holding, Long> missing(Map<Holding, Long> holdings) {
        Map<Holding, Long> missing = new LinkedHashMap<>();
        holdings.forEach((holding, units) -> {
            if (!balances.containsKey(holding)) missing.put(holding, units);
        });
        return missing;
    }

    /** @return null once every holding is open, else why the payment can't go on */
    private Rejected open(Map<Holding, Long> toOpen, String by) {
        for (Map.Entry<Holding, Long> o : toOpen.entrySet()) {
            Holding holding = o.getKey();
            PaymentResult opened = commit(() -> balances.containsKey(holding) ? new Rejected(Reason.ACCOUNT_EXISTS, holding.account()) : null,
                "account.open", by, "", 0, opening(Map.of(holding, o.getValue())));
            // The payment was not made either way; the bank pauses until the doubt is settled.
            if (opened instanceof Unconfirmed) return new Rejected(Reason.STORAGE_FAILED, holding.account());
            // ACCOUNT_EXISTS: another server opened it first, which is just as good.
            if (opened instanceof Rejected no && no.why() != Reason.ACCOUNT_EXISTS) return no;
        }
        return null;
    }

    /**
     * What looking up a transaction for {@code /bank undo} found: the transaction, or why it can't
     * be undone. Exactly one of the two is set.
     */
    public record Reversal(Transaction original, Rejected refused) {
        /** What undoing it would change: every posting the other way. Empty when refused. */
        public Map<Holding, Long> changes() {
            Map<Holding, Long> changes = new LinkedHashMap<>();
            if (original != null) for (Posting p : original.postings()) changes.merge(p.holding(), Math.negateExact(p.change()), Math::addExact);
            changes.values().removeIf(change -> change == 0);
            return changes;
        }
    }

    /**
     * Undoes a transaction by paying everything back: {@link #findReversal} then
     * {@link #reverse(Transaction, String)}. Reads storage, so keep it off the server thread.
     */
    public PaymentResult reverse(long seq, String by) throws IOException {
        Reversal found = findReversal(seq);
        return found.refused() != null ? found.refused() : reverse(found.original(), by);
    }

    /**
     * Finds a transaction to undo and checks that it was not undone before. Reads the ledger
     * without holding the bank's lock, so payments go on meanwhile; keep it off the server thread.
     * An undo that lands after this read is caught by {@link #reverse(Transaction, String)}.
     */
    public Reversal findReversal(long seq) throws IOException {
        long known;
        synchronized (this) { known = lastSeq; }
        Transaction[] original = new Transaction[1];
        boolean[] undoneBefore = {false};
        if (seq >= 1 && seq <= known) {
            ledger.scan(tx -> {
                if (tx.reverses() == seq) undoneBefore[0] = true;
                if (tx.seq() == seq) original[0] = tx;
                return !undoneBefore[0] && tx.seq() > seq;
            });
        }
        if (undoneBefore[0]) return new Reversal(null, new Rejected(Reason.ALREADY_REVERSED, null));
        if (original[0] == null) return new Reversal(null, new Rejected(Reason.NO_SUCH_TRANSACTION, null));
        return new Reversal(original[0], null);
    }

    /**
     * Undoes a transaction found by {@link #findReversal}. It follows the normal rules, so it is
     * rejected if someone has already spent the money. Reads no storage: an undo since
     * {@link #findReversal} read the ledger is caught by {@link #reversed}, because every
     * transaction reaches {@link #apply(Transaction, boolean)} before this bank can append after it.
     */
    public synchronized PaymentResult reverse(Transaction original, String by) {
        long seq = original.seq();
        Map<Holding, Long> changes;
        try {
            changes = new Reversal(original, null).changes();
        } catch (ArithmeticException overflow) {
            return new Rejected(Reason.INVALID_PAYMENT, null);
        }
        if (changes.isEmpty()) return new Rejected(Reason.INVALID_PAYMENT, null);
        return commit(() -> reversed.contains(seq) ? new Rejected(Reason.ALREADY_REVERSED, null) : check(changes),
            "reversal", by, "Undo of #" + seq, seq, changes);
    }

    /**
     * Pays back a transaction this bank made or picked up since it started, such as a charge for
     * goods that then could not be handed over. Every posting is undone, as with {@link #reverse},
     * and the new transaction says which one it undoes, so neither this nor {@code /bank undo}
     * can pay it back twice. Unlike {@link #reverse} it reads no storage: every undo since the
     * start is known in memory. It follows the normal rules, so it is refused if the money was
     * spent since.
     *
     * @param original what {@link PaymentResult.Completed} returned
     * @param reason   what the refund is for, such as {@code kit.refund}
     * @return refused with {@code NO_SUCH_TRANSACTION} for a transaction from before this bank started
     */
    public synchronized PaymentResult refund(Transaction original, String reason, String by, String note) {
        Payment.checkReason(reason);
        long seq = original.seq();
        if (seq <= startSeq || seq > lastSeq) return new Rejected(Reason.NO_SUCH_TRANSACTION, null);
        Map<Holding, Long> changes = new LinkedHashMap<>();
        try {
            for (Posting p : original.postings()) changes.merge(p.holding(), Math.negateExact(p.change()), Math::addExact);
        } catch (ArithmeticException overflow) {
            return new Rejected(Reason.INVALID_PAYMENT, null);
        }
        changes.values().removeIf(change -> change == 0);
        if (changes.isEmpty()) return new Rejected(Reason.INVALID_PAYMENT, null);
        PaymentResult result = commit(() -> reversed.contains(seq) ? new Rejected(Reason.ALREADY_REVERSED, null) : check(changes),
            reason, by, note, seq, changes);
        if (result instanceof Rejected why) {
            BankListener.Refusal refusal = new BankListener.Refusal(clock.instant(), reason, by, note, moves(changes), why);
            tell(l -> l.refused(refusal));
        }
        return result;
    }

    /**
     * Balance changes as moves, for the refused records. They add up to zero in every currency, so
     * each currency's payers are paired with its receivers in order.
     */
    public static List<Payment.Move> moves(Map<Holding, Long> changes) {
        List<Payment.Move> moves = new ArrayList<>();
        Map<String, List<long[]>> payers = new LinkedHashMap<>(), receivers = new LinkedHashMap<>();
        List<Holding> holdings = new ArrayList<>(changes.keySet());
        for (int i = 0; i < holdings.size(); i++) {
            long change = changes.get(holdings.get(i));
            if (change == 0) continue;
            (change < 0 ? payers : receivers).computeIfAbsent(holdings.get(i).currency(), c -> new ArrayList<>())
                .add(new long[] {i, Math.abs(change)});
        }
        payers.forEach((currency, from) -> {
            List<long[]> to = receivers.getOrDefault(currency, List.of());
            for (int f = 0, t = 0; f < from.size() && t < to.size(); ) {
                long units = Math.min(from.get(f)[1], to.get(t)[1]);
                moves.add(new Payment.Move(holdings.get((int) from.get(f)[0]).account(), holdings.get((int) to.get(t)[0]).account(), currency, units));
                if ((from.get(f)[1] -= units) == 0) f++;
                if ((to.get(t)[1] -= units) == 0) t++;
            }
        });
        return moves;
    }

    /**
     * Brings in balances from the old economy, all in one transaction, so it can't stop halfway.
     * Limits don't apply: people keep what they had, even a negative balance. With a shared ledger,
     * when several servers start at once only one of them imports.
     *
     * @return false if the bank already has data, in which case nothing is imported
     */
    public synchronized boolean importOpeningBalances(Map<AccountId, Long> units, Currency currency, String note) throws IOException {
        if (units.isEmpty()) return false;
        Map<Holding, Long> opening = new LinkedHashMap<>();
        units.forEach((account, amount) -> opening.put(new Holding(account, currency.id()), amount));
        PaymentResult result = commit(() -> lastSeq > 0 ? new Rejected(Reason.ACCOUNT_EXISTS, null) : null,
            "account.import", "server", note, 0, opening(opening));
        if (result instanceof Rejected r && r.why() == Reason.ACCOUNT_EXISTS) return false;
        if (!result.ok()) throw new IOException("Could not write the imported balances to the ledger: " + result);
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
        return check(changes, Map.of());
    }

    /** @param assumed balances of holdings that don't exist yet, checked as if they did */
    private Rejected check(Map<Holding, Long> changes, Map<Holding, Long> assumed) {
        for (Map.Entry<Holding, Long> e : changes.entrySet()) {
            Holding holding = e.getKey();
            AccountId account = holding.account();
            long change = e.getValue();
            Long current = balances.get(holding);
            if (current == null) current = assumed.get(holding);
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

    /**
     * Checks and writes, retrying while other servers get there first. {@code check} runs again
     * after each catch-up, against the balances it brought.
     */
    private PaymentResult commit(Supplier<Rejected> check, String reason, String by, String note, long reverses, Map<Holding, Long> changes) {
        if (inDoubt != null) return new Rejected(Reason.STORAGE_FAILED, null);
        if (storageDown) return new Rejected(Reason.STORAGE_FAILED, null);
        List<Posting> postings = new ArrayList<>(changes.size());
        changes.forEach((holding, change) -> postings.add(new Posting(holding, change)));
        try {
            return attempts(check, reason, by, note, reverses, postings);
        } finally {
            // Harmless after a successful retry; needed when the retry was refused or never came.
            ledger.release();
        }
    }

    private PaymentResult attempts(Supplier<Rejected> check, String reason, String by, String note, long reverses, List<Posting> postings) {
        boolean caughtUp = false;
        for (int attempt = 1; ; attempt++) {
            Rejected problem = check.get();
            if (problem != null) {
                // Another server may have just paid this account; don't refuse on old news.
                if (!ledger.shared() || caughtUp || !catchUpQuietly()) return problem;
                caughtUp = true;
                continue;
            }
            Transaction tx = new Transaction(lastSeq + 1, clock.instant(), reason, by, note, reverses, postings);
            try {
                ledger.append(tx);
            } catch (Ledger.Conflict lostTheRace) {
                if (attempt < MAX_ATTEMPTS && catchUpQuietly()) continue;
                return storageFailed(lostTheRace);
            } catch (Ledger.InDoubt unknown) {
                inDoubt = tx;
                LOGGER.error("Transaction #{} may or may not have been saved. No payments until that is known.", tx.seq(), unknown);
                tell(l -> l.notice("Transaction #" + tx.seq() + " may or may not have been saved (" + unknown.getMessage()
                    + "). Payments are paused until the storage answers."));
                return new Unconfirmed(tx);
            } catch (IOException e) {
                return storageFailed(e);
            }
            apply(tx, true);
            if (ledger.checkpointDue()) saveCheckpoint();
            return new Completed(tx);
        }
    }

    private Rejected storageFailed(IOException e) {
        LOGGER.error("Payment refused, the ledger could not be written", e);
        tell(l -> l.notice("Payment refused, the ledger could not be written: " + e.getMessage()));
        markDown(e);
        return new Rejected(Reason.STORAGE_FAILED, null);
    }

    /**
     * Shared ledger only: when the storage can't be reached, refuse payments at once until a read
     * works again. Other failures (the storage answered with an error) don't count.
     */
    private void markDown(IOException cause) {
        if (!ledger.shared() || storageDown) return;
        if (!(cause instanceof Ledger.Unreachable || cause instanceof Ledger.InDoubt)) return;
        storageDown = true;
        String text = "The bank's storage is not answering (" + cause.getMessage() + "). Payments are refused at once"
            + " until it answers again, which is checked about every second.";
        LOGGER.error(text);
        tell(l -> l.notice(text));
    }

    /** After a read of the ledger worked. Must hold the lock. */
    private void markUp() {
        if (!storageDown) return;
        storageDown = false;
        String text = "The bank's storage answers again. Payments continue.";
        LOGGER.warn(text);
        tell(l -> l.notice(text));
    }

    /** @param here whether this server made it, or read it from another server's work */
    private void apply(Transaction tx, boolean here) {
        lastSeq = tx.seq();
        if (tx.reverses() != 0) reversed.add(tx.reverses());
        for (Posting p : tx.postings()) balances.merge(p.holding(), p.change(), Math::addExact);
        tell(l -> l.committed(tx, here));
    }

    /** Applies the transactions other servers added. Must hold the lock. False at once while the storage is down. */
    private boolean catchUpQuietly() {
        if (storageDown) return false;
        try {
            IOException[] gap = {null};
            ledger.readAfter(lastSeq, tx -> {
                if (tx.seq() != lastSeq + 1) {
                    gap[0] = new IOException("The ledger skips from #" + lastSeq + " to #" + tx.seq());
                    return false;
                }
                apply(tx, false);
                return true;
            });
            if (gap[0] != null) throw gap[0];
            return true;
        } catch (IOException e) {
            LOGGER.error("Could not read the transactions other servers added", e);
            markDown(e);
            return false;
        }
    }

    /**
     * Picks up other servers' transactions, settles a transaction in doubt, and finds out whether
     * the storage answers again. Runs on its own thread for a shared ledger. All reading happens
     * before taking the lock, so payments never wait for the storage here, also while it is down.
     */
    void sync() {
        // One sync at a time (the sync thread, or a test calling it), so a doubt is asked about and
        // settled by one of them. Payments never take this lock.
        synchronized (syncing) {
            syncOnce();
        }
    }

    private void syncOnce() {
        try {
            Transaction doubtful;
            long from;
            synchronized (this) {
                doubtful = inDoubt;
                from = lastSeq;
            }
            // Nothing is appended while a transaction is in doubt, so asking about it needs no lock.
            boolean saved = doubtful != null && ledger.arrived(doubtful);
            List<Transaction> newer = new ArrayList<>();
            ledger.readAfter(from, tx -> newer.add(tx) && newer.size() < 10_000);
            synchronized (this) {
                if (doubtful != null && inDoubt == doubtful) settleDoubt(doubtful, saved);
                for (Transaction tx : newer) {
                    if (tx.seq() == lastSeq + 1) apply(tx, false);
                }
                markUp();
            }
        } catch (IOException | RuntimeException e) {
            if (e instanceof IOException io) {
                synchronized (this) { markDown(io); }
            }
            long now = System.nanoTime();
            if (now - lastSyncError > TimeUnit.MINUTES.toNanos(1) || lastSyncError == 0) {
                lastSyncError = now;
                LOGGER.error("Could not read the transactions of other servers, will keep trying", e);
            }
        }
    }

    /** Must hold the lock. */
    private void settleDoubt(Transaction tx, boolean saved) {
        inDoubt = null;
        if (saved && tx.seq() == lastSeq + 1) apply(tx, true);
        String text = "Transaction #" + tx.seq() + " that was in doubt " + (saved ? "was saved after all" : "was not saved")
            + ". Payments continue.";
        LOGGER.warn(text);
        tell(l -> l.notice(text));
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

    @Override public void close() throws IOException {
        if (syncer != null) {
            syncer.shutdown();
            try {
                syncer.awaitTermination(10, TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
        synchronized (this) {
            ledger.close();
        }
    }
}
