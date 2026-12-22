package com.zerog.neoessentials.shop;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.*;

class PricingTest {
    static final BigDecimal HUNDRED = new BigDecimal("100");

    static Pricing read(String json) {
        return Pricing.from(JsonParser.parseString(json).getAsJsonObject());
    }

    static BigDecimal cents(BigDecimal v) { return v.setScale(2, RoundingMode.HALF_UP); }

    @Test void offByDefault() {
        assertSame(Pricing.OFF, Pricing.from(null));
        assertSame(Pricing.OFF, read("{\"enabled\": false, \"bulkTiers\": [{\"minQuantity\": 1, \"discountPercent\": 50}]}"));
        assertEquals(HUNDRED, Pricing.OFF.price(HUNDRED, true, 64, OptionalInt.of(0), 13));
    }

    @Test void supplyAndDemandFollowTheChest() {
        Pricing p = read("{\"enabled\": true, \"supplyDemand\": {\"maxStock\": 500, \"minMultiplier\": 0.8, \"maxMultiplier\": 2.0}}");
        assertEquals(new BigDecimal("200.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.of(0), 0)), "empty chest: dearest to buy");
        assertEquals(new BigDecimal("80.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.of(500), 0)), "full chest: cheapest to buy");
        assertEquals(new BigDecimal("80.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.of(9999), 0)));
        assertEquals(new BigDecimal("80.00"), cents(p.price(HUNDRED, false, 1, OptionalInt.of(0), 0)), "empty chest: pays least");
        assertEquals(new BigDecimal("200.00"), cents(p.price(HUNDRED, false, 1, OptionalInt.of(500), 0)));
        assertEquals(HUNDRED, p.price(HUNDRED, true, 1, OptionalInt.empty(), 0), "admin shops have no chest and no change");
    }

    @Test void timeDiscountOnlyForBuyingAndInTheWindow() {
        Pricing p = read("{\"enabled\": true, \"timeDiscount\": {\"startHour\": 22, \"endHour\": 2, \"discountPercent\": 10}}");
        assertEquals(new BigDecimal("90.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.empty(), 23)), "a window past midnight");
        assertEquals(new BigDecimal("90.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.empty(), 1)));
        assertEquals(new BigDecimal("100.00"), cents(p.price(HUNDRED, true, 1, OptionalInt.empty(), 2)), "the end hour is outside");
        assertEquals(new BigDecimal("100.00"), cents(p.price(HUNDRED, false, 1, OptionalInt.empty(), 23)), "selling is not discounted");
        Pricing day = read("{\"enabled\": true, \"timeDiscount\": {}}");
        assertEquals(new BigDecimal("90.00"), cents(day.price(HUNDRED, true, 1, OptionalInt.empty(), 12)), "defaults 12 to 14, 10%");
        assertEquals(new BigDecimal("100.00"), cents(day.price(HUNDRED, true, 1, OptionalInt.empty(), 14)));
    }

    @Test void theHighestBulkTierReachedCounts() {
        Pricing p = read("{\"enabled\": true, \"bulkTiers\": [{\"minQuantity\": 64, \"discountPercent\": 10},"
            + " {\"minQuantity\": 16, \"discountPercent\": 5}]}");
        assertEquals(new BigDecimal("100.00"), cents(p.price(HUNDRED, true, 15, OptionalInt.empty(), 0)));
        assertEquals(new BigDecimal("95.00"), cents(p.price(HUNDRED, true, 16, OptionalInt.empty(), 0)));
        assertEquals(new BigDecimal("90.00"), cents(p.price(HUNDRED, true, 64, OptionalInt.empty(), 0)));
        assertEquals(new BigDecimal("100.00"), cents(p.price(HUNDRED, false, 64, OptionalInt.empty(), 0)));
        assertEquals(1, p.ruleCount());
    }

    @Test void rulesMultiplyAndAreRoundedOnceByTheTrade() {
        Pricing p = read("{\"enabled\": true, \"supplyDemand\": {\"maxStock\": 3, \"minMultiplier\": 1, \"maxMultiplier\": 2},"
            + " \"timeDiscount\": {\"startHour\": 0, \"endHour\": 24, \"discountPercent\": 10},"
            + " \"bulkTiers\": [{\"minQuantity\": 1, \"discountPercent\": 10}]}");
        // 1 of 3 in stock: 2 - 1/3 = 1.666..; then 0.9 and 0.9.
        assertEquals(new BigDecimal("1.35"), cents(p.price(BigDecimal.ONE, true, 1, OptionalInt.of(1), 5)));
        assertEquals(3, p.ruleCount());
    }

    @Test void aMissingSectionIsSkipped() {
        JsonObject empty = new JsonObject();
        empty.addProperty("enabled", true);
        Pricing p = Pricing.from(empty);
        assertTrue(p.enabled());
        assertEquals(0, p.ruleCount());
        assertEquals(HUNDRED, p.price(HUNDRED, true, 1, OptionalInt.of(1), 1), "no rule, the price as written");
    }
}
