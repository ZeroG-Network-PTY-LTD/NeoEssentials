package com.zerog.neoessentials.money.command;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * {@code /pay}'s open questions, for players who get asked before paying ({@code /payconfirmtoggle},
 * or {@code bank.json}'s {@code pay.confirm}). The first {@code /pay} only asks. It is paid by
 * {@code /pay confirm} (the Confirm button) or by the same {@code /pay} again (same player, same
 * amount) while the question is open; {@code /pay cancel} drops it. Anything else asks again.
 * Kept in memory: a restart forgets an open question, which only means asking again.
 */
final class PayConfirmations {
    /** What the sender was asked about. {@code name} is what they typed, so confirming runs the same /pay. */
    record Asked(UUID to, String name, long units, Instant until) {}

    private final Map<UUID, Asked> asked = new ConcurrentHashMap<>();
    private final Clock clock;

    PayConfirmations(Clock clock) { this.clock = clock; }

    /**
     * Whether {@code /pay} may pay now. Without a question always; with one, only when this is the
     * repeat of the {@code /pay} the sender was just asked about. Otherwise it remembers this one
     * for {@code window}, and the caller asks the sender to confirm it.
     *
     * @param ask whether this payment needs confirming (the sender's setting and the amount)
     */
    boolean mayPay(boolean ask, UUID sender, UUID to, String name, long units, Duration window) {
        Asked before = asked.remove(sender);
        if (!ask) return true;
        Instant now = clock.instant();
        if (before != null && before.to().equals(to) && before.units() == units && now.isBefore(before.until())) return true;
        asked.put(sender, new Asked(to, name, units, now.plus(window)));
        return false;
    }

    /** Takes the sender's open question for {@code /pay confirm}; empty if there is none or it ran out. */
    Optional<Asked> take(UUID sender) {
        Asked before = asked.remove(sender);
        return before != null && clock.instant().isBefore(before.until()) ? Optional.of(before) : Optional.empty();
    }

    /** Drops the sender's open question. True if there was one still open. */
    boolean cancel(UUID sender) { return take(sender).isPresent(); }
}
