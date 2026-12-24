package com.zerog.neoessentials.api.event;

import java.math.BigDecimal;

/**
 * Fired when a deposit is made to a player's account.
 * This event is cancellable: cancel it to veto the deposit.
 *
 * @deprecated Listen to {@link com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent}. This still fires.
 */
@Deprecated(since = "economy API 1.0.0")
public class EconomyDepositEvent extends EconomyEvent {
    public EconomyDepositEvent(java.util.UUID playerId, double amount) {
        super(playerId, amount);
    }
    public EconomyDepositEvent(java.util.UUID playerId, BigDecimal amount) {
        super(playerId, amount);
    }
}
