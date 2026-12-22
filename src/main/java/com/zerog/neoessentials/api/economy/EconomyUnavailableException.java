package com.zerog.neoessentials.api.economy;

/**
 * The future of {@link EconomyApi#history} or {@link EconomyApi#transaction} failed because the
 * economy is off, or stopped before it was done. Payments are refused with
 * {@link Refusal#ECONOMY_OFF} instead.
 */
public final class EconomyUnavailableException extends RuntimeException {
    public EconomyUnavailableException(String message) {
        super(message);
    }
}
