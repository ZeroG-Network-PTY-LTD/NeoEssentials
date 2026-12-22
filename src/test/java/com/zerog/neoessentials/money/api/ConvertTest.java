package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentResult;
import com.zerog.neoessentials.api.economy.Refusal;
import com.zerog.neoessentials.api.economy.TransactionRecord;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Holding;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.Transaction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;

class ConvertTest {
    static final UUID ALICE = new UUID(0, 1);

    @Test void accountsMapBothWays() {
        assertEquals(new AccountRef.Player(ALICE), Convert.account(AccountId.player(ALICE)));
        assertEquals(new AccountRef.Server(), Convert.account(AccountId.SERVER));
        assertEquals(new AccountRef.Tax(), Convert.account(AccountId.TAX));
        assertEquals(new AccountRef.Other("team:red"), Convert.account(new AccountId("team", "red")));
        assertEquals(new AccountRef.Other("system:jackpot"), Convert.account(AccountId.system("jackpot")));
        for (AccountId id : List.of(AccountId.player(ALICE), AccountId.SERVER, AccountId.TAX, new AccountId("team", "red"))) {
            assertEquals(id, Convert.account(Convert.account(id)));
        }
    }

    @Test void builtInReasonsGetTheNamespaceModReasonsKeepTheirs() {
        assertEquals("neoessentials:shop.buy", Convert.reason("shop.buy"));
        assertEquals("neoessentials:pay", Convert.reason("pay"));
        assertEquals("mymod:quest.reward", Convert.reason("mymod:quest.reward"));
        assertEquals("mymod:quest.reward", Convert.reason(PaymentReason.of("mymod", "quest.reward")));
    }

    @Test void aTransactionBecomesARecord() {
        Transaction tx = new Transaction(7, Instant.parse("2026-12-17T12:00:00Z"), "auction.buy", ALICE.toString(), "note", 0, List.of(
            new Transaction.Posting(new Holding(AccountId.player(ALICE), "coins"), -1_050),
            new Transaction.Posting(new Holding(AccountId.TAX, "coins"), 50),
            new Transaction.Posting(new Holding(AccountId.SERVER, "lost"), 3)));
        TransactionRecord r = Convert.transaction(tx, TestEconomy.CURRENCIES);
        assertEquals(7, r.number());
        assertEquals("neoessentials:auction.buy", r.reason());
        assertEquals(ALICE.toString(), r.causedBy());
        assertEquals(new TransactionRecord.BalanceChange(new AccountRef.Player(ALICE), "coins", new BigDecimal("-10.50")), r.changes().get(0));
        assertEquals(new BigDecimal("0.50"), r.changes().get(1).change());
        assertEquals(BigDecimal.valueOf(3), r.changes().get(2).change(), "an unknown currency shows its bare units");
        assertTrue(r.involves(ALICE));
    }

    @Test void refusalsKeepTheirMeaning() {
        assertEquals(Refusal.INSUFFICIENT_FUNDS, Convert.refusal(Reason.INSUFFICIENT_FUNDS));
        assertEquals(Refusal.NO_ACCOUNT, Convert.refusal(Reason.NO_ACCOUNT));
        assertEquals(Refusal.ABOVE_MAXIMUM, Convert.refusal(Reason.ABOVE_MAXIMUM));
        assertEquals(Refusal.CANCELLED, Convert.refusal(Reason.CANCELLED));
        assertEquals(Refusal.STORAGE_FAILED, Convert.refusal(Reason.STORAGE_FAILED));
        assertEquals(Refusal.UNKNOWN_CURRENCY, Convert.refusal(Reason.UNKNOWN_CURRENCY));
        assertEquals(Refusal.INVALID_AMOUNT, Convert.refusal(Reason.INVALID_PAYMENT));
        assertEquals(Refusal.OTHER, Convert.refusal(Reason.ALREADY_REVERSED));

        PaymentResult r = Convert.result(new Rejected(Reason.INSUFFICIENT_FUNDS, AccountId.player(ALICE)), "");
        assertEquals(new PaymentResult.Refused(Refusal.INSUFFICIENT_FUNDS, Optional.of(new AccountRef.Player(ALICE)), "insufficient funds"), r);
        PaymentResult cancelled = Convert.result(new Rejected(Reason.CANCELLED, null), "Bob is frozen");
        assertEquals("Bob is frozen", ((PaymentResult.Refused) cancelled).message());
        assertTrue(((PaymentResult.Refused) cancelled).account().isEmpty());
    }
}
