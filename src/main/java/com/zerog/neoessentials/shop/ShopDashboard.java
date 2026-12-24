package com.zerog.neoessentials.shop;

import java.math.BigDecimal;
import java.util.Optional;

/** The changes the web dashboard may make. Server thread. */
public final class ShopDashboard {
    private ShopDashboard() {}

    /** @return what changed, or empty while the shops are not running */
    public static Optional<ShopCsv.Applied> importCsv(String csv, String by) {
        if (Shops.get() == null) return Optional.empty();
        return Optional.of(ChestShopCommand.applyCsv(csv, false, by));
    }

    /**
     * Sets a sign shop's prices; a null price leaves that side as it is. A command shop has no
     * sell side, so its sell price stays.
     *
     * @return the shop with its new prices, or empty if there is no such shop (or the shops are not running)
     */
    public static Optional<SignShop> setPrices(String key, BigDecimal buy, BigDecimal sell, String by) {
        Shops shops = Shops.get();
        if (shops == null) return Optional.empty();
        return shops.sign(key).map(shop -> {
            SignShop changed = shop.withPrices(buy != null ? buy : shop.buy(), sell != null && !shop.commandShop() ? sell : shop.sell());
            shops.put(changed);
            ShopBlocks.writeSign(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), changed);
            ShopHolograms.refresh(changed);
            ShopLifecycle.change(by + " set prices: " + SignEvents.describe(changed));
            return changed;
        });
    }
}
