package com.zerog.neoessentials.api.economy.event;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.TransactionRecord.BalanceChange;
import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * A payment is about to be made. Cancel it to refuse it: then nothing changes, and the refusal is
 * written to the bank's refused records with your message. A mod that paid through this API gets
 * {@link com.zerog.neoessentials.api.economy.Refusal#CANCELLED} with your message. NeoEssentials'
 * own features (pay, shops, auction, crates) show the player their general "cancelled" text, not
 * your message; to tell the player why, send it yourself.
 *
 * <p>Fired on {@code NeoForge.EVENT_BUS}, always on the server thread, for every payment:
 * NeoEssentials' own (pay, sell, shops, auction, crates, kits, {@code /eco}, {@code /bank undo},
 * the dashboard), every payment of this API, and payments through Vault and the old
 * {@code EconomyService} and {@code EconomyAPI}. A payment asked for on another thread waits for
 * the server thread to run it, up to 10 seconds; if the server thread does not get to it in time,
 * it is refused and nothing changes. Account openings have their own {@link AccountOpeningEvent}.
 * Not fired for refunds NeoEssentials makes when it can't hand over what was paid for (no mod
 * may stop those), imports, or other servers' transactions (they were checked on the server that
 * made them).
 *
 * <p>Read only. A listener that throws counts as a cancel. Making a payment inside a listener
 * throws {@link IllegalStateException}. The bank may still refuse the payment after this event,
 * for example for missing funds; {@link TransactionCommittedEvent} says what really happened.
 */
public class PaymentAttemptEvent extends Event implements ICancellableEvent {
    private final String reason;
    private final String causedBy;
    private final String note;
    private final List<PaymentRequest.Move> moves;
    private final long reverses;
    private String message = "";

    /**
     * Made by NeoEssentials.
     *
     * @param moves with their currency always filled in
     */
    public PaymentAttemptEvent(String reason, String causedBy, String note, List<PaymentRequest.Move> moves) {
        this(reason, causedBy, note, moves, 0);
    }

    /**
     * Made by NeoEssentials.
     *
     * @param moves    with their currency always filled in
     * @param reverses the transaction this payment undoes, or 0
     */
    public PaymentAttemptEvent(String reason, String causedBy, String note, List<PaymentRequest.Move> moves, long reverses) {
        this.reason = reason;
        this.causedBy = causedBy;
        this.note = note;
        this.moves = List.copyOf(moves);
        this.reverses = reverses;
    }

    /** What the payment is for, with namespace, such as {@code neoessentials:shop.buy}. */
    public String reason() { return reason; }
    /** A player's UUID, a mod id, or a word such as {@code console}. */
    public String causedBy() { return causedBy; }
    public String note() { return note; }
    public List<PaymentRequest.Move> moves() { return moves; }

    /**
     * The transaction this payment undoes, for {@code /bank undo} (reason
     * {@code neoessentials:reversal}); 0 for every other payment.
     */
    public long reverses() { return reverses; }

    /** What the payment would change: one entry per account and currency, in the order they appear. */
    public List<BalanceChange> changes() {
        Map<List<Object>, BigDecimal> sums = new LinkedHashMap<>();
        for (PaymentRequest.Move m : moves) {
            sums.merge(List.of(m.from(), m.currency()), m.amount().negate(), BigDecimal::add);
            sums.merge(List.of(m.to(), m.currency()), m.amount(), BigDecimal::add);
        }
        List<BalanceChange> changes = new ArrayList<>();
        sums.forEach((key, sum) -> changes.add(new BalanceChange((AccountRef) key.get(0), (String) key.get(1), sum)));
        return changes;
    }

    /** Whether this player's account pays or receives in this payment. */
    public boolean involves(UUID player) {
        for (PaymentRequest.Move m : moves) {
            if (isPlayer(m.from(), player) || isPlayer(m.to(), player)) return true;
        }
        return false;
    }

    /**
     * Refuses the payment. {@code message} goes to the refused records and, for a payment made
     * through this API, to the mod that made it.
     */
    public void cancel(String message) {
        this.message = message == null ? "" : message;
        setCanceled(true);
    }

    /** The message given to {@link #cancel}, or empty. */
    public String cancelMessage() { return message; }

    private static boolean isPlayer(AccountRef account, UUID player) {
        return account instanceof AccountRef.Player p && p.uuid().equals(player);
    }
}
