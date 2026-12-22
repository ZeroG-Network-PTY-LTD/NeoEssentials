package com.example.neoessentialsexample;

import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.api.economy.auction.AuctionEvent;
import com.zerog.neoessentials.api.economy.event.AccountOpeningEvent;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.api.economy.sell.SellEvent;
import net.minecraft.world.item.ItemStack;

/** Listeners for the economy events. All run on the server thread. */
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
        if (event.reverses() != 0) {
            // A /bank undo: an admin's decision, so this add-on only looks.
            ExampleAddon.LOGGER.info("[example] payment {} undoes #{}", event.reason(), event.reverses());
            return;
        }
        if (event.note().contains(BLOCK_MARKER)) {
            ExampleAddon.LOGGER.info("[example] cancelled {} because its note contains {}", event.reason(), BLOCK_MARKER);
            event.cancel("The example add-on blocks payments marked " + BLOCK_MARKER + ".");
        }
    }

    /**
     * Before-event: an account is about to open. Only looks. A mod that wants to keep some players
     * out of the economy would call {@code event.cancel(...)} here; for a payment that opens the
     * account ({@code forPayment()}), that refuses the payment too.
     */
    static void logAccountOpening(AccountOpeningEvent event) {
        ExampleAddon.LOGGER.info("[example] opening an account for {} with {} {} (for a payment: {})", event.player(),
            event.startingBalance().toPlainString(), event.currency(), event.forPayment());
    }

    /** Before-event: a seller is about to take a listing back. Only looks. */
    static void logAuctionCancel(AuctionEvent.Cancelling event) {
        ExampleAddon.LOGGER.info("[example] auction lot {} is being taken back by {}{}", event.lot().lotId(),
            event.seller().getGameProfile().getName(), event.toBox() ? " (to the collection box)" : "");
    }

    /** After-event: /sell took the items and paid. */
    static void logSale(SellEvent.Post event) {
        StringBuilder items = new StringBuilder();
        for (ItemStack item : event.items()) {
            if (!items.isEmpty()) items.append(", ");
            items.append(item.getCount()).append("x ").append(item.getItem());
        }
        ExampleAddon.LOGGER.info("[example] sold {} for {}, transaction #{}", items, event.price().toPlainString(), event.transaction());
    }
}
