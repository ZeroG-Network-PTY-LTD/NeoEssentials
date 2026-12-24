package com.zerog.neoessentials.bank;

import java.time.Instant;
import java.util.List;

/**
 * Told about what the bank does, for logs and events. Called while the bank is locked, so it must
 * only hand the news on (to a queue, another thread) and return. Never wait or do I/O here.
 * A listener that throws is logged and ignored: it can't stop or undo a payment.
 */
public interface BankListener {
    /** A transaction is final. Called once per transaction, in ledger order, also for other servers' ones. */
    default void committed(Transaction transaction) {}

    /**
     * Like {@link #committed(Transaction)}, saying where it came from.
     *
     * @param here true if this server made it (also once an unconfirmed one turns out saved),
     *             false if it was read from a ledger other servers share
     */
    default void committed(Transaction transaction, boolean here) { committed(transaction); }

    /** A payment was refused and changed nothing. */
    default void refused(Refusal refusal) {}

    /** Something an admin may want to know: a checkpoint, a storage problem. */
    default void notice(String text) {}

    /** A copy of the refused payment, so later changes to the {@link Payment} don't matter. */
    record Refusal(Instant time, String reason, String by, String note, List<Payment.Move> moves, PaymentResult.Rejected why) {
        public Refusal { moves = List.copyOf(moves); }
    }
}
