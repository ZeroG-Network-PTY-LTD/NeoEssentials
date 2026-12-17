package com.zerog.neoessentials.money.api;

import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent;
import com.zerog.neoessentials.api.economy.event.TransactionCommittedEvent.Origin;
import com.zerog.neoessentials.bank.AccountId;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static com.zerog.neoessentials.money.api.TestEconomy.ALICE;
import static com.zerog.neoessentials.money.api.TestEconomy.BOB;
import static com.zerog.neoessentials.money.api.TestEconomy.pay;
import static org.junit.jupiter.api.Assertions.*;

/** TransactionCommittedEvent: once per transaction, in order, on the server thread, outside the bank's lock. */
class AfterEventsTest {
    @TempDir Path dir;

    @Test void everyTransactionIsToldOnceInLedgerOrder() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir)) {
            List<Long> told = new CopyOnWriteArrayList<>();
            List<Thread> threads = new CopyOnWriteArrayList<>();
            e.bus.addListener(TransactionCommittedEvent.class, event -> {
                told.add(event.transaction().number());
                threads.add(Thread.currentThread());
            });
            e.withAliceAndBob();
            e.onServer(() -> {
                e.gate.pay(pay(ALICE, BOB, 100), false);
                e.gate.pay(pay(ALICE, BOB, 200), false);
                return null;
            });
            e.onServer(() -> { e.after.drain(); e.after.drain(); return null; });
            assertEquals(List.of(1L, 2L, 3L, 4L), told, "the two account openings, then the payments");
            assertTrue(threads.stream().allMatch(t -> t == e.serverThread()));
            assertTrue(e.leaderboardRefreshes.get() >= 1);
        }
    }

    @Test void listenersRunOutsideTheBanksLock() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            AtomicBoolean locked = new AtomicBoolean();
            AtomicInteger count = new AtomicInteger();
            e.bus.addListener(TransactionCommittedEvent.class, event -> {
                count.incrementAndGet();
                if (Thread.holdsLock(e.bank)) locked.set(true);
            });
            e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertEquals(3, count.get(), "posted before pay() returned");
            assertFalse(locked.get());
        }
    }

    @Test void aPaymentInAListenerIsToldAfterItWithoutRecursion() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.onServer(() -> { e.after.drain(); return null; });
            List<String> order = new CopyOnWriteArrayList<>();
            AtomicBoolean inside = new AtomicBoolean();
            AtomicBoolean nested = new AtomicBoolean();
            e.bus.addListener(TransactionCommittedEvent.class, event -> {
                if (!inside.compareAndSet(false, true)) nested.set(true);
                order.add("start " + event.transaction().number());
                // A cashback mod: every payment of Alice gives her a cent back.
                if (event.transaction().reason().equals("neoessentials:pay")) {
                    assertTrue(e.gate.pay(com.zerog.neoessentials.bank.Payment.of("mymod:cashback", "mymod")
                        .move(AccountId.SERVER, AccountId.player(ALICE), TestEconomy.COINS, 1), false).result().ok());
                }
                order.add("end " + event.transaction().number());
                inside.set(false);
            });
            e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertEquals(List.of("start 3", "end 3", "start 4", "end 4"), order);
            assertFalse(nested.get());
            assertEquals(9_901, e.balance(ALICE));
        }
    }

    /**
     * A listener that throws is logged. The payment stands and later transactions are still told.
     * (The NeoForge bus skips the listeners after a throwing one for that one event; that is the bus.)
     */
    @Test void aThrowingListenerStopsNeitherThePaymentNorLaterEvents() throws Exception {
        try (TestEconomy e = TestEconomy.inFolder(dir).withAliceAndBob()) {
            e.onServer(() -> { e.after.drain(); return null; });
            List<Long> second = new CopyOnWriteArrayList<>();
            AtomicBoolean thrown = new AtomicBoolean();
            e.bus.addListener(TransactionCommittedEvent.class, event -> {
                if (thrown.compareAndSet(false, true)) throw new IllegalStateException("bug in a mod");
            });
            e.bus.addListener(TransactionCommittedEvent.class, event -> second.add(event.transaction().number()));
            var out = e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertTrue(out.result().ok());
            assertEquals(9_900, e.balance(ALICE));
            e.onServer(() -> e.gate.pay(pay(ALICE, BOB, 100), false));
            assertEquals(List.of(4L), second);
            assertEquals(0, e.after.queued(), "nothing is left behind");
        }
    }

    @Test void anotherServersTransactionIsToldAsSuch() throws Exception {
        SharedMemoryLedger database = new SharedMemoryLedger();
        try (TestEconomy one = new TestEconomy(database.forServer()).withAliceAndBob();
             TestEconomy two = new TestEconomy(database.forServer())) {
            List<String> toldTwo = new CopyOnWriteArrayList<>();
            two.bus.addListener(TransactionCommittedEvent.class, event ->
                toldTwo.add(event.transaction().number() + " " + event.origin()));
            assertTrue(one.onServer(() -> one.gate.pay(pay(ALICE, BOB, 100), false)).result().ok());
            // Server two pays without having seen #3: the ledger refuses, it catches up and tries again.
            assertTrue(two.onServer(() -> two.gate.pay(pay(BOB, ALICE, 50), false)).result().ok());
            two.onServer(() -> { two.after.drain(); return null; });
            assertEquals(List.of("3 " + Origin.OTHER_SERVER, "4 " + Origin.THIS_SERVER), toldTwo);
        }
    }
}
