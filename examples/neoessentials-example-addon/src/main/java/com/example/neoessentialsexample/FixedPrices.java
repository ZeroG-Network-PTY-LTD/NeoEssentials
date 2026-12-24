package com.example.neoessentialsexample;

import com.zerog.neoessentials.api.economy.ItemPriceSource;
import net.minecraft.world.item.Item;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;

import java.math.BigDecimal;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Prices a few items for {@code /sell} and {@code /worth}. A real mod would read its own market
 * here; this one has a fixed table. Registered at priority 10, so it answers before the
 * {@code /setworth} table (priority 0) for these items and leaves every other item to it.
 */
final class FixedPrices implements ItemPriceSource {
    private static final Map<Item, BigDecimal> PRICES = Map.of(
        Items.AMETHYST_SHARD, new BigDecimal("7.25"),
        Items.ECHO_SHARD, new BigDecimal("150"));

    @Override
    public Optional<BigDecimal> price(ItemStack one, UUID seller) {
        // Called often on the server thread: a map lookup only, no storage or network.
        return Optional.ofNullable(PRICES.get(one.getItem()));
    }
}
