package com.zerog.neoessentials.api.economy;

import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * Prices items for {@code /sell} and {@code /worth}. Register one in
 * {@link com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent}. Sources are
 * asked from the highest priority down; the first price wins. The {@code /setworth} table is a
 * source with priority 0.
 */
@FunctionalInterface
public interface ItemPriceSource {
    /**
     * The price of one item in the main currency, before the seller's sell multiplier, or empty to
     * let the next source answer. Called on the server thread, often: no storage or network here.
     * A source that throws is logged and skipped.
     *
     * @param one    a copy of the item with a count of 1
     * @param seller who sells, or null when nobody does (the console asking {@code /worth})
     */
    Optional<BigDecimal> price(ItemStack one, UUID seller);
}
