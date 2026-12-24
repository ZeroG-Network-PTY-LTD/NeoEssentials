package com.zerog.neoessentials.api.economy;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * A transaction in the bank's ledger, final and permanent. Only NeoEssentials makes these, so
 * components may be added in minor versions: read them through the accessors, never with record
 * patterns.
 *
 * @param number   its position in the ledger, from 1 without gaps
 * @param time     when the server that made it saved it, by that server's clock
 * @param reason   what it was for, with namespace, such as {@code neoessentials:shop.buy}
 * @param causedBy a player's UUID, a mod id, or a word such as {@code console} or {@code server}
 * @param note     free text, may be empty
 * @param reverses the transaction this one undoes ({@code /bank undo}), or 0
 * @param changes  every balance change; they add up to zero in each currency
 */
public record TransactionRecord(long number, Instant time, String reason, String causedBy, String note, long reverses,
                                List<BalanceChange> changes) {
    /** @param change positive when money came in */
    public record BalanceChange(AccountRef account, String currency, BigDecimal change) {}

    public TransactionRecord {
        changes = List.copyOf(changes);
    }

    /** Whether this player's account is one of the changes. */
    public boolean involves(UUID player) {
        for (BalanceChange c : changes) {
            if (c.account() instanceof AccountRef.Player p && p.uuid().equals(player)) return true;
        }
        return false;
    }
}
