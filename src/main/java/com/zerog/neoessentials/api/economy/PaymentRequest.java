package com.zerog.neoessentials.api.economy;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

/**
 * A payment a mod asks for: one or more moves of money that happen together or not at all.
 * Immutable; make one with the short forms or with {@link #builder}.
 *
 * <pre>{@code
 * PaymentReason reason = PaymentReason.of("mymod", "lottery.win");
 * PaymentRequest request = PaymentRequest.builder(reason)
 *     .move(AccountRef.server(), AccountRef.player(winner), new BigDecimal("90"))
 *     .move(AccountRef.server(), AccountRef.tax(), new BigDecimal("10"))
 *     .note("Weekly draw")
 *     .build();
 * }</pre>
 *
 * Amounts are never rounded: an amount with more decimals than its currency allows is refused
 * when the payment is made ({@link Refusal#INVALID_AMOUNT}).
 */
public final class PaymentRequest {
    /** The most moves one payment may have. */
    public static final int MAX_MOVES = 32;
    /** The longest note, in characters. */
    public static final int MAX_NOTE = 500;

    /**
     * One move of money.
     *
     * @param currency a currency id, or null for the main currency
     */
    public record Move(AccountRef from, AccountRef to, String currency, BigDecimal amount) {}

    private final PaymentReason reason;
    private final List<Move> moves;
    private final String note;
    private final UUID causedBy;
    private final boolean openMissingAccounts;

    private PaymentRequest(Builder b) {
        this.reason = b.reason;
        this.moves = List.copyOf(b.moves);
        this.note = b.note;
        this.causedBy = b.causedBy;
        this.openMissingAccounts = b.openMissingAccounts;
    }

    /** From the server account to a player, such as a reward. Opens the player's account if needed. */
    public static PaymentRequest give(PaymentReason reason, UUID player, BigDecimal amount) {
        return builder(reason).move(AccountRef.server(), AccountRef.player(player), amount).openMissingAccounts().build();
    }

    /** From a player to the server account, such as a fee. */
    public static PaymentRequest charge(PaymentReason reason, UUID player, BigDecimal amount) {
        return builder(reason).move(AccountRef.player(player), AccountRef.server(), amount).causedBy(player).build();
    }

    /** From one player to another, without tax. */
    public static PaymentRequest transfer(PaymentReason reason, UUID from, UUID to, BigDecimal amount) {
        return builder(reason).move(AccountRef.player(from), AccountRef.player(to), amount).causedBy(from).build();
    }

    public static Builder builder(PaymentReason reason) { return new Builder(reason); }

    public PaymentReason reason() { return reason; }
    public List<Move> moves() { return moves; }
    /** Free text for people reading the records; may be empty. */
    public String note() { return note; }
    /** The player who caused the payment, if one did. Without one, the mod id is recorded as the cause. */
    public Optional<UUID> causedBy() { return Optional.ofNullable(causedBy); }
    /**
     * Whether players without an account get one (with the starting balance), and with it a
     * holding in each currency of the payment. Opened only if the payment then goes through.
     */
    public boolean openMissingAccounts() { return openMissingAccounts; }

    @Override public String toString() {
        return "PaymentRequest[" + reason + ", " + moves + (note.isEmpty() ? "" : ", note=" + note) + "]";
    }

    /** Collects a payment. Not thread safe; {@link #build} makes the immutable request. */
    public static final class Builder {
        private final PaymentReason reason;
        private final List<Move> moves = new ArrayList<>();
        private String note = "";
        private UUID causedBy;
        private boolean openMissingAccounts;

        private Builder(PaymentReason reason) {
            this.reason = Objects.requireNonNull(reason);
        }

        /** A move in the main currency. */
        public Builder move(AccountRef from, AccountRef to, BigDecimal amount) {
            return move(from, to, amount, null);
        }

        /**
         * A move in any currency of the bank. A player's holding in it is opened by their first
         * payment in it, if they have an account.
         *
         * @param currency a currency id, or null for the main currency
         */
        public Builder move(AccountRef from, AccountRef to, BigDecimal amount, String currency) {
            moves.add(new Move(Objects.requireNonNull(from), Objects.requireNonNull(to), currency, Objects.requireNonNull(amount)));
            return this;
        }

        /** Line breaks become spaces, as the records are one line per transaction. */
        public Builder note(String text) {
            note = Objects.requireNonNull(text).replaceAll("[\\r\\n\\u2028\\u2029]+", " ");
            return this;
        }

        /** The player who caused this payment, recorded as its cause. */
        public Builder causedBy(UUID player) {
            causedBy = Objects.requireNonNull(player);
            return this;
        }

        /**
         * Opens the account of every player in the payment who has none, with the starting
         * balance, as part of making it: a refused payment opens nothing.
         */
        public Builder openMissingAccounts() {
            openMissingAccounts = true;
            return this;
        }

        /**
         * @throws IllegalArgumentException with no moves, more than {@link #MAX_MOVES}, an amount
         *         of zero or less, a move from an account to itself, an {@link AccountRef.Other}
         *         account, a note over {@link #MAX_NOTE} characters, or a reason in the reserved
         *         namespace {@code neoessentials}
         */
        public PaymentRequest build() {
            if (reason.builtIn()) throw new IllegalArgumentException("The namespace neoessentials is reserved");
            if (moves.isEmpty()) throw new IllegalArgumentException("A payment needs at least one move");
            if (moves.size() > MAX_MOVES) throw new IllegalArgumentException("A payment has at most " + MAX_MOVES + " moves");
            if (note.length() > MAX_NOTE) throw new IllegalArgumentException("The note is longer than " + MAX_NOTE + " characters");
            for (Move m : moves) {
                if (m.amount().signum() <= 0) throw new IllegalArgumentException("An amount must be above zero: " + m.amount());
                if (m.from().equals(m.to())) throw new IllegalArgumentException("A move from an account to itself: " + m.from());
                if (m.from() instanceof AccountRef.Other || m.to() instanceof AccountRef.Other) {
                    throw new IllegalArgumentException("Payments can't use accounts of the type Other");
                }
            }
            return new PaymentRequest(this);
        }
    }
}
