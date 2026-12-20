package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.AccountRules;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Ledger;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.Transaction;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.BiPredicate;
import java.util.function.IntFunction;
import java.util.List;
import java.util.UUID;
import java.util.function.Predicate;

import static org.junit.jupiter.api.Assertions.*;

/** {@code /sell}: what happens to the items once the bank has answered. */
class SaleSettlementTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final UUID STEVE = new UUID(0, 7);

    @TempDir Path dir;

    /** A ledger whose next append gets no answer, like a database that stopped answering; it may be saved anyway. */
    static final class InDoubtLedger implements Ledger {
        final Ledger real;
        boolean loseNextAnswer;
        boolean savedAnyway;

        InDoubtLedger(Ledger real) { this.real = real; }

        @Override public State load() throws IOException { return real.load(); }
        @Override public void append(Transaction tx) throws IOException {
            if (!loseNextAnswer) {
                real.append(tx);
                return;
            }
            loseNextAnswer = false;
            if (savedAnyway) real.append(tx);
            throw new InDoubt("the database stopped answering", null);
        }
        @Override public boolean checkpointDue() { return real.checkpointDue(); }
        @Override public void checkpoint(State state) throws IOException { real.checkpoint(state); }
        @Override public void scan(Predicate<Transaction> visitor) throws IOException { real.scan(visitor); }
        @Override public void readAfter(long seq, Predicate<Transaction> visitor) throws IOException { real.readAfter(seq, visitor); }
        @Override public boolean arrived(Transaction tx) throws IOException {
            boolean[] found = {false};
            real.readAfter(tx.seq() - 1, t -> {
                found[0] = t.seq() == tx.seq();
                return false;
            });
            return found[0];
        }
        @Override public void close() throws IOException { real.close(); }
    }

    static Payment sale(long units) {
        return Payment.of("sell", STEVE.toString()).move(AccountId.SERVER, AccountId.player(STEVE), COINS, units).note("64x minecraft:diamond");
    }

    @Test void anUnconfirmedPaymentKeepsTheItemsAndTellsTheAdmins() throws IOException {
        InDoubtLedger ledger = new InDoubtLedger(new FileLedger(dir));
        ledger.savedAnyway = true;
        try (Bank bank = new Bank(ledger, AccountRules.between(0, 1_000_000), List.of(COINS), Clock.systemUTC())) {
            bank.openAccount(AccountId.player(STEVE), COINS, 0, "test");
            ledger.loseNextAnswer = true;
            PaymentResult result = bank.pay(sale(64_000));
            PaymentResult.Unconfirmed unconfirmed = assertInstanceOf(PaymentResult.Unconfirmed.class, result);

            List<String> notices = new ArrayList<>();
            SaleSettlement.Items items = SaleSettlement.settle(result, "Steve (" + STEVE + ")", "64x minecraft:diamond", "$640.00", notices::add);
            assertEquals(SaleSettlement.Items.KEEP, items, "giving them back could leave Steve with the money and the items");
            assertEquals(1, notices.size());
            String notice = notices.get(0);
            long seq = unconfirmed.transaction().seq();
            assertTrue(notice.contains("#" + seq), notice);
            assertTrue(notice.contains("64x minecraft:diamond"), notice);
            assertTrue(notice.contains("Steve (" + STEVE + ")"), notice);
            assertTrue(notice.contains("$640.00"), notice);
        }
    }

    @Test void aRefusedPaymentGivesTheItemsBackAndACompletedOneKeepsThem() throws IOException {
        try (Bank bank = new Bank(new FileLedger(dir), AccountRules.between(0, 1_000), List.of(COINS), Clock.systemUTC())) {
            bank.openAccount(AccountId.player(STEVE), COINS, 0, "test");
            List<String> notices = new ArrayList<>();
            PaymentResult tooMuch = bank.pay(sale(5_000));
            assertEquals(SaleSettlement.Items.GIVE_BACK, SaleSettlement.settle(tooMuch, "Steve", "64x minecraft:diamond", "$50.00", notices::add));
            PaymentResult fine = bank.pay(sale(500));
            assertEquals(SaleSettlement.Items.KEEP, SaleSettlement.settle(fine, "Steve", "5x minecraft:diamond", "$5.00", notices::add));
            assertTrue(notices.isEmpty());
        }
    }

    @Test void totalsThatNoLongerFitAreRefused() {
        long total = SaleSettlement.add(0, new BigDecimal("2.505"), BigDecimal.ONE, 2, COINS);
        assertEquals(501, total, "rounded down, never a fraction of a unit");
        long nearlyFull = Long.MAX_VALUE - 100;
        assertThrows(ArithmeticException.class, () -> SaleSettlement.add(nearlyFull, new BigDecimal("2"), BigDecimal.ONE, 1, COINS));
        assertThrows(ArithmeticException.class, () -> SaleSettlement.add(0, new BigDecimal("1e30"), BigDecimal.ONE, 64, COINS),
            "a price from another mod too large for the currency");
    }

    /** A stand-in for an inventory stack: an item id and a count. */
    record Stack(String item, int count) {}

    @Test void aSaleIsRefusedWhenAPreListenerMovedTheItems() {
        Map<Integer, Stack> planned = new LinkedHashMap<>();
        planned.put(0, new Stack("minecraft:diamond", 64));
        planned.put(5, new Stack("minecraft:diamond", 10));
        Map<Integer, Stack> inventory = new HashMap<>(Map.of(0, new Stack("minecraft:diamond", 64), 5, new Stack("minecraft:diamond", 32)));
        IntFunction<Stack> now = inventory::get;
        BiPredicate<Stack, Stack> same = (a, b) -> a.item().equals(b.item());
        assertTrue(SaleSettlement.stillThere(planned, now, same, Stack::count), "more than planned in a slot is fine");

        // A SellEvent.Pre listener empties slot 5: paying the full price would create money.
        inventory.remove(5);
        assertFalse(SaleSettlement.stillThere(planned, now, same, Stack::count));
        inventory.put(5, new Stack("minecraft:diamond", 9));
        assertFalse(SaleSettlement.stillThere(planned, now, same, Stack::count), "a shrunk stack");
        inventory.put(5, new Stack("minecraft:dirt", 64));
        assertFalse(SaleSettlement.stillThere(planned, now, same, Stack::count), "another item in the slot");
        inventory.put(5, new Stack("minecraft:diamond", 10));
        assertTrue(SaleSettlement.stillThere(planned, now, same, Stack::count));
    }
}
