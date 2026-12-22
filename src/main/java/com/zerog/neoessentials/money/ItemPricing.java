package com.zerog.neoessentials.money;

import com.zerog.neoessentials.money.api.Extensions;
import com.zerog.neoessentials.util.ItemNames;
import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

/**
 * What the server pays for one item in {@code /sell} and shows in {@code /worth}: the price
 * sources other mods registered, and the {@code /setworth} table ({@link Prices}) at priority 0.
 */
public final class ItemPricing {
    private ItemPricing() {}

    /** The price of one of these items, before the seller's multiplier. Server thread. */
    public static Optional<BigDecimal> unitPrice(Economy economy, ItemStack stack, UUID seller) {
        ItemStack one = stack.copyWithCount(1);
        return Extensions.current().price((item, who) -> economy.prices().of(ItemNames.id(item)), one, seller);
    }
}
