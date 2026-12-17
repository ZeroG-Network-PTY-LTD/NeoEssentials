package com.example.neoessentialsexample;

import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;

/** Listeners for the payment events. Both run on the server thread. */
final class PaymentListeners {
    /** Payments whose note contains this are refused by this add-on, to show a cancel. */
    static final String BLOCK_MARKER = "blocked-by-example";

    private PaymentListeners() {}

    /** After-event: the money has moved. Only looks; to make up for something, make a new payment. */
    static void logTransaction(TransactionCommittedEvent event) {
        TransactionRecord tx = event.transaction();
        StringBuilder changes = new StringBuilder();
        for (TransactionRecord.BalanceChange c : tx.changes()) {
            if (!changes.isEmpty()) changes.append(", ");
            changes.append(c.account()).append(' ').append(c.change().toPlainString()).append(' ').append(c.currency());
        }
        ExampleAddon.LOGGER.info("[example] tx #{} {} by {} from {}{}: {}", tx.number(), tx.reason(), tx.causedBy(),
            event.origin(), tx.note().isEmpty() ? "" : " note=\"" + tx.note() + "\"", changes);
    }

    /**
     * Before-event, the one case this add-on cancels: any payment, from any mod or NeoEssentials
     * itself, whose note contains {@link #BLOCK_MARKER}. Cancelling leaves every balance as it was.
     */
    static void blockMarkedPayments(PaymentAttemptEvent event) {
        if (event.note().contains(BLOCK_MARKER)) {
            ExampleAddon.LOGGER.info("[example] cancelled {} because its note contains {}", event.reason(), BLOCK_MARKER);
            event.cancel("The example add-on blocks payments marked " + BLOCK_MARKER + ".");
        }
    }
}
