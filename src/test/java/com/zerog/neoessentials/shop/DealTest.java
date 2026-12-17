package com.zerog.neoessentials.shop;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class DealTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final UUID ALICE = UUID.fromString("66930b52-7e99-350e-a698-19d8238f7911");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");

    static Optional<Deal.Problem> check(boolean buys, boolean admin, int qty, OptionalInt stock, int chestRoom, int has, int room) {
        return Deal.check(buys, admin, qty, stock, chestRoom, has, room);
    }

    @Test void playerShopsNeedTheirChest() {
        assertEquals(Optional.of(Deal.Problem.NO_CHEST), check(true, false, 1, OptionalInt.empty(), 0, 0, 64));
        assertEquals(Optional.of(Deal.Problem.NO_CHEST), check(false, false, 1, OptionalInt.empty(), 0, 64, 0));
        assertEquals(Optional.empty(), check(true, true, 1, OptionalInt.empty(), 0, 0, 64), "admin shops have no chest");
    }

    @Test void buyingNeedsStockAndRoom() {
        assertEquals(Optional.of(Deal.Problem.OUT_OF_STOCK), check(true, false, 16, OptionalInt.of(15), 0, 0, 64));
        assertEquals(Optional.of(Deal.Problem.CUSTOMER_FULL), check(true, false, 16, OptionalInt.of(16), 0, 0, 15));
        assertEquals(Optional.of(Deal.Problem.CUSTOMER_FULL), check(true, true, 16, OptionalInt.empty(), 0, 0, 0));
        assertEquals(Optional.empty(), check(true, false, 16, OptionalInt.of(16), 0, 0, 16));
    }

    @Test void sellingNeedsItemsAndChestRoom() {
        assertEquals(Optional.of(Deal.Problem.CUSTOMER_LACKS_ITEMS), check(false, false, 16, OptionalInt.of(0), 64, 15, 0));
        assertEquals(Optional.of(Deal.Problem.CHEST_FULL), check(false, false, 16, OptionalInt.of(0), 15, 16, 0));
        assertEquals(Optional.empty(), check(false, true, 16, OptionalInt.empty(), 0, 16, 0), "admin shops take anything");
        assertEquals(Optional.empty(), check(false, false, 16, OptionalInt.of(0), 16, 16, 0));
    }

    @Test void pricesRoundHalfUpOnce() {
        assertEquals(1001, Deal.units(new BigDecimal("10.005"), COINS));
        assertEquals(1000, Deal.units(new BigDecimal("10.004999"), COINS));
        assertEquals(0, Deal.units(new BigDecimal("0.004"), COINS));
        assertThrows(ArithmeticException.class, () -> Deal.units(new BigDecimal("1e30"), COINS));
    }

    @Test void aBuyIsOnePaymentFromTheCustomerToTheOwner() {
        Payment p = Deal.payment(true, ALICE, BOB, COINS, 2500, Deal.BUY, "buy 16x diamond").orElseThrow();
        assertEquals(Deal.BUY, p.reason());
        assertEquals(ALICE.toString(), p.by());
        assertEquals(List.of(new Payment.Move(AccountId.player(ALICE), AccountId.player(BOB), "coins", 2500)), p.moves());
        assertEquals("buy 16x diamond", p.note());
    }

    @Test void aSellPaysTheCustomerAndAdminShopsUseTheServer() {
        Payment sell = Deal.payment(false, ALICE, BOB, COINS, 1000, Deal.SELL, "n").orElseThrow();
        assertEquals(List.of(new Payment.Move(AccountId.player(BOB), AccountId.player(ALICE), "coins", 1000)), sell.moves());
        Payment admin = Deal.payment(true, ALICE, null, COINS, 1000, Deal.BUY, "n").orElseThrow();
        assertEquals(AccountId.SERVER, admin.moves().get(0).to());
        Payment adminSell = Deal.payment(false, ALICE, null, COINS, 1000, Deal.SELL, "n").orElseThrow();
        assertEquals(AccountId.SERVER, adminSell.moves().get(0).from());
    }

    @Test void freeTradesMoveNoMoney() {
        assertTrue(Deal.payment(true, ALICE, BOB, COINS, 0, Deal.BUY, "n").isEmpty());
    }

    @Test void aReversalGoesTheOtherWay() {
        Payment back = Deal.reversal(true, ALICE, BOB, COINS, 2500, "goods missing");
        assertEquals(Deal.REFUND, back.reason());
        assertEquals(List.of(new Payment.Move(AccountId.player(BOB), AccountId.player(ALICE), "coins", 2500)), back.moves());
        Payment sellBack = Deal.reversal(false, ALICE, null, COINS, 100, "goods missing");
        assertEquals(List.of(new Payment.Move(AccountId.player(ALICE), AccountId.SERVER, "coins", 100)), sellBack.moves());
    }

    @Test void refusalsTellWhoseMoneyWasShort() {
        String mine = "customer", theirs = "owner";
        var customerShort = new PaymentResult.Rejected(PaymentResult.Reason.INSUFFICIENT_FUNDS, AccountId.player(ALICE));
        var ownerShort = new PaymentResult.Rejected(PaymentResult.Reason.INSUFFICIENT_FUNDS, AccountId.player(BOB));
        assertEquals(mine, Deal.refusalKey(customerShort, ALICE, mine, theirs));
        assertEquals(theirs, Deal.refusalKey(ownerShort, ALICE, mine, theirs));
        assertEquals("commands.neoessentials.economy.above_maximum",
            Deal.refusalKey(new PaymentResult.Rejected(PaymentResult.Reason.ABOVE_MAXIMUM, AccountId.player(BOB)), ALICE, mine, theirs));
        assertEquals("commands.neoessentials.economy.cancelled",
            Deal.refusalKey(new PaymentResult.Rejected(PaymentResult.Reason.CANCELLED, null), ALICE, mine, theirs));
        assertEquals("commands.neoessentials.economy.refused",
            Deal.refusalKey(new PaymentResult.Rejected(PaymentResult.Reason.INVALID_PAYMENT, null), ALICE, mine, theirs));
    }

    @Test void shiftClickTradesAStacksWorth() {
        assertEquals(1, Deal.sets(false, 64, 8));
        assertEquals(8, Deal.sets(true, 64, 8));
        assertEquals(1, Deal.sets(true, 1, 8), "at least one set");
        assertEquals(4, Deal.sets(true, 16, 4));
    }

    @Test void lowStockAndConfirmation() {
        assertTrue(Deal.lowStock(5, 0, 5));
        assertFalse(Deal.lowStock(6, 0, 5));
        assertTrue(Deal.lowStock(8, 8, 5), "a shop's own threshold wins");
        assertTrue(Deal.needsConfirming(new BigDecimal("1000.01"), new BigDecimal("1000")));
        assertFalse(Deal.needsConfirming(new BigDecimal("1000"), new BigDecimal("1000")));
        assertFalse(Deal.needsConfirming(new BigDecimal("99999"), BigDecimal.ZERO), "0 never asks");
    }
}
