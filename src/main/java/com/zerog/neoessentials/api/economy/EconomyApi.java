package com.zerog.neoessentials.api.economy;

import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;

/**
 * The NeoEssentials economy for other mods. Get it with {@link NeoEssentialsEconomy#api()}.
 *
 * <p>Only NeoEssentials implements this interface. Mods must not implement it, so new methods can
 * be added in minor versions.
 *
 * <h2>Threads</h2>
 * <ul>
 * <li>Reads of balances and currencies are answered from memory and work on any thread.</li>
 * <li>{@link #payNow} and {@link #sellPrice} are for the server thread.</li>
 * <li>{@link #pay} works from any thread: it runs on the server thread and completes there.</li>
 * <li>{@link #history} and {@link #transaction} read storage on a NeoEssentials thread and complete
 * there; use {@code thenAcceptAsync(x, server)} to come back to the server thread.</li>
 * </ul>
 * Futures fail with {@link EconomyUnavailableException} while the economy is off or once it
 * stops. Storage errors fail them with the {@link java.io.IOException} as the cause.
 */
public interface EconomyApi {
    /** Whether the economy runs right now. This is the truth at any moment. */
    boolean isAvailable();

    /** Why the economy is off, for logs and players. Empty while it is available. */
    String unavailableReason();

    /** The currency commands, shops and Vault use. Empty while the economy is off. */
    Optional<CurrencyInfo> mainCurrency();

    /** Every currency of the bank, the main one first. Empty while the economy is off. */
    List<CurrencyInfo> currencies();

    /**
     * A player's balance in the main currency. Empty when they have no account or the economy is
     * off. Never opens an account.
     */
    Optional<BigDecimal> balance(UUID player);

    /** Any account's balance in a currency. Empty when there is no such account, currency or economy. */
    Optional<BigDecimal> balance(AccountRef account, String currencyId);

    /** Whether a player accepts payments from other players ({@code /paytoggle}). False while the economy is off. */
    boolean acceptsPayments(UUID player);

    /** An amount of the main currency as players see it, such as {@code $1,250.00}. */
    String format(BigDecimal amount);

    /**
     * Makes a payment now. Every move in it happens, or none does.
     *
     * @throws IllegalStateException off the server thread, or inside a
     *         {@link com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent} listener
     */
    PaymentResult payNow(PaymentRequest request);

    /**
     * Makes a payment from any thread. It runs on the server thread and the future completes there.
     * Called on the server thread, it runs at once and the future is already complete.
     */
    CompletableFuture<PaymentResult> pay(PaymentRequest request);

    /**
     * What {@code /sell} would pay this seller for the whole stack, after the seller's sell
     * multiplier, rounded down to whole units of the main currency. Empty if the item has no price
     * or the economy is off.
     *
     * @throws IllegalStateException off the server thread
     */
    Optional<BigDecimal> sellPrice(ItemStack stack, UUID seller);

    /**
     * A player's newest transactions, newest first. Reads storage off the server thread.
     *
     * @param limit 1 to 500
     * @throws IllegalArgumentException for a limit outside 1 to 500
     */
    CompletableFuture<List<TransactionRecord>> history(UUID player, int limit);

    /** One transaction by its number, or empty if there is none. Reads storage off the server thread. */
    CompletableFuture<Optional<TransactionRecord>> transaction(long number);
}
