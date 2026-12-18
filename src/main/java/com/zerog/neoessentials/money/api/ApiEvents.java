package com.zerog.neoessentials.money.api;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.ICancellableEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Posts the API's events so another mod can't break a feature: a before-event whose listener
 * throws counts as cancelled (nothing has changed yet, so refusing is safe), and an after-event
 * whose listener throws is only logged (the change already happened, and the feature must still
 * hand over).
 *
 * <p>Errors count too, such as a {@code NoClassDefFoundError} from a listener that uses a missing
 * optional mod. NeoForge's bus stops posting an event at the listener that threw, so the
 * listeners after it miss that one event; that is how every NeoForge event works.
 */
public final class ApiEvents {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiEvents.class);

    private ApiEvents() {}

    /** @return true if the event was cancelled, or a listener threw */
    public static <E extends Event & ICancellableEvent> boolean cancelled(IEventBus bus, E event) {
        try {
            return bus.post(event).isCanceled();
        } catch (Throwable t) {
            rethrowIfFatal(t);
            LOGGER.error("A listener of {} failed; treating it as cancelled, nothing was changed", event.getClass().getName(), t);
            return true;
        }
    }

    public static void after(IEventBus bus, Event event) {
        try {
            bus.post(event);
        } catch (Throwable t) {
            rethrowIfFatal(t);
            LOGGER.error("A listener of {} failed; nothing is undone, and the listeners after it missed this event",
                event.getClass().getName(), t);
        }
    }

    /** Only a broken JVM (out of memory, an internal error) goes on up; a deep recursion in a listener does not. */
    public static void rethrowIfFatal(Throwable t) {
        if (t instanceof VirtualMachineError fatal && !(t instanceof StackOverflowError)) throw fatal;
    }
}
