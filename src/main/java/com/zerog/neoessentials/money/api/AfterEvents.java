package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.bank.BankListener;
import com.zerog.neoessentials.bank.Transaction;
import net.neoforged.bus.api.IEventBus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.function.Function;

/**
 * Hands committed transactions to {@link TransactionCommittedEvent} listeners on the server thread.
 *
 * <p>The bank tells its listeners while it is locked, and other servers' transactions arrive on
 * the bank's sync thread, so this only queues there. {@link #drain} posts the events: at the end of
 * every payment made on the server thread, at every tick, and when the economy stops. Never through
 * {@code MinecraftServer.execute}: on the server thread that runs the task at once, still under the
 * bank's lock.
 */
public final class AfterEvents implements BankListener {
    private static final Logger LOGGER = LoggerFactory.getLogger(AfterEvents.class);

    private record Item(Transaction transaction, boolean here) {}

    private final Queue<Item> queue = new ConcurrentLinkedQueue<>();
    private final IEventBus bus;
    private final Function<Transaction, TransactionRecord> convert;
    private final Runnable changed;
    /** Only touched on the server thread. */
    private boolean draining;

    /** @param changed runs once per drain that posted anything, such as a leaderboard refresh */
    public AfterEvents(IEventBus bus, Function<Transaction, TransactionRecord> convert, Runnable changed) {
        this.bus = bus;
        this.convert = convert;
        this.changed = changed;
    }

    @Override public void committed(Transaction transaction, boolean here) {
        queue.add(new Item(transaction, here));
    }

    /**
     * Posts everything queued, in ledger order. On the server thread only. A payment made by a
     * listener queues its own event, which this same loop posts afterwards, without recursion.
     */
    public void drain() {
        if (draining) return;
        draining = true;
        try {
            boolean any = false;
            for (Item item; (item = queue.poll()) != null; ) {
                any = true;
                post(item);
            }
            if (any) {
                try {
                    changed.run();
                } catch (Throwable t) {
                    ApiEvents.rethrowIfFatal(t);
                    LOGGER.debug("Could not run the follow-up of committed transactions", t);
                }
            }
        } finally {
            draining = false;
        }
    }

    private void post(Item item) {
        TransactionRecord record;
        try {
            record = convert.apply(item.transaction());
        } catch (Throwable t) {
            ApiEvents.rethrowIfFatal(t);
            LOGGER.error("Could not describe transaction #{} for the API", item.transaction().seq(), t);
            return;
        }
        ApiEvents.after(bus, new TransactionCommittedEvent(record,
            item.here() ? TransactionCommittedEvent.Origin.THIS_SERVER : TransactionCommittedEvent.Origin.OTHER_SERVER));
    }

    /** How many wait to be posted. */
    public int queued() { return queue.size(); }
}
