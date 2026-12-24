package com.zerog.neoessentials.api.economy.shop;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Another mod's money for NeoEssentials' sign and NPC shops. Register one in
 * {@link com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent#registerShopEconomy}
 * and shop trades pay with it instead of the NeoEssentials bank. Everything else ({@code /pay}, the
 * auction house, crates, kits) keeps using the bank.
 *
 * <p>The money is then not in the bank, so a trade is not one payment: the shop takes the price
 * from one side ({@link #withdraw}) and then gives it to the other ({@link #deposit}). If the
 * deposit fails after the withdraw, NeoEssentials writes down in its shop records that the money is
 * owed. Amounts are the shop's price rounded half up to 2 decimals. Every method is called on the
 * server thread; keep them quick.
 */
public interface ShopEconomy {
    /** A name for logs and the dashboard, such as {@code MyMod coins}. */
    String name();

    /** What the player has. */
    BigDecimal balance(UUID player);

    /** Whether the player has at least {@code amount}. */
    default boolean has(UUID player, BigDecimal amount) {
        return balance(player).compareTo(amount) >= 0;
    }

    /**
     * Takes {@code amount} from the player.
     *
     * @return false if the player does not have it or nothing could be taken; nothing must change then
     */
    boolean withdraw(UUID player, BigDecimal amount);

    /**
     * Gives {@code amount} to the player.
     *
     * @return false if nothing could be given; nothing must change then
     */
    boolean deposit(UUID player, BigDecimal amount);

    /** An amount for chat messages, such as {@code 12.50 coins}. */
    String format(BigDecimal amount);
}
