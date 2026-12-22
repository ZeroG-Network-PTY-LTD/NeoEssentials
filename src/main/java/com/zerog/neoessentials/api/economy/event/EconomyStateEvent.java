package com.zerog.neoessentials.api.economy.event;

import net.neoforged.bus.api.Event;

/**
 * The economy started or is about to stop. Fired on {@code NeoForge.EVENT_BUS}, on the server
 * thread. Listen to {@link Started} or {@link Stopping}. If the economy is off by config or a
 * broken {@code bank.json}, {@code Started} never fires.
 */
public abstract class EconomyStateEvent extends Event {
    private final String reason;

    protected EconomyStateEvent(String reason) {
        this.reason = reason;
    }

    /** Why, for logs, such as {@code server start} or {@code reload}. */
    public String reason() { return reason; }

    /** The economy runs from now on: at server start, or at {@code /neoe reload} if it was off. */
    public static class Started extends EconomyStateEvent {
        /** Made by NeoEssentials. */
        public Started(String reason) { super(reason); }
    }

    /**
     * The economy is about to stop, after the auction house and shops have stopped. It still works
     * during this event; right after it, payments are refused and open futures complete.
     */
    public static class Stopping extends EconomyStateEvent {
        /** Made by NeoEssentials. */
        public Stopping(String reason) { super(reason); }
    }
}
