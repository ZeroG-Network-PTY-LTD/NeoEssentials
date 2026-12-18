package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.event.EconomyDepositEvent;
import com.zerog.neoessentials.api.event.EconomyWithdrawEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.pay;
import static org.junit.jupiter.api.Assertions.*;

/** The old deposit and withdraw events keep working as before the new API. */
@SuppressWarnings("deprecation")
class LegacyEventsTest {
    @TempDir Path dir;

    @Test void cancellingTheOldWithdrawEventStillRefusesWithNothingChanged() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.bus.addListener(EconomyWithdrawEvent.class, event -> {
                if (event.getPlayerId().equals(ALICE)) event.setCanceled(true);
            });
            long seq = e.bank.lastSeq();
            var out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 500), false));
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(ALICE)), out.result());
            assertEquals(seq, e.bank.lastSeq());
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(1, e.refused.size());
        }
    }

    @Test void cancellingTheOldDepositEventStillRefusesWithNothingChanged() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            List<BigDecimal> amounts = new CopyOnWriteArrayList<>();
            e.bus.addListener(EconomyDepositEvent.class, event -> {
                amounts.add(event.getBigDecimalAmount());
                event.setCanceled(true);
            });
            var out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 500), false));
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(BOB)), out.result());
            assertEquals(List.of(new BigDecimal("5.00")), amounts);
            assertEquals(0, e.balance(BOB));
        }
    }

    /** Like a throwing PaymentAttemptEvent listener: refused, nothing changed, and nothing thrown at the payer. */
    @Test void anOldListenerThatThrowsRefusesWithNothingChanged() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.bus.addListener(EconomyWithdrawEvent.class, event -> { throw new NullPointerException("an old mod's bug"); });
            long seq = e.bank.lastSeq();
            var out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 500), false));
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(ALICE)), out.result());
            assertEquals(seq, e.bank.lastSeq());
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(1, e.refused.size());
            // Off the server thread too, where Vault pays.
            assertEquals(Reason.CANCELLED, ((Rejected) e.gate.pay(pay(ALICE, BOB, 500), false).result()).why());
            assertEquals(seq, e.bank.lastSeq());
        }
    }

    /** Vault and the old synchronous APIs may pay from any thread; the old events still fire there, the new one can't. */
    @Test void offTheServerThreadOnlyTheOldEventsFire() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicInteger attempts = new AtomicInteger();
            List<Thread> withdrawThreads = new CopyOnWriteArrayList<>();
            e.bus.addListener(PaymentAttemptEvent.class, event -> attempts.incrementAndGet());
            e.bus.addListener(EconomyWithdrawEvent.class, event -> withdrawThreads.add(Thread.currentThread()));
            var out = e.gate.pay(pay(ALICE, BOB, 500), false);
            assertTrue(out.result().ok());
            assertEquals(0, attempts.get());
            assertEquals(List.of(Thread.currentThread()), withdrawThreads);
            assertEquals(3, e.after.queued(), "the two openings and the payment wait for the server thread");
        }
    }
}
