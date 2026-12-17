package com.zerog.neoessentials.bank;

import java.io.IOException;
import java.util.Map;
import java.util.function.Predicate;

/** Permanent storage for transactions. The ledger is the truth; balances are worked out from it. */
public interface Ledger extends AutoCloseable {
    /** Balances as they were right after transaction {@code seq}. */
    record State(long seq, Map<Holding, Long> balances) {}

    /** Reads the current state. Called once, before anything else. */
    State load() throws IOException;

    /** Records a transaction. If this throws, the transaction is not in the ledger. */
    void append(Transaction transaction) throws IOException;

    /** Whether enough has been appended that {@link #checkpoint} is worth calling. */
    boolean checkpointDue();

    /** Saves the state so the next {@link #load} doesn't have to replay the whole ledger. */
    void checkpoint(State state) throws IOException;

    /** Walks the ledger from newest to oldest until the visitor returns false. */
    void scan(Predicate<Transaction> visitor) throws IOException;

    /** Walks the transactions after {@code seq}, oldest first, until the visitor returns false. */
    void readAfter(long seq, Predicate<Transaction> visitor) throws IOException;

    @Override void close() throws IOException;
}
