package com.zerog.neoessentials.api.economy.event;

import com.zerog.neoessentials.api.economy.TransactionRecord;
import net.neoforged.bus.api.Event;

/**
 * A transaction is final. Fired on {@code NeoForge.EVENT_BUS}, on the server thread, once per
 * transaction and in ledger order, for everything committed while the economy runs: payments,
 * account openings, {@code /bank undo}, a payment that was unconfirmed and turned out saved, and
 * transactions of other servers sharing the database. Not for the one-time import of old balances.
 *
 * <p>Not cancellable: the money has moved. It fires right after the payment, before the feature
 * that paid hands over its goods, so keep listeners quick. A listener that throws is logged and
 * changes nothing, but NeoForge's bus stops posting at it, so the listeners after it miss that
 * transaction: catch your own exceptions. Don't move the goods of the trade that paid; the
 * feature hands them over after this event. Payments made in a listener are delivered as their
 * own events afterwards.
 */
public class TransactionCommittedEvent extends Event {
    /** Which server made the transaction. */
    public enum Origin { THIS_SERVER, OTHER_SERVER }

    private final TransactionRecord transaction;
    private final Origin origin;

    /** Made by NeoEssentials. */
    public TransactionCommittedEvent(TransactionRecord transaction, Origin origin) {
        this.transaction = transaction;
        this.origin = origin;
    }

    public TransactionRecord transaction() { return transaction; }
    public Origin origin() { return origin; }
}
