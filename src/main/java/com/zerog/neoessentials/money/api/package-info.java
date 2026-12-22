/**
 * The implementation of the public economy API ({@code com.zerog.neoessentials.api.economy}).
 * Not API: other mods must not use these classes.
 *
 * <p>{@link com.zerog.neoessentials.money.api.PaymentGate} is the one way to the bank: it posts the
 * before-events, writes cancelled payments to the records, and pays.
 * {@link com.zerog.neoessentials.money.api.AfterEvents} queues committed transactions under the
 * bank's lock and posts them later on the server thread, outside the lock.
 */
package com.zerog.neoessentials.money.api;
