package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.PaymentResult.Completed;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

/** {@link Bank#refund}: undoing a transaction of this run without reading the ledger. */
class BankRefundTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final AccountId ALICE = AccountId.player(new UUID(0, 1));
    static final AccountId BOB = AccountId.player(new UUID(0, 2));

    @TempDir Path dir;

    Bank open() throws IOException {
        return new Bank(new FileLedger(dir), AccountRules.between(0, 1_000_000), List.of(COINS), Clock.systemUTC());
    }

    static Payment shopBuy(long units) {
        return Payment.of("shop.buy", ALICE.toString()).move(ALICE, BOB, COINS, units).move(ALICE, AccountId.TAX, COINS, 50).note("buy 16x diamond");
    }

    @Test void undoesEveryPostingAndSaysWhichTransactionItUndoes() throws IOException {
        try (Bank bank = open()) {
            bank.openAccount(ALICE, COINS, 10_000, "test");
            bank.openAccount(BOB, COINS, 0, "test");
            Transaction sale = ((Completed) bank.pay(shopBuy(2_500))).transaction();
            PaymentResult back = bank.refund(sale, "shop.refund", ALICE.toString(), "goods missing");
            Transaction refund = ((Completed) back).transaction();
            assertEquals(sale.seq(), refund.reverses());
            assertEquals("shop.refund", refund.reason());
            assertEquals("goods missing", refund.note());
            assertEquals(10_000, bank.balance(ALICE, COINS).orElseThrow(), "the tax came back too");
            assertEquals(0, bank.balance(BOB, COINS).orElseThrow());
        }
        try (Bank again = open()) {
            assertEquals(10_000, again.balance(ALICE, COINS).orElseThrow(), "the refund is in the ledger");
        }
    }

    @Test void neverTwiceAndNotAfterAnUndo() throws IOException {
        try (Bank bank = open()) {
            bank.openAccount(ALICE, COINS, 10_000, "test");
            bank.openAccount(BOB, COINS, 0, "test");
            Transaction first = ((Completed) bank.pay(shopBuy(1_000))).transaction();
            assertTrue(bank.refund(first, "shop.refund", "x", "").ok());
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null), bank.refund(first, "shop.refund", "x", ""));

            Transaction second = ((Completed) bank.pay(shopBuy(1_000))).transaction();
            assertTrue(bank.reverse(second.seq(), "admin").ok());
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null), bank.refund(second, "shop.refund", "x", ""), "/bank undo already paid it back");
        }
    }

    @Test void aTransactionFromBeforeTheStartIsNotRefundedFromMemory() throws IOException {
        Transaction old;
        try (Bank bank = open()) {
            bank.openAccount(ALICE, COINS, 10_000, "test");
            bank.openAccount(BOB, COINS, 0, "test");
            old = ((Completed) bank.pay(shopBuy(1_000))).transaction();
        }
        try (Bank bank = open()) {
            assertEquals(new Rejected(Reason.NO_SUCH_TRANSACTION, null), bank.refund(old, "shop.refund", "x", ""));
            assertEquals(8_950, bank.balance(ALICE, COINS).orElseThrow());
        }
    }

    @Test void aRefundNeedsAProperReason() throws IOException {
        try (Bank bank = open()) {
            bank.openAccount(ALICE, COINS, 10_000, "test");
            bank.openAccount(BOB, COINS, 0, "test");
            Transaction sale = ((Completed) bank.pay(shopBuy(100))).transaction();
            assertThrows(IllegalArgumentException.class, () -> bank.refund(sale, "Not A Reason", "x", ""));
        }
    }

    @Test void changesBecomeMovesThatPairPayersWithReceivers() {
        Map<Holding, Long> changes = new LinkedHashMap<>();
        changes.put(new Holding(BOB, "coins"), -2_500L);
        changes.put(new Holding(AccountId.TAX, "coins"), -50L);
        changes.put(new Holding(ALICE, "coins"), 2_550L);
        assertEquals(List.of(new Payment.Move(BOB, ALICE, "coins", 2_500), new Payment.Move(AccountId.TAX, ALICE, "coins", 50)), Bank.moves(changes));
    }
}
