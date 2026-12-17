package com.zerog.neoessentials.money;

import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Currency;
import com.zerog.neoessentials.bank.Holding;
import com.zerog.neoessentials.bank.Transaction;
import com.zerog.neoessentials.bank.Transaction.Posting;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Set;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class MoneyTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final UUID ALICE = UUID.fromString("66930b52-7e99-350e-a698-19d8238f7911");
    static final UUID BOB = UUID.fromString("ec9241e2-5d64-3e78-a7a8-7cf43ac66ce9");

    @Test void typedAmountsMustFitTheCurrency() {
        assertEquals(OptionalLong.of(1050), Amounts.positive(10.5, COINS));
        assertEquals(OptionalLong.of(1), Amounts.positive(0.01, COINS));
        assertTrue(Amounts.positive(0.001, COINS).isEmpty(), "a fraction of a cent is refused, not rounded");
        assertTrue(Amounts.positive(0, COINS).isEmpty());
        assertTrue(Amounts.positive(-5, COINS).isEmpty());
        assertTrue(Amounts.positive(Double.NaN, COINS).isEmpty());
        assertTrue(Amounts.positive(1e30, COINS).isEmpty(), "too large for a long");
        assertEquals(OptionalLong.of(0), Amounts.notNegative(0, COINS));
        assertTrue(Amounts.notNegative(-1, COINS).isEmpty());
    }

    @Test void percentagesRoundHalfUp() {
        assertEquals(0, Amounts.percent(1000, 0));
        assertEquals(25, Amounts.percent(1000, 2.5));
        assertEquals(1, Amounts.percent(10, 5), "0.5 unit rounds up");
        assertEquals(0, Amounts.percent(9, 5), "0.45 unit rounds down");
    }

    @Test void salesRoundDownSoNoFractionIsCreated() {
        assertEquals(333, Amounts.sale(new BigDecimal("1.111"), BigDecimal.ONE, 3, COINS));
        assertEquals(150, Amounts.sale(new BigDecimal("1"), new BigDecimal("0.5"), 3, COINS));
        assertEquals(0, Amounts.sale(new BigDecimal("0.001"), BigDecimal.ONE, 1, COINS));
    }

    @Test void apiAmountsRoundHalfUp() {
        assertEquals(OptionalLong.of(1001), Amounts.fromApi(10.005, COINS));
        assertEquals(OptionalLong.of(1000), Amounts.fromApi(10.004, COINS));
        assertEquals(OptionalLong.of(0), Amounts.fromApi(0, COINS));
    }

    /** Before, an amount too large for the bank became 0, and setting a balance to it wiped the money. */
    @Test void apiAmountsThatCanNotBeUsedAreRefusedNotZero() {
        assertTrue(Amounts.fromApi(1e20, COINS).isEmpty(), "too large for a long in cents");
        assertTrue(Amounts.fromApi(-1e20, COINS).isEmpty());
        assertTrue(Amounts.fromApi(Double.NaN, COINS).isEmpty());
        assertTrue(Amounts.fromApi(Double.POSITIVE_INFINITY, COINS).isEmpty());
    }

    @Test void onlyOfflinePlayersWithKnownOldActivityAndMoneyAreClosed() {
        Instant now = Instant.parse("2026-12-17T12:00:00Z");
        long old = now.minusSeconds(40L * 86400).toEpochMilli();
        long recent = now.minusSeconds(5L * 86400).toEpochMilli();
        UUID carol = UUID.randomUUID(), dave = UUID.randomUUID(), erin = UUID.randomUUID(), frank = UUID.randomUUID();
        Map<AccountId, Long> balances = Map.of(
            AccountId.player(ALICE), 500L,   // inactive, offline: closed
            AccountId.player(BOB), 500L,     // inactive but online
            AccountId.player(carol), 500L,   // recently active
            AccountId.player(dave), 0L,      // nothing to close
            AccountId.player(erin), 500L,    // activity unknown
            AccountId.player(frank), -300L,  // inactive and owes money: closed too
            AccountId.SERVER, -1000L);
        Map<UUID, Long> lastActive = Map.of(ALICE, old, BOB, old, carol, recent, dave, old, frank, old);
        List<AccountId> due = InactiveAccounts.due(balances, lastActive, Set.of(BOB), now, 30);
        assertEquals(Set.of(AccountId.player(ALICE), AccountId.player(frank)), Set.copyOf(due));
        assertTrue(InactiveAccounts.due(balances, lastActive, Set.of(), now, 0).isEmpty(), "0 days means off");
    }

    @Test void statementLinesShowTheViewersSideAndTheOtherParty() {
        Transaction tx = new Transaction(7, Instant.parse("2026-12-17T12:00:00Z"), "pay", ALICE.toString(), "Tax $0.25", 0, List.of(
            new Posting(new Holding(AccountId.player(ALICE), "coins"), -1000),
            new Posting(new Holding(AccountId.player(BOB), "coins"), 975),
            new Posting(new Holding(AccountId.TAX, "coins"), 25)));
        Map<AccountId, String> names = Map.of(AccountId.player(ALICE), "Alice", AccountId.player(BOB), "Bob", AccountId.TAX, "tax");
        Map<String, Currency> currencies = Map.of("coins", COINS);
        assertEquals("2026-12-17 12:00  #7  pay  -$10.00 to Bob, tax  \"Tax $0.25\"",
            Statement.line(tx, AccountId.player(ALICE), names::get, currencies, ZoneOffset.UTC));
        assertEquals("2026-12-17 12:00  #7  pay  +$9.75 from Alice  \"Tax $0.25\"",
            Statement.line(tx, AccountId.player(BOB), names::get, currencies, ZoneOffset.UTC));
        List<String> details = Statement.details(tx, names::get, currencies, ZoneOffset.UTC);
        assertTrue(details.get(0).contains("by Alice"), details.get(0));
        assertEquals(4, details.size());
    }

    @Test void byIsReadAsAPlayerAnAccountOrPlainText() {
        assertEquals(AccountId.player(ALICE), Statement.byAccount(ALICE.toString()));
        assertEquals(AccountId.SERVER, Statement.byAccount("system:server"));
        assertEquals(AccountId.system("console"), Statement.byAccount("console"));
        assertEquals(AccountId.system("unknown"), Statement.byAccount(""));
    }
}
