package com.zerog.neoessentials.bank;

/** The outcome of a payment. Rejected always means nothing changed. */
public sealed interface PaymentResult {
    record Completed(Transaction transaction) implements PaymentResult {}

    /** @param account the account that caused the rejection, or null if it wasn't about one account */
    record Rejected(Reason why, AccountId account) implements PaymentResult {}

    enum Reason {
        /** No moves, an amount of zero or less, or paying yourself. */
        INVALID_PAYMENT,
        UNKNOWN_CURRENCY,
        NO_ACCOUNT,
        ACCOUNT_EXISTS,
        INSUFFICIENT_FUNDS,
        ABOVE_MAXIMUM,
        NO_SUCH_TRANSACTION,
        ALREADY_REVERSED,
        /** The ledger could not be written, for example because the disk is full. */
        STORAGE_FAILED
    }

    default boolean ok() { return this instanceof Completed; }
}
