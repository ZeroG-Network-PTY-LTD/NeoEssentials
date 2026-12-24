package com.zerog.neoessentials.bank;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.regex.Pattern;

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

    /** NeoEssentials' own reasons have no namespace; a mod's start with its mod id, as {@code mymod:quest.reward}. */
    private static final Pattern REASON = Pattern.compile("([a-z][a-z0-9_]{1,63}:)?[a-z0-9_]+(\\.[a-z0-9_]+)*");

    private Payment(String reason, String by) {
        checkReason(reason);
        this.reason = reason;
        this.by = Objects.requireNonNull(by);
    }

    public static Payment of(String reason, String by) { return new Payment(reason, by); }

    /** @throws IllegalArgumentException if this is not a reason code a payment may have */
    static void checkReason(String reason) {
        if (reason.length() > 128 || !REASON.matcher(reason).matches()) throw new IllegalArgumentException("Bad reason code: " + reason);
    }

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
