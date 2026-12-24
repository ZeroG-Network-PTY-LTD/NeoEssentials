package com.zerog.neoessentials.api.economy;

/**
 * Why a payment was refused. More constants may come in minor versions, so a {@code switch} over
 * this needs a {@code default}.
 */
public enum Refusal {
    /** The economy is off; {@link EconomyApi#unavailableReason()} says why. */
    ECONOMY_OFF,
    /** More decimals than the currency allows, or too large for the bank. Amounts are never rounded. */
    INVALID_AMOUNT,
    UNKNOWN_CURRENCY,
    /** A player in the payment has no account and the request did not ask to open one. */
    NO_ACCOUNT,
    INSUFFICIENT_FUNDS,
    /** A player would go above the maximum balance. */
    ABOVE_MAXIMUM,
    /** A mod cancelled it in {@link com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent}, or a legacy economy event. */
    CANCELLED,
    /** The ledger could not be written. */
    STORAGE_FAILED,
    /** Anything else; the message says what. */
    OTHER
}
