package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.AccountOpeningEvent;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Bank;
import com.zerog.neoessentials.bank.FileLedger;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.CAROL;
import static com.zerog.neoessentials.money.api.TestEconomy.COINS;
import static com.zerog.neoessentials.money.api.TestEconomy.pay;
import static org.junit.jupiter.api.Assertions.*;

/**
 * The before-events added for what had none: account openings, {@code /bank undo}, and payments
 * from other threads (Vault, the old APIs, the dashboard), which now run on the server thread.
 */
class BeforeHooksTest {
    @TempDir Path dir;

    // Payments from other threads

    @Test void aPaymentFromAnotherThreadIsAskedOnTheServerThread() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            List<Thread> asked = new CopyOnWriteArrayList<>();
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                asked.add(Thread.currentThread());
                if (event.note().equals("frozen")) event.cancel("Alice is frozen");
            });
            PaymentGate.Outcome fine = e.gate.pay(pay(ALICE, BOB, 100), false);
            assertTrue(fine.result().ok(), fine.toString());
            PaymentGate.Outcome vetoed = e.gate.pay(pay(ALICE, BOB, 100).note("frozen"), false);
            assertEquals(new Rejected(Reason.CANCELLED, null), vetoed.result());
            assertEquals("Alice is frozen", vetoed.message());
            assertEquals(List.of(e.serverThread(), e.serverThread()), asked);
            assertEquals(9_900, e.balance(ALICE));
        }
    }

    /** A server thread that never gets to it: the caller hears so, and the payment can't happen later. */
    @Test void aPaymentTheServerThreadDoesNotTakeInTimeIsRefusedForGood() throws Exception {
        try (TestEconomy e = new TestEconomy(new FileLedger(dir), Duration.ofMillis(200)).withAliceAndBob()) {
            CountDownLatch release = new CountDownLatch(1);
            e.server.execute(() -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            long seq = e.bank.lastSeq();
            PaymentGate.Outcome out = e.gate.pay(pay(ALICE, BOB, 100).note("lunch"), false);
            assertEquals(new Rejected(Reason.CANCELLED, null), out.result());
            assertTrue(out.message().contains("did not take it"), out.message());
            assertEquals(1, e.refused.size(), "written to the refused records");
            assertTrue(e.refused.get(0).note().startsWith("lunch; cancelled: "));

            release.countDown();
            e.onServer(() -> null);
            assertEquals(seq, e.bank.lastSeq(), "the called-off payment never ran");
            assertEquals(10_000, e.balance(ALICE));
        }
    }

    /** Setting a balance reads it first, so it runs on the server thread too; a timeout is recorded like a payment's. */
    @Test void balanceWorkTheServerThreadDoesNotTakeInTimeIsRecordedAsRefused() throws Exception {
        try (TestEconomy e = new TestEconomy(new FileLedger(dir), Duration.ofMillis(200)).withAliceAndBob()) {
            CountDownLatch release = new CountDownLatch(1);
            e.server.execute(() -> {
                try {
                    release.await(10, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                    Thread.currentThread().interrupt();
                }
            });
            AtomicInteger ran = new AtomicInteger();
            PaymentResult out = e.gate.withBalances("eco", "dashboard:admin", "set balance to $5.00", AccountId.player(ALICE),
                () -> {
                    ran.incrementAndGet();
                    return e.gate.pay(pay(ALICE, BOB, 9_500), false).result();
                }, PaymentGate.Outcome::result);
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(ALICE)), out);
            assertEquals(1, e.refused.size(), "written to the refused records, as a payment's timeout is");
            assertEquals("eco", e.refused.get(0).reason());
            assertEquals("dashboard:admin", e.refused.get(0).by());
            assertTrue(e.refused.get(0).note().startsWith("set balance to $5.00; cancelled: "), e.refused.get(0).note());

            release.countDown();
            e.onServer(() -> null);
            assertEquals(0, ran.get(), "the called-off work never ran");
            assertEquals(10_000, e.balance(ALICE));
        }
    }

    @Test void balanceWorkRunsOnTheServerThread() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicReference<Thread> on = new AtomicReference<>();
            PaymentResult out = e.gate.withBalances("eco", "test", "", AccountId.player(ALICE), () -> {
                on.set(Thread.currentThread());
                return e.gate.pay(pay(ALICE, BOB, 100), false).result();
            }, PaymentGate.Outcome::result);
            assertTrue(out.ok(), out.toString());
            assertSame(e.serverThread(), on.get());
            assertTrue(e.refused.isEmpty());
        }
    }

    // Account openings

    @Test void aModCanRefuseAnAccountOpening() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir)) {
            e.startingUnits.put(COINS, 250L);
            AtomicReference<AccountOpeningEvent> seen = new AtomicReference<>();
            e.bus.addListener(AccountOpeningEvent.class, event -> {
                seen.set(event);
                if (event.player().equals(CAROL)) event.cancel("Guests get no account");
            });
            PaymentGate.Outcome refused = e.onServer(() -> e.gate.open(CAROL, "join"));
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(CAROL)), refused.result());
            assertEquals("Guests get no account", refused.message());
            assertTrue(e.bank.balance(AccountId.player(CAROL), COINS).isEmpty(), "no account");
            assertEquals(0, e.bank.lastSeq(), "nothing written");

            PaymentGate.Outcome opened = e.onServer(() -> e.gate.open(ALICE, "join"));
            assertTrue(opened.result().ok(), opened.toString());
            assertEquals(250, e.balance(ALICE));
            AccountOpeningEvent event = seen.get();
            assertEquals(ALICE, event.player());
            assertEquals("coins", event.currency());
            assertEquals(new BigDecimal("2.50"), event.startingBalance());
            assertEquals("join", event.causedBy());
            assertFalse(event.forPayment());

            assertEquals(new Rejected(Reason.ACCOUNT_EXISTS, AccountId.player(ALICE)), e.onServer(() -> e.gate.open(ALICE, "join")).result());
        }
    }

    @Test void anOpeningAskedForOnAnotherThreadIsAskedOnTheServerThread() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir)) {
            List<Thread> asked = new CopyOnWriteArrayList<>();
            e.bus.addListener(AccountOpeningEvent.class, event -> asked.add(Thread.currentThread()));
            assertTrue(e.gate.open(ALICE, "vault").result().ok());
            assertEquals(List.of(e.serverThread()), asked);
        }
    }

    @Test void anOpeningListenerThatThrowsKeepsTheAccountClosed() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir)) {
            e.bus.addListener(AccountOpeningEvent.class, event -> { throw new IllegalStateException("bug in a mod"); });
            PaymentGate.Outcome out = e.onServer(() -> e.gate.open(ALICE, "join"));
            assertEquals(Reason.CANCELLED, ((Rejected) out.result()).why());
            assertTrue(e.bank.balance(AccountId.player(ALICE), COINS).isEmpty());
        }
    }

    /** Opening as part of a payment: asked first, and a refusal stops the whole payment. */
    @Test void refusingAnOpeningForAPaymentRefusesThePayment() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            List<String> order = new CopyOnWriteArrayList<>();
            AtomicInteger refuse = new AtomicInteger(1);
            e.bus.addListener(AccountOpeningEvent.class, event -> {
                order.add("opening " + event.forPayment());
                if (refuse.getAndDecrement() > 0) event.cancel("not Carol");
            });
            e.bus.addListener(PaymentAttemptEvent.class, event -> order.add("payment"));
            long seq = e.bank.lastSeq();
            Payment toCarol = pay(ALICE, CAROL, 100);

            PaymentGate.Outcome refused = e.onServer(() -> e.gate.pay(toCarol, true));
            assertEquals(new Rejected(Reason.CANCELLED, AccountId.player(CAROL)), refused.result());
            assertEquals("not Carol", refused.message());
            assertEquals(List.of("opening true"), order, "the payment was never asked");
            assertEquals(seq, e.bank.lastSeq());
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(1, e.refused.size());

            order.clear();
            assertTrue(e.onServer(() -> e.gate.pay(pay(ALICE, CAROL, 100), true)).result().ok());
            assertEquals(List.of("opening true", "payment"), order);
            assertEquals(100, e.balance(CAROL));

            order.clear();
            assertTrue(e.onServer(() -> e.gate.pay(pay(ALICE, CAROL, 100), true)).result().ok());
            assertEquals(List.of("payment"), order, "an account that exists is not opened again");
        }
    }

    // /bank undo

    @Test void anUndoIsAskedLikeAPaymentAndCanBeCancelled() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentResult.Completed paid = (PaymentResult.Completed) e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 700), false).result());
            long paidSeq = paid.transaction().seq();
            AtomicReference<PaymentAttemptEvent> seen = new AtomicReference<>();
            AtomicInteger cancels = new AtomicInteger(1);
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                seen.set(event);
                if (cancels.getAndDecrement() > 0) event.cancel("Bob's account is frozen");
            });
            Bank.Reversal found = e.bank.findReversal(paidSeq);
            assertNull(found.refused());
            long seq = e.bank.lastSeq();

            PaymentGate.Outcome vetoed = e.onServer(() -> e.gate.undo(found.original(), "admin"));
            assertEquals(new Rejected(Reason.CANCELLED, null), vetoed.result());
            assertEquals("Bob's account is frozen", vetoed.message());
            assertEquals(seq, e.bank.lastSeq(), "nothing written");
            assertEquals(700, e.balance(BOB));
            assertEquals("reversal", e.refused.get(e.refused.size() - 1).reason());

            PaymentAttemptEvent event = seen.get();
            assertEquals("neoessentials:reversal", event.reason());
            assertEquals(paidSeq, event.reverses());
            assertEquals("Undo of #" + paidSeq, event.note());
            assertEquals("admin", event.causedBy());
            assertEquals(new BigDecimal("-7.00"), event.changes().stream()
                .filter(c -> c.account() instanceof com.zerog.neoessentials.api.economy.AccountRef.Player p && p.uuid().equals(BOB))
                .findFirst().orElseThrow().change(), "Bob pays the money back");

            List<Long> told = new CopyOnWriteArrayList<>();
            e.bus.addListener(TransactionCommittedEvent.class, c -> told.add(c.transaction().reverses()));
            PaymentGate.Outcome undone = e.onServer(() -> e.gate.undo(found.original(), "admin"));
            assertTrue(undone.result().ok(), undone.toString());
            assertEquals(0, e.balance(BOB));
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(List.of(paidSeq), told, "listeners hear of the undo right away");
        }
    }

    /** Found before another undo landed: the second one is still refused, without reading the ledger again. */
    @Test void anUndoFoundBeforeAnotherUndoIsRefused() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentResult.Completed paid = (PaymentResult.Completed) e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 700), false).result());
            Bank.Reversal first = e.bank.findReversal(paid.transaction().seq());
            Bank.Reversal second = e.bank.findReversal(paid.transaction().seq());
            assertTrue(e.onServer(() -> e.gate.undo(first.original(), "admin")).result().ok());
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null), e.onServer(() -> e.gate.undo(second.original(), "admin")).result());
            assertEquals(new Rejected(Reason.ALREADY_REVERSED, null), e.bank.findReversal(paid.transaction().seq()).refused());
            assertEquals(new Rejected(Reason.NO_SUCH_TRANSACTION, null), e.bank.findReversal(999).refused());
        }
    }
}
