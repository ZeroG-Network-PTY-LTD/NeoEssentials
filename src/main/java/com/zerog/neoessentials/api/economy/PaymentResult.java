package com.zerog.neoessentials.api.economy;

import java.util.Objects;
import java.util.Optional;

/**
 * The outcome of a payment. Match on the type with {@code instanceof}, never with record patterns,
 * so new components in later versions don't break a mod.
 *
 * <pre>{@code
 * PaymentResult result = economy.payNow(request);
 * if (result instanceof PaymentResult.Completed done) {
 *     handOverTheGoods();                 // only now
 * } else if (result instanceof PaymentResult.Refused refused) {
 *     player.sendSystemMessage(Component.literal(refused.message()));
 * }                                       // Unconfirmed: hand over nothing, refund nothing
 * }</pre>
 */
public sealed interface PaymentResult {
    /** The payment happened. @param transaction its number in the bank's ledger */
    record Completed(long transaction) implements PaymentResult {}

    /**
     * Nothing changed.
     *
     * @param account the account that caused the refusal, if it was about one
     * @param message why, for people; for {@link Refusal#CANCELLED} the cancelling mod's message
     */
    record Refused(Refusal refusal, Optional<AccountRef> account, String message) implements PaymentResult {
        public Refused {
            Objects.requireNonNull(refusal);
            Objects.requireNonNull(account);
            Objects.requireNonNull(message);
        }
    }

    /**
     * The database stopped answering while saving the payment, so it may or may not have happened.
     * Hand over nothing and refund nothing. If it turns out saved, a
     * {@link com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent} with this number
     * fires later.
     */
    record Unconfirmed(long transaction) implements PaymentResult {}

    /** Whether the payment happened. */
    default boolean ok() { return this instanceof Completed; }
}
