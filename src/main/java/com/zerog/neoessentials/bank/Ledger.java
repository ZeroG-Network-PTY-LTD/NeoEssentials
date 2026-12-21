package com.zerog.neoessentials.bank;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** Permanent storage for transactions. The ledger is the truth; balances are worked out from it. */
public interface Ledger extends AutoCloseable {
    /** Balances as they were right after transaction {@code seq}. */
    record State(long seq, Map<Holding, Long> balances) {}

    /** Thrown by {@link #append}: another server already wrote this transaction number. Nothing was written. */
    class Conflict extends IOException {
        public Conflict(long seq) { super("Another server already wrote transaction #" + seq); }
    }

    /** Thrown by {@link #append}: the storage stopped answering while saving, so it's unknown whether it was saved. */
    class InDoubt extends IOException {
        public InDoubt(String message, Throwable cause) { super(message, cause); }
    }

    /**
     * The storage could not be reached at all, such as a database that is down. Nothing was read or
     * written. A shared ledger's bank then refuses payments at once until a read works again.
     */
    class Unreachable extends IOException {
        public Unreachable(String message, Throwable cause) { super(message, cause); }
    }

    /** Reads the current state. Called once, before anything else. */
    State load() throws IOException;

    /**
     * Records a transaction, which must be the one right after the newest in the ledger. If this
     * throws, the transaction is not in the ledger, except for {@link InDoubt}.
     */
    void append(Transaction transaction) throws IOException;

    /**
     * Called when the bank stops after a {@link Conflict} without appending again. A shared ledger
     * may hold the next turn for this server after a conflict, and lets it go here.
     */
    default void release() {}

    /** Whether enough has been appended that {@link #checkpoint} is worth calling. */
    boolean checkpointDue();

    /** Saves the state so the next {@link #load} doesn't have to replay the whole ledger. */
    void checkpoint(State state) throws IOException;

    /** Walks the ledger from newest to oldest until the visitor returns false. */
    void scan(Predicate<Transaction> visitor) throws IOException;

    /** Walks the transactions after {@code seq}, oldest first, until the visitor returns false. */
    void readAfter(long seq, Predicate<Transaction> visitor) throws IOException;

    /** An account's transactions, newest first. */
    default List<Transaction> history(AccountId account, int limit) throws IOException {
        List<Transaction> found = new ArrayList<>();
        scan(tx -> {
            if (tx.touches(account)) found.add(tx);
            return found.size() < limit;
        });
        return found;
    }

    /** Whether other servers append to this ledger too. */
    default boolean shared() { return false; }

    /** After {@link InDoubt}: whether that transaction was saved after all. Throws {@link InDoubt} while still unknown. */
    default boolean arrived(Transaction transaction) throws IOException {
        throw new IllegalStateException("This ledger never leaves a transaction in doubt");
    }

    @Override void close() throws IOException;
}
