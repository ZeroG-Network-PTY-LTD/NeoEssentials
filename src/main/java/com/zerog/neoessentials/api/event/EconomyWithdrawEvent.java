package com.zerog.neoessentials.api.event;

import java.math.BigDecimal;

/**
 * Fired when a withdrawal is made from a player's account.
 * This event is cancellable: cancel it to veto the withdrawal.
 *
 * @deprecated Listen to {@link com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent}. This still fires.
 */
@Deprecated(since = "economy API 1.0.0")
public class EconomyWithdrawEvent extends EconomyEvent {
    public EconomyWithdrawEvent(java.util.UUID playerId, double amount) {
        super(playerId, amount);
    }
    public EconomyWithdrawEvent(java.util.UUID playerId, BigDecimal amount) {
        super(playerId, amount);
    }
}
