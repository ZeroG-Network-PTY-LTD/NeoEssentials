package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.bank.Holding;
import com.zerog.neoessentials.bank.Ledger;
import com.zerog.neoessentials.bank.Transaction;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Predicate;

/** One ledger in memory that several banks share, as servers share a MySQL database. */
final class SharedMemoryLedger {
    private final List<Transaction> transactions = new ArrayList<>();

    /** What one server sees. */
    Ledger forServer() {
        return new Ledger() {
            @Override public State load() {
                synchronized (transactions) {
                    Map<Holding, Long> balances = new HashMap<>();
                    for (Transaction tx : transactions) {
                        for (Transaction.Posting p : tx.postings()) balances.merge(p.holding(), p.change(), Math::addExact);
                    }
                    return new State(transactions.size(), balances);
                }
            }

            @Override public void append(Transaction tx) throws Conflict {
                synchronized (transactions) {
                    if (tx.seq() != transactions.size() + 1) throw new Conflict(tx.seq());
                    transactions.add(tx);
                }
            }

            @Override public boolean checkpointDue() { return false; }
            @Override public void checkpoint(State state) {}

            @Override public void scan(Predicate<Transaction> visitor) {
                List<Transaction> copy;
                synchronized (transactions) { copy = new ArrayList<>(transactions); }
                for (int i = copy.size() - 1; i >= 0; i--) if (!visitor.test(copy.get(i))) return;
            }

            @Override public void readAfter(long seq, Predicate<Transaction> visitor) {
                List<Transaction> copy;
                synchronized (transactions) { copy = new ArrayList<>(transactions); }
                for (Transaction tx : copy) if (tx.seq() > seq && !visitor.test(tx)) return;
            }

            @Override public boolean shared() { return true; }
            @Override public void close() {}
        };
    }
}
