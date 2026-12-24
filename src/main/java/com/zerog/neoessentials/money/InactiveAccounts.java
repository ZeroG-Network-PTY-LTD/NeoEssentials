package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.AccountId;

import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Which player accounts to close for inactivity. Closing pays the balance back to the server as a
 * normal transaction ({@code account.close}), so it shows in the records and can be undone.
 */
final class InactiveAccounts {
    private InactiveAccounts() {}

    /**
     * Accounts that hold money (or owe it), belong to a player who is not online, and whose last
     * known activity is at least {@code days} ago. A player with no known activity is never
     * closed: missing data must not cost anyone their money.
     */
    static List<AccountId> due(Map<AccountId, Long> balances, Map<UUID, Long> lastActive, Set<UUID> online, Instant now, int days) {
        if (days <= 0) return List.of();
        long cutoff = now.minus(Duration.ofDays(days)).toEpochMilli();
        List<AccountId> due = new ArrayList<>();
        balances.forEach((account, units) -> {
            if (units == 0) return;
            UUID player = account.playerUuid().orElse(null);
            if (player == null || online.contains(player)) return;
            Long last = lastActive.get(player);
            if (last != null && last <= cutoff) due.add(account);
        });
        return due;
    }
}
