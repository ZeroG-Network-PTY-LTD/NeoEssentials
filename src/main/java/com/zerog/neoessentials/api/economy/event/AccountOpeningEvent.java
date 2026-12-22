package com.zerog.neoessentials.api.economy.event;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.ICancellableEvent;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A player's account is about to be opened, with the starting balance from {@code bank.json}.
 * Cancel it to keep the player without an account: then nothing changes, and the player can't
 * pay or be paid until an account opens later (at the next join, for example).
 *
 * <p>Fired on {@code NeoForge.EVENT_BUS}, on the server thread, for every account opening: at a
 * player's first join, by {@code /balance} and {@code /eco}, through Vault or the old APIs, and
 * when a payment opens a missing account ({@link #forPayment()}). Openings asked for on another
 * thread wait for the server thread, like payments do. Not fired for the one-time import of old
 * balances or for accounts other servers on a shared database opened.
 *
 * <p>When the opening is part of a payment, this fires before that payment's
 * {@link PaymentAttemptEvent}, and cancelling it refuses the whole payment with
 * {@code CANCELLED}. If a later check refuses the payment, the account is not opened either.
 *
 * <p>Read only. A listener that throws counts as a cancel. Making a payment inside a listener
 * throws {@link IllegalStateException}.
 */
public class AccountOpeningEvent extends Event implements ICancellableEvent {
    private final UUID player;
    private final String currency;
    private final BigDecimal startingBalance;
    private final String causedBy;
    private final boolean forPayment;
    private String message = "";

    /** Made by NeoEssentials. */
    public AccountOpeningEvent(UUID player, String currency, BigDecimal startingBalance, String causedBy, boolean forPayment) {
        this.player = player;
        this.currency = currency;
        this.startingBalance = startingBalance;
        this.causedBy = causedBy;
        this.forPayment = forPayment;
    }

    /** Whose account. */
    public UUID player() { return player; }
    /** The main currency's id: an account is a holding in it. */
    public String currency() { return currency; }
    /** What the account starts with. */
    public BigDecimal startingBalance() { return startingBalance; }
    /** A player's UUID, a mod id, or a word such as {@code console} or {@code vault}. */
    public String causedBy() { return causedBy; }
    /** True when the account opens as part of a payment; cancelling then refuses the payment. */
    public boolean forPayment() { return forPayment; }

    /** Refuses the opening. {@code message} goes to the log and, for a payment, to the refused records. */
    public void cancel(String message) {
        this.message = message == null ? "" : message;
        setCanceled(true);
    }

    /** The message given to {@link #cancel}, or empty. */
    public String cancelMessage() { return message; }
}
