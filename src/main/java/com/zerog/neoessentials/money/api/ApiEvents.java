package com.zerog.neoessentials.money.api;

import net.neoforged.bus.api.Event;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.bus.api.ICancellableEvent;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Posts the API's events so another mod can't break a feature: a before-event whose listener
 * throws counts as cancelled (nothing has changed yet, so refusing is safe), and an after-event
 * whose listener throws is only logged (the change already happened).
 */
public final class ApiEvents {
    private static final Logger LOGGER = LoggerFactory.getLogger(ApiEvents.class);

    private ApiEvents() {}

    /** @return true if the event was cancelled, or a listener threw */
    public static <E extends Event & ICancellableEvent> boolean cancelled(IEventBus bus, E event) {
        try {
            return bus.post(event).isCanceled();
        } catch (RuntimeException e) {
            LOGGER.error("A listener of {} failed; treating it as cancelled, nothing was changed", event.getClass().getName(), e);
            return true;
        }
    }

    public static void after(IEventBus bus, Event event) {
        try {
            bus.post(event);
        } catch (RuntimeException e) {
            LOGGER.error("A listener of {} failed; nothing is undone", event.getClass().getName(), e);
        }
    }
}
