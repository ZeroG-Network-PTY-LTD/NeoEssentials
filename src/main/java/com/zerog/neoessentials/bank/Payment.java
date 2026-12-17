package com.zerog.neoessentials.bank;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * A request to move money. One payment can have several moves (price to the seller, tax to the
 * server) and either all of them happen or none do.
 *
 * <p>Every move has a source and a destination, so a payment can't create or destroy money by mistake.
 */
public final class Payment {
    public record Move(AccountId from, AccountId to, String currency, long units) {}

    final String reason;
    final String by;
    final List<Move> moves = new ArrayList<>();
    String note = "";

    private Payment(String reason, String by) {
        if (!reason.matches("[a-z0-9_]+(\\.[a-z0-9_]+)*")) throw new IllegalArgumentException("Bad reason code: " + reason);
        this.reason = reason;
        this.by = Objects.requireNonNull(by);
    }

    public static Payment of(String reason, String by) { return new Payment(reason, by); }

    public Payment move(AccountId from, AccountId to, Currency currency, long units) {
        moves.add(new Move(Objects.requireNonNull(from), Objects.requireNonNull(to), currency.id(), units));
        return this;
    }

    public Payment note(String text) {
        note = Objects.requireNonNull(text);
        return this;
    }

    public String reason() { return reason; }
    public String by() { return by; }
    public String note() { return note; }
    public List<Move> moves() { return List.copyOf(moves); }
}
