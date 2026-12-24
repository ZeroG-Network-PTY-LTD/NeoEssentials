package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.AccountRef;
import com.zerog.neoessentials.api.economy.PaymentReason;
import com.zerog.neoessentials.api.economy.PaymentRequest;
import com.zerog.neoessentials.api.economy.PaymentResult;
import com.zerog.neoessentials.api.economy.Refusal;
import com.zerog.neoessentials.api.economy.event.PaymentAttemptEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.bank.AccountId;
import com.zerog.neoessentials.bank.Payment;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.CAROL;
import static com.zerog.neoessentials.money.api.TestEconomy.pay;
import static org.junit.jupiter.api.Assertions.*;

/** The one way to the bank: cancelling before changes nothing, and what may happen when. */
class PaymentGateTest {
    static final PaymentReason QUEST = PaymentReason.of("mymod", "quest.reward");

    @TempDir Path dir;

    ApiEconomy api(TestEconomy economy) {
        ApiEconomy api = new ApiEconomy(() -> "off for the test");
        api.attach(economy);
        return api;
    }

    @Test void aCancelledPaymentChangesNothingAndIsRecorded() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                if (event.involves(BOB)) event.cancel("Bob is frozen");
            });
            long seq = e.bank.lastSeq();
            PaymentGate.Outcome out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 500).note("lunch"), false));
            assertEquals(new Rejected(Reason.CANCELLED, null), out.result());
            assertEquals("Bob is frozen", out.message());
            assertEquals(seq, e.bank.lastSeq(), "nothing was written to the ledger");
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(0, e.balance(BOB));
            assertEquals(1, e.refused.size());
            assertEquals("lunch; cancelled: Bob is frozen", e.refused.get(0).note());
            assertEquals(Reason.CANCELLED, e.refused.get(0).why().why());
        }
    }

    @Test void aListenerThatThrowsCountsAsACancel() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.bus.addListener(PaymentAttemptEvent.class, event -> { throw new IllegalStateException("bug in a mod"); });
            long seq = e.bank.lastSeq();
            PaymentResult r = e.onServer(() -> api(e).payNow(PaymentRequest.transfer(QUEST, ALICE, BOB, new BigDecimal("5"))));
            assertInstanceOf(PaymentResult.Refused.class, r);
            assertEquals(Refusal.CANCELLED, ((PaymentResult.Refused) r).refusal());
            assertEquals(seq, e.bank.lastSeq());
            assertEquals(10_000, e.balance(ALICE));
            assertEquals(1, e.refused.size());
        }
    }

    @Test void tooManyDecimalsIsRefusedWithoutAnyEvent() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicInteger events = new AtomicInteger();
            e.bus.addListener(PaymentAttemptEvent.class, event -> events.incrementAndGet());
            PaymentResult r = e.onServer(() -> api(e).payNow(PaymentRequest.give(QUEST, ALICE, new BigDecimal("1.005"))));
            assertEquals(Refusal.INVALID_AMOUNT, ((PaymentResult.Refused) r).refusal());
            assertEquals(0, events.get());
            assertEquals(10_000, e.balance(ALICE), "never rounded and paid");
        }
    }

    @Test void severalMovesHappenAllOrNothing() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            PaymentRequest both = PaymentRequest.builder(QUEST)
                .move(com.zerog.neoessentials.api.economy.AccountRef.player(ALICE), com.zerog.neoessentials.api.economy.AccountRef.player(BOB), new BigDecimal("5"))
                .move(com.zerog.neoessentials.api.economy.AccountRef.player(ALICE), com.zerog.neoessentials.api.economy.AccountRef.tax(), new BigDecimal("500"))
                .build();
            long seq = e.bank.lastSeq();
            PaymentResult r = e.onServer(() -> api(e).payNow(both));
            assertEquals(Refusal.INSUFFICIENT_FUNDS, ((PaymentResult.Refused) r).refusal());
            assertEquals(seq, e.bank.lastSeq());
            assertEquals(0, e.balance(BOB), "the first move did not happen either");
        }
    }

    @Test void whileTheEconomyIsOffEverythingRefuses() throws Exception {
        ApiEconomy off = new ApiEconomy(() -> "The economy is turned off in config.json");
        PaymentResult now = off.payNow(PaymentRequest.give(QUEST, ALICE, BigDecimal.ONE));
        assertEquals(Refusal.ECONOMY_OFF, ((PaymentResult.Refused) now).refusal());
        assertEquals("The economy is turned off in config.json", ((PaymentResult.Refused) now).message());
        PaymentResult later = off.pay(PaymentRequest.give(QUEST, ALICE, BigDecimal.ONE)).get(5, TimeUnit.SECONDS);
        assertEquals(Refusal.ECONOMY_OFF, ((PaymentResult.Refused) later).refusal());
        assertFalse(off.isAvailable());
        assertTrue(off.balance(ALICE).isEmpty());
        assertTrue(off.currencies().isEmpty());
    }

    @Test void payNowOffTheServerThreadThrows() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            ApiEconomy api = api(e);
            assertThrows(IllegalStateException.class, () -> api.payNow(PaymentRequest.give(QUEST, ALICE, BigDecimal.ONE)));
            assertEquals(10_000, e.balance(ALICE));
        }
    }

    @Test void payFromAnotherThreadRunsOnTheServerThreadAndFiresTheEventThere() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            List<Thread> seen = new CopyOnWriteArrayList<>();
            e.bus.addListener(PaymentAttemptEvent.class, event -> seen.add(Thread.currentThread()));
            PaymentResult r = api(e).pay(PaymentRequest.give(QUEST, ALICE, new BigDecimal("2.50"))).get(10, TimeUnit.SECONDS);
            assertTrue(r.ok(), r.toString());
            assertEquals(List.of(e.serverThread()), seen);
            assertEquals(10_250, e.balance(ALICE));
        }
    }

    @Test void aPaymentInsideAnAttemptListenerThrows() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicReference<RuntimeException> thrown = new AtomicReference<>();
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                try {
                    e.gate.pay(pay(BOB, ALICE, 1), false);
                } catch (RuntimeException ex) {
                    thrown.set(ex);
                }
            });
            PaymentGate.Outcome out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertInstanceOf(IllegalStateException.class, thrown.get());
            assertTrue(out.result().ok(), "the outer payment goes on");
            assertEquals(9_900, e.balance(ALICE));
        }
    }

    @Test void missingAccountsOpenOnlyAfterTheEventAllowedIt() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicInteger cancels = new AtomicInteger(1);
            e.bus.addListener(PaymentAttemptEvent.class, event -> {
                if (cancels.getAndDecrement() > 0) event.cancel("not yet");
            });
            ApiEconomy api = api(e);
            long seq = e.bank.lastSeq();
            PaymentResult first = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, CAROL, new BigDecimal("3"))));
            assertEquals(Refusal.CANCELLED, ((PaymentResult.Refused) first).refusal());
            assertEquals("not yet", ((PaymentResult.Refused) first).message());
            assertEquals(seq, e.bank.lastSeq());
            assertTrue(e.bank.balance(AccountId.player(CAROL), TestEconomy.COINS).isEmpty(), "no account was opened");

            PaymentResult second = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, CAROL, new BigDecimal("3"))));
            assertTrue(second.ok(), second.toString());
            assertEquals(300, e.balance(CAROL));
        }
    }

    /** Opening an account is part of the payment: refused by the bank, nothing is opened or told. */
    @Test void aRefusedPaymentOpensNoAccount() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.startingUnits.put(TestEconomy.COINS, 100L);
            ApiEconomy api = api(e);
            e.onServer(() -> { e.after.drain(); return null; });
            AtomicInteger told = new AtomicInteger();
            e.bus.addListener(TransactionCommittedEvent.class, event -> told.incrementAndGet());
            long seq = e.bank.lastSeq();

            // The maximum is $10,000.00; Carol would start with $1.00 and get $9,999.50 more.
            PaymentResult tooMuch = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, CAROL, new BigDecimal("9999.50"))));
            assertEquals(Refusal.ABOVE_MAXIMUM, ((PaymentResult.Refused) tooMuch).refusal());
            // Bob has nothing, so he can't pay Carol, whose account could be opened.
            PaymentResult broke = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.player(BOB), AccountRef.player(CAROL), BigDecimal.ONE).openMissingAccounts().build()));
            assertEquals(Refusal.INSUFFICIENT_FUNDS, ((PaymentResult.Refused) broke).refusal());

            assertEquals(seq, e.bank.lastSeq(), "nothing was written");
            assertTrue(e.bank.balance(AccountId.player(CAROL), TestEconomy.COINS).isEmpty(), "no account was opened");
            assertEquals(0, told.get());

            PaymentResult fine = e.onServer(() -> api.payNow(PaymentRequest.give(QUEST, CAROL, new BigDecimal("5"))));
            assertTrue(fine.ok(), fine.toString());
            assertEquals(600, e.balance(CAROL), "the starting $1.00, then $5.00");
            assertEquals(seq + 2, e.bank.lastSeq(), "the opening, then the payment");
        }
    }

    @Test void playersArePaidAndChargedInAnotherCurrency() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.startingUnits.put(TestEconomy.GEMS, 2L);
            ApiEconomy api = api(e);
            AccountRef alice = AccountRef.player(ALICE);
            assertTrue(api.balance(alice, "gems").isEmpty(), "no gems holding before the first payment in gems");

            PaymentResult paid = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.server(), alice, new BigDecimal("5"), "gems").build()));
            assertTrue(paid.ok(), paid.toString());
            assertEquals(Optional.of(new BigDecimal("7")), api.balance(alice, "gems"), "2 to start with, then 5");

            PaymentResult spent = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(alice, AccountRef.player(BOB), new BigDecimal("3"), "gems").build()));
            assertTrue(spent.ok(), spent.toString());
            assertEquals(Optional.of(new BigDecimal("4")), api.balance(alice, "gems"));
            assertEquals(Optional.of(new BigDecimal("5")), api.balance(AccountRef.player(BOB), "gems"), "Bob's holding opened with 2");
            assertEquals(10_000, e.balance(ALICE), "the main currency is untouched");

            // Carol has no account at all: only with openMissingAccounts.
            PaymentResult none = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.server(), AccountRef.player(CAROL), BigDecimal.ONE, "gems").build()));
            assertEquals(Refusal.NO_ACCOUNT, ((PaymentResult.Refused) none).refusal());
            assertTrue(e.bank.balance(AccountId.player(CAROL), TestEconomy.GEMS).isEmpty());
            PaymentResult opened = e.onServer(() -> api.payNow(PaymentRequest.builder(QUEST)
                .move(AccountRef.server(), AccountRef.player(CAROL), BigDecimal.ONE, "gems").openMissingAccounts().build()));
            assertTrue(opened.ok(), opened.toString());
            assertEquals(Optional.of(new BigDecimal("3")), api.balance(AccountRef.player(CAROL), "gems"));
            assertTrue(api.balance(CAROL).isPresent(), "and her account in the main currency");
        }
    }

    /** The money has moved: whatever an after-listener throws, the caller gets its result and hands over. */
    @Test void nothingAnAfterListenerThrowsReachesThePayer() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.onServer(() -> { e.after.drain(); return null; });
            AtomicInteger calls = new AtomicInteger();
            e.bus.addListener(TransactionCommittedEvent.class, event -> {
                switch (calls.incrementAndGet()) {
                    case 1 -> throw new NoClassDefFoundError("some/optional/Mod");
                    case 2 -> sneakyThrow(new java.io.IOException("a checked exception, thrown sneakily"));
                    default -> throw new AssertionError("an assert in a mod");
                }
            });
            for (int i = 1; i <= 3; i++) {
                PaymentGate.Outcome out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
                assertTrue(out.result().ok(), out.toString());
            }
            assertEquals(3, calls.get(), "the listener was told of each payment");
            assertEquals(9_700, e.balance(ALICE));
            assertEquals(0, e.after.queued());
        }
    }

    @SuppressWarnings("unchecked")
    static <T extends Throwable> void sneakyThrow(Throwable t) throws T {
        throw (T) t;
    }

    @Test void theEventShowsTheWholePayment() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicReference<PaymentAttemptEvent> seen = new AtomicReference<>();
            e.bus.addListener(PaymentAttemptEvent.class, seen::set);
            Payment shop = Payment.of("shop.buy", ALICE.toString())
                .move(AccountId.player(ALICE), AccountId.player(BOB), TestEconomy.COINS, 950)
                .move(AccountId.player(ALICE), AccountId.TAX, TestEconomy.COINS, 50).note("2x diamond");
            e.onServer(() -> e.gate.pay(shop, false));
            PaymentAttemptEvent event = seen.get();
            assertEquals("neoessentials:shop.buy", event.reason());
            assertEquals(ALICE.toString(), event.causedBy());
            assertEquals("2x diamond", event.note());
            assertEquals(2, event.moves().size());
            assertEquals(new BigDecimal("-10.00"), event.changes().get(0).change(), "Alice's net change");
            assertEquals("coins", event.changes().get(0).currency());
            assertTrue(event.involves(BOB));
            assertFalse(event.involves(CAROL));
        }
    }
}
