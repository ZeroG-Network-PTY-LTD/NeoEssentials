package com.zerog.neoessentials.shop;

import java.math.BigDecimal;

/** The changes the web dashboard may make. Server thread. */
public final class ShopDashboard {
    private ShopDashboard() {}

    public static ShopCsv.Applied importCsv(String csv, String by) {
        return ChestShopCommand.applyCsv(csv, false, by);
    }

    /** Sets a sign shop's prices; a null price leaves that side as it is. */
    public static void setPrices(String key, BigDecimal buy, BigDecimal sell, String by) {
        Shops shops = Shops.get();
        if (shops == null) return;
        shops.sign(key).ifPresent(shop -> {
            SignShop changed = shop.withPrices(buy != null ? buy : shop.buy(), sell != null && !shop.commandShop() ? sell : shop.sell());
            shops.put(changed);
            ShopBlocks.writeSign(net.neoforged.neoforge.server.ServerLifecycleHooks.getCurrentServer(), changed);
            ShopHolograms.refresh(changed);
            ShopLifecycle.change(by + " set prices: " + SignEvents.describe(changed));
        });
    }
}
