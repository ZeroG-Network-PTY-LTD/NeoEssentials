package com.zerog.neoessentials.api.economy;

/** A future of {@link EconomyApi} failed because the economy is off, or stopped before it was done. */
public final class EconomyUnavailableException extends RuntimeException {
    public EconomyUnavailableException(String message) {
        super(message);
    }
}
