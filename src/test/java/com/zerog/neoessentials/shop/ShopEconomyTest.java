package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.api.economy.event.RegisterEconomyExtensionsEvent;
import com.zerog.neoessentials.api.economy.shop.ShopEconomy;
import com.zerog.neoessentials.money.api.Extensions;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** A mod's shop economy, registered through the public API, pays for shop trades. */
class ShopEconomyTest {
    static final UUID ALICE = new UUID(0, 1);

    /** A shop economy that keeps one balance per player in memory and writes down every call. */
    static final class Coins implements ShopEconomy {
        final String name;
        final List<String> calls = new ArrayList<>();
        BigDecimal alice = new BigDecimal("10.00");

        Coins(String name) { this.name = name; }

        @Override public String name() { return name; }
        @Override public BigDecimal balance(UUID player) { return alice; }

        @Override public boolean withdraw(UUID player, BigDecimal amount) {
            calls.add("withdraw " + amount);
            if (alice.compareTo(amount) < 0) return false;
            alice = alice.subtract(amount);
            return true;
        }

        @Override public boolean deposit(UUID player, BigDecimal amount) {
            calls.add("deposit " + amount);
            alice = alice.add(amount);
            return true;
        }

        @Override public String format(BigDecimal amount) { return amount.toPlainString() + " " + name; }
    }

    @AfterEach void noExtensions() {
        Extensions empty = new Extensions();
        empty.freeze();
        Extensions.use(empty);
    }

    @Test void theHighestPriorityWinsAndTheFirstOfEqualOnes() {
        Extensions e = new Extensions();
        RegisterEconomyExtensionsEvent event = new RegisterEconomyExtensionsEvent(e);
        Coins low = new Coins("low"), first = new Coins("first"), second = new Coins("second");
        event.registerShopEconomy("lowmod:coins", 1, low);
        event.registerShopEconomy("firstmod:coins", 5, first);
        event.registerShopEconomy("secondmod:coins", 5, second);
        assertSame(first, e.shopEconomy().orElseThrow().economy());
        assertEquals("firstmod:coins", e.shopEconomy().orElseThrow().id());
    }

    @Test void badOrRepeatedIdsAreLeftOut() {
        Extensions e = new Extensions();
        Coins coins = new Coins("coins");
        assertDoesNotThrow(() -> e.registerShopEconomy("neoessentials:coins", 9, coins), "reserved");
        assertDoesNotThrow(() -> e.registerShopEconomy("Coins", 9, coins), "no namespace");
        assertDoesNotThrow(() -> e.registerShopEconomy("mymod:none", 9, null), "null");
        assertTrue(e.shopEconomy().isEmpty());
        e.registerShopEconomy("mymod:coins", 1, coins);
        assertDoesNotThrow(() -> e.registerShopEconomy("mymod:coins", 9, new Coins("other")), "repeated");
        assertSame(coins, e.shopEconomy().orElseThrow().economy());
        e.freeze();
        assertThrows(IllegalStateException.class, () -> e.registerShopEconomy("latemod:coins", 1, coins));
    }

    @Test void aRegisteredShopEconomyTakesOverTheShops() {
        Extensions e = new Extensions();
        Coins coins = new Coins("coins");
        e.registerShopEconomy("mymod:coins", 1, coins);
        e.freeze();
        Extensions.use(e);

        assertFalse(ShopMoney.bankPays(), "trades no longer go through the bank");
        assertEquals("coins", ShopMoney.outside().getProviderName());
        assertEquals(new BigDecimal("10.00"), ShopMoney.balance(ALICE));
        assertEquals("2.50 coins", ShopMoney.format(new BigDecimal("2.50")));

        // The customer buys from the admin shop: only a withdraw, rounded to 2 decimals.
        ShopMoney.Outcome bought = ShopMoney.settle(true, ALICE, null, new BigDecimal("2.499"), "shop.buy", "", "short", "owner short");
        assertSame(ShopMoney.Paid.OUTSIDE_THE_BANK, bought);
        assertEquals(List.of("withdraw 2.50"), coins.calls);
        assertEquals(new BigDecimal("7.50"), coins.alice);

        ShopMoney.Outcome broke = ShopMoney.settle(true, ALICE, null, new BigDecimal("100"), "shop.buy", "", "short", "owner short");
        assertEquals(new ShopMoney.Refused("short", "100.00 coins"), broke);
    }

    /** A bug in the mod's economy counts as a failure, never as an exception in the middle of a trade. */
    @Test void aShopEconomyThatThrowsCountsAsAFailure() {
        ShopEconomy broken = new ShopEconomy() {
            @Override public String name() { throw new IllegalStateException("no name"); }
            @Override public BigDecimal balance(UUID player) { throw new IllegalStateException("down"); }
            @Override public boolean withdraw(UUID player, BigDecimal amount) { throw new IllegalStateException("down"); }
            @Override public boolean deposit(UUID player, BigDecimal amount) { throw new IllegalStateException("down"); }
            @Override public String format(BigDecimal amount) { throw new IllegalStateException("down"); }
        };
        ShopMoney.Registered adapter = new ShopMoney.Registered(new Extensions.Shop("mymod:broken", 1, broken));
        assertEquals("mymod:broken", adapter.getProviderName());
        assertEquals(BigDecimal.ZERO, adapter.getBalance(ALICE));
        assertFalse(adapter.hasBalance(ALICE, BigDecimal.ONE));
        assertFalse(adapter.debit(ALICE, BigDecimal.ONE));
        assertFalse(adapter.credit(ALICE, BigDecimal.ONE));
        assertEquals("1.5", adapter.format(new BigDecimal("1.5")));
    }
}
