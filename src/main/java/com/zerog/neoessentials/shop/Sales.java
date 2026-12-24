package com.zerog.neoessentials.shop;

import java.math.BigDecimal;

/**
 * What a shop has traded, for {@code /chestshop stats}, the dashboard and the {@code shop_sales}
 * leaderboard.
 *
 * @param count   trades made
 * @param revenue money moved through the shop, buys and sells together, as an amount of the currency
 * @param last    epoch milliseconds of the last trade, 0 if none
 */
public record Sales(long count, BigDecimal revenue, long last) {
    public static final Sales NONE = new Sales(0, BigDecimal.ZERO, 0);

    public Sales plus(BigDecimal amount, long now) {
        return new Sales(count + 1, revenue.add(amount), now);
    }
}
