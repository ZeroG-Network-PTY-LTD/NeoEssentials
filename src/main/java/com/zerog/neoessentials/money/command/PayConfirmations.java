package com.zerog.neoessentials.money.command;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /pay}'s confirmations for players who turned them on with {@code /payconfirmtoggle}: the
 * first {@code /pay} only asks, and the same {@code /pay} again (same player, same amount) within
 * {@link #WINDOW} pays. Anything else asks again. Kept in memory: a restart forgets an unanswered
 * question, which only means asking again.
 */
final class PayConfirmations {
    static final Duration WINDOW = Duration.ofSeconds(30);

    private record Asked(UUID to, long units, Instant until) {}

    private final Map<UUID, Asked> asked = new ConcurrentHashMap<>();
    private final Clock clock;

    PayConfirmations(Clock clock) { this.clock = clock; }

    /**
     * Whether {@code /pay} may pay now. Without confirmation always; with it, only when this is the
     * repeat of the {@code /pay} the sender was just asked about. Otherwise it remembers this one,
     * and the caller asks the sender to repeat it.
     *
     * @param confirm the sender's {@code /payconfirmtoggle} setting
     */
    boolean mayPay(boolean confirm, UUID sender, UUID to, long units) {
        Asked before = asked.remove(sender);
        if (!confirm) return true;
        Instant now = clock.instant();
        if (before != null && before.to().equals(to) && before.units() == units && now.isBefore(before.until())) return true;
        asked.put(sender, new Asked(to, units, now.plus(WINDOW)));
        return false;
    }
}
