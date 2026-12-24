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

    /**
     * Vault and the old synchronous APIs may pay from any thread. The payment moves to the server
     * thread, so the new event and the old ones both fire there, and the caller gets the answer.
     */
    @Test void offTheServerThreadEveryEventFiresOnTheServerThread() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            List<Thread> attemptThreads = new CopyOnWriteArrayList<>();
            List<Thread> withdrawThreads = new CopyOnWriteArrayList<>();
            e.bus.addListener(PaymentAttemptEvent.class, event -> attemptThreads.add(Thread.currentThread()));
            e.bus.addListener(EconomyWithdrawEvent.class, event -> withdrawThreads.add(Thread.currentThread()));
            var out = e.gate.pay(pay(ALICE, BOB, 500), false);
            assertTrue(out.result().ok(), out.toString());
            assertEquals(List.of(e.serverThread()), attemptThreads);
            assertEquals(List.of(e.serverThread()), withdrawThreads);
            assertEquals(0, e.after.queued(), "told on the server thread right after the payment");
            assertEquals(9_500, e.balance(ALICE));
        }
    }
}
