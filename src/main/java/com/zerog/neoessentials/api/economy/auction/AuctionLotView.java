package com.zerog.neoessentials.api.economy.auction;

import net.minecraft.world.item.ItemStack;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

/**
 * An auction lot as it was when the event fired. Only NeoEssentials makes these, so components may
 * be added in minor versions: read them through the accessors, never with record patterns.
 *
 * @param lotId    the lot's number; 0 in {@link AuctionEvent.Listing}, before it has one
 * @param item     a copy of the item; empty if it can't be read any more (its mod was removed)
 * @param itemId   the item's registry id, such as {@code minecraft:diamond}
 * @param price    in {@code currency}
 * @param currency the bank currency id of the price
 * @param ends     when the listing runs out
 */
public record AuctionLotView(long lotId, UUID seller, String sellerName, ItemStack item, String itemId, int count,
                             BigDecimal price, String currency, Instant listed, Instant ends) {
    public AuctionLotView {
        item = item.copy();
    }

    @Override public ItemStack item() { return item.copy(); }
}
