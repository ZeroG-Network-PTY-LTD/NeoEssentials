package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.shop.model.ShopData;
import com.zerog.neoessentials.shop.model.ShopType;

import java.math.RoundingMode;
import java.util.ArrayList;

/** A {@link SignShop} in the old {@link ShopData} shape, for {@link com.zerog.neoessentials.shop.events.ShopTransactionEvent} listeners. */
final class EventCopy {
    private EventCopy() {}

    static ShopData of(SignShop s) {
        ShopData d = new ShopData();
        d.ownerUUID = s.owner();
        d.ownerName = s.ownerName();
        d.quantity = s.quantity();
        d.buyPrice = s.buy();
        d.sellPrice = s.sell();
        d.itemId = s.item();
        d.itemNbt = s.components();
        d.itemPending = s.pending();
        d.signDimension = s.sign().dimension();
        d.signX = s.sign().x();
        d.signY = s.sign().y();
        d.signZ = s.sign().z();
        d.hasChest = s.chest() != null;
        if (s.chest() != null) {
            d.chestDimension = s.chest().dimension();
            d.chestX = s.chest().x();
            d.chestY = s.chest().y();
            d.chestZ = s.chest().z();
        }
        d.shopType = s.admin() ? ShopType.SIGN_ADMIN : ShopType.SIGN_PLAYER;
        d.totalSalesCount = s.sales().count();
        d.totalRevenueCents = s.sales().revenue().movePointRight(2).setScale(0, RoundingMode.HALF_UP).longValue();
        d.lastSaleTimestamp = s.sales().last();
        d.stockLowThreshold = s.lowStockAt();
        if (s.commandShop()) {
            d.commands = new ArrayList<>(s.commands().commands());
            d.runAsPlayer = s.commands().runAsPlayer();
            d.requiredPermission = s.commands().permission();
            d.commandLabel = s.commands().label();
        }
        d.hologramEnabled = s.hologram().enabled();
        d.hologramOffsetX = s.hologram().x();
        d.hologramOffsetY = s.hologram().y();
        d.hologramOffsetZ = s.hologram().z();
        return d;
    }
}
