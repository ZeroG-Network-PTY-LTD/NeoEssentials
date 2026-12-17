package com.zerog.neoessentials.shop;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.OptionalInt;

/**
 * Optional price changes for sign shops, from {@code shop.pricing} in config.json. Off unless
 * {@code enabled} is true; then each part that is present and not switched off applies:
 * <ul>
 * <li>{@code supplyDemand}: player shops cost more to buy from and pay less as their chest runs
 * empty, between {@code maxMultiplier} (empty) and {@code minMultiplier} (at {@code maxStock}).</li>
 * <li>{@code timeDiscount}: buying is {@code discountPercent} cheaper from {@code startHour} to
 * {@code endHour} server time (it may run past midnight).</li>
 * <li>{@code bulkTiers}: buying at least {@code minQuantity} items per trade is
 * {@code discountPercent} cheaper; the highest tier reached counts.</li>
 * </ul>
 * The result is not rounded; the trade rounds it once to the currency.
 */
public record Pricing(boolean enabled, SupplyDemand supplyDemand, TimeDiscount timeDiscount, List<Tier> tiers) {
    public static final Pricing OFF = new Pricing(false, null, null, List.of());

    public record SupplyDemand(int maxStock, double minMultiplier, double maxMultiplier) {}
    public record TimeDiscount(int startHour, int endHour, double percent) {}
    public record Tier(int minQuantity, double percent) {}

    public Pricing {
        tiers = tiers.stream().sorted(Comparator.comparingInt(Tier::minQuantity)).toList();
    }

    /** Reads {@code shop.pricing}; missing values get the old defaults. */
    public static Pricing from(JsonObject config) {
        if (config == null || !on(config, "enabled", false)) return OFF;
        SupplyDemand sd = null;
        if (config.has("supplyDemand")) {
            JsonObject o = config.getAsJsonObject("supplyDemand");
            if (on(o, "enabled", true)) sd = new SupplyDemand(Math.max(1, number(o, "maxStock", 500).intValue()),
                number(o, "minMultiplier", 0.8).doubleValue(), number(o, "maxMultiplier", 2.0).doubleValue());
        }
        TimeDiscount td = null;
        if (config.has("timeDiscount")) {
            JsonObject o = config.getAsJsonObject("timeDiscount");
            if (on(o, "enabled", true)) td = new TimeDiscount(number(o, "startHour", 12).intValue(),
                number(o, "endHour", 14).intValue(), number(o, "discountPercent", 10.0).doubleValue());
        }
        List<Tier> tiers = new ArrayList<>();
        if (config.has("bulkTiers")) {
            for (JsonElement e : config.getAsJsonArray("bulkTiers")) {
                JsonObject t = e.getAsJsonObject();
                tiers.add(new Tier(t.get("minQuantity").getAsInt(), t.get("discountPercent").getAsDouble()));
            }
        }
        return new Pricing(true, sd, td, tiers);
    }

    public int ruleCount() {
        return (supplyDemand != null ? 1 : 0) + (timeDiscount != null ? 1 : 0) + (tiers.isEmpty() ? 0 : 1);
    }

    /**
     * The price of one trade.
     *
     * @param customerBuys true when the customer buys, false when they sell to the shop
     * @param stock        items of the shop's kind in its chest; empty for admin shops
     * @param hour         the server's hour of day, 0 to 23
     */
    public BigDecimal price(BigDecimal base, boolean customerBuys, int quantity, OptionalInt stock, int hour) {
        if (!enabled) return base;
        double factor = 1;
        if (supplyDemand != null && stock.isPresent()) {
            double full = Math.min(1.0, (double) Math.max(0, stock.getAsInt()) / supplyDemand.maxStock());
            double span = supplyDemand.maxMultiplier() - supplyDemand.minMultiplier();
            factor *= Math.max(0.01, customerBuys ? supplyDemand.maxMultiplier() - span * full : supplyDemand.minMultiplier() + span * full);
        }
        if (customerBuys && timeDiscount != null && inWindow(hour)) factor *= discount(timeDiscount.percent());
        if (customerBuys) {
            Tier best = null;
            for (Tier t : tiers) if (quantity >= t.minQuantity()) best = t;
            if (best != null) factor *= discount(best.percent());
        }
        return factor == 1 ? base : base.multiply(BigDecimal.valueOf(factor));
    }

    private boolean inWindow(int hour) {
        int start = timeDiscount.startHour(), end = timeDiscount.endHour();
        return start <= end ? hour >= start && hour < end : hour >= start || hour < end;
    }

    private static double discount(double percent) { return Math.max(0, Math.min(1, 1 - percent / 100)); }

    private static boolean on(JsonObject o, String key, boolean fallback) {
        return o.has(key) ? o.get(key).getAsBoolean() : fallback;
    }

    private static Number number(JsonObject o, String key, Number fallback) {
        return o.has(key) ? o.get(key).getAsNumber() : fallback;
    }
}
