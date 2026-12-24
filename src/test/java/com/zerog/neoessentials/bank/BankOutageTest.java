package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import com.zerog.neoessentials.bank.PaymentResult.Unconfirmed;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Predicate;

import static com.zerog.neoessentials.bank.BankTest.ALICE;
import static com.zerog.neoessentials.bank.BankTest.BOB;
import static com.zerog.neoessentials.bank.BankTest.COINS;
import static com.zerog.neoessentials.bank.BankTest.GEMS;
import static com.zerog.neoessentials.bank.BankTest.RULES;
import static com.zerog.neoessentials.bank.BankTest.balance;
import static com.zerog.neoessentials.bank.BankTest.pay;
import static org.junit.jupiter.api.Assertions.*;

/**
 * A shared ledger whose storage stops answering, as a MySQL database does when it goes down. The
 * bank must then refuse payments at once instead of waiting for the storage every time, and let
 * them through again by itself once the storage answers.
 */
class BankOutageTest {
    static final Rejected STORAGE_FAILED = new Rejected(Reason.STORAGE_FAILED, null);

    /** A shared ledger in memory. While {@code down}, every call waits {@code timeoutMillis} and then fails, like a database timeout. */
    static final class Flaky implements Ledger {
        final List<Transaction> saved = new ArrayList<>();
        volatile boolean down;
        /** Fails like {@code down}, but only for appends: the storage answers reads, and refuses the write with an error. */
        volatile boolean refusesWrites;
        /** The next append is saved, then fails as if its answer was lost, and the storage is down. */
        volatile boolean loseNextAnswer;
        volatile long timeoutMillis = 300;
        final AtomicInteger appends = new AtomicInteger();
        /** Let go by the test while {@link #arrived} waits. */
        volatile CountDownLatch arrivedGate;
        final CountDownLatch arrivedWaiting = new CountDownLatch(1);

        private void timeoutIfDown() throws IOException {
            if (!down) return;
            try {
                Thread.sleep(timeoutMillis);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            throw new Unreachable("test: the storage does not answer", null);
        }

        @Override public State load() { return new State(0, Map.of()); }

        @Override public void append(Transaction tx) throws IOException {
            appends.incrementAndGet();
            timeoutIfDown();
            if (refusesWrites) throw new IOException("test: the storage refused the write");
            synchronized (saved) {
                if (tx.seq() != saved.size() + 1) throw new Conflict(tx.seq());
                saved.add(tx);
            }
            if (loseNextAnswer) {
                loseNextAnswer = false;
                down = true;
                throw new InDoubt("test: the answer was lost", null);
            }
        }

        @Override public boolean arrived(Transaction tx) throws IOException {
            CountDownLatch gate = arrivedGate;
            if (gate != null) {
                arrivedWaiting.countDown();
                try {
                    if (!gate.await(30, TimeUnit.SECONDS)) throw new IOException("the test never let it go on");
                } catch (InterruptedException e) {
                    throw new IOException(e);
                }
            }
            if (down) {
                timeoutIfDown();
            }
            synchronized (saved) {
                return saved.size() >= tx.seq() && saved.get((int) tx.seq() - 1).equals(tx);
            }
        }

        @Override public void readAfter(long seq, Predicate<Transaction> visitor) throws IOException {
            timeoutIfDown();
            List<Transaction> copy;
            synchronized (saved) { copy = new ArrayList<>(saved); }
            for (Transaction tx : copy) if (tx.seq() > seq && !visitor.test(tx)) return;
        }

        @Override public void scan(Predicate<Transaction> visitor) throws IOException {
            timeoutIfDown();
            List<Transaction> copy;
            synchronized (saved) { copy = new ArrayList<>(saved); }
            for (int i = copy.size() - 1; i >= 0; i--) if (!visitor.test(copy.get(i))) return;
        }

        @Override public boolean shared() { return true; }
        @Override public boolean checkpointDue() { return false; }
        @Override public void checkpoint(State state) {}
        @Override public void close() {}
    }

    static Bank bank(Flaky ledger) throws IOException {
        return BankTest.withAliceAndBob(new Bank(ledger, RULES, List.of(COINS, GEMS), Clock.systemUTC()));
    }

    static long millis(Runnable r) {
        long start = System.nanoTime();
        r.run();
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
    }

    @Test void onceTheStorageIsKnownDownPaymentsAreRefusedAtOnceWithoutTryingIt() throws Exception {
        Flaky ledger = new Flaky();
        try (Bank bank = bank(ledger)) {
            ledger.down = true;
            // The first refusal may wait for the storage (unless the sync thread found out first).
            assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, BOB, 100)));
            assertTrue(bank.storageDown());
            int tries = ledger.appends.get();
            for (int i = 0; i < 20; i++) {
                PaymentResult[] result = new PaymentResult[1];
                long took = millis(() -> result[0] = bank.pay(pay(ALICE, BOB, 1)));
                assertEquals(STORAGE_FAILED, result[0]);
                assertTrue(took < 100, "a refusal took " + took + " ms");
            }
            assertEquals(tries, ledger.appends.get(), "the storage was tried again while known down");
            assertEquals(10_000, balance(bank, ALICE));
            assertEquals(0, balance(bank, BOB));
        }
    }

    @Test void paymentsGoThroughAgainOnceTheStorageAnswers() throws Exception {
        Flaky ledger = new Flaky();
        List<String> notices = new CopyOnWriteArrayList<>();
        try (Bank bank = bank(ledger)) {
            bank.addListener(new BankListener() {
                @Override public void notice(String text) { notices.add(text); }
            });
            ledger.down = true;
            assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, BOB, 100)));
            assertTrue(bank.storageDown());
            ledger.down = false;
            // The sync thread checks about once a second; calling it here does the same at once.
            bank.sync();
            assertFalse(bank.storageDown());
            assertTrue(bank.pay(pay(ALICE, BOB, 100)).ok());
            assertEquals(100, balance(bank, BOB));
            assertTrue(notices.stream().anyMatch(n -> n.contains("not answering")), notices.toString());
            assertTrue(notices.stream().anyMatch(n -> n.contains("answers again")), notices.toString());
        }
    }

    @Test void theSyncThreadRecoversByItselfWithoutAnyPayment() throws Exception {
        Flaky ledger = new Flaky();
        try (Bank bank = bank(ledger)) {
            ledger.down = true;
            assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, BOB, 100)));
            ledger.down = false;
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
            while (bank.storageDown() && System.nanoTime() < deadline) Thread.sleep(50);
            assertFalse(bank.storageDown(), "the bank did not notice the storage was back");
            assertTrue(bank.pay(pay(ALICE, BOB, 1)).ok());
        }
    }

    @Test void aFailedReadMarksTheStorageDownBeforeAnyPaymentWaits() throws Exception {
        Flaky ledger = new Flaky();
        try (Bank bank = bank(ledger)) {
            ledger.down = true;
            bank.sync();
            assertTrue(bank.storageDown());
            int tries = ledger.appends.get();
            long took = millis(() -> assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, BOB, 1))));
            assertTrue(took < 100, "the refusal took " + took + " ms");
            assertEquals(tries, ledger.appends.get());
        }
    }

    @Test void aWriteTheStorageRefusedDoesNotStopTheNextPayment() throws Exception {
        Flaky ledger = new Flaky();
        try (Bank bank = bank(ledger)) {
            ledger.refusesWrites = true;
            assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, BOB, 100)));
            // The storage answered, so it is not down; the next payment tries it again.
            assertFalse(bank.storageDown());
            ledger.refusesWrites = false;
            assertTrue(bank.pay(pay(ALICE, BOB, 100)).ok());
        }
    }

    @Test void aRefusalWhileDownOpensNoAccountAndRefusesEveryKindOfPayment() throws Exception {
        Flaky ledger = new Flaky();
        try (Bank bank = bank(ledger)) {
            AccountId carol = AccountId.player(new java.util.UUID(0, 3));
            ledger.down = true;
            bank.sync();
            Map<Holding, Long> open = new HashMap<>();
            open.put(new Holding(carol, COINS.id()), 0L);
            assertEquals(STORAGE_FAILED, bank.pay(pay(ALICE, carol, 5), open));
            assertTrue(bank.balance(carol, COINS).isEmpty());
            assertEquals(STORAGE_FAILED, bank.openAccount(carol, COINS, 0, "test"));
            assertTrue(bank.balance(carol, COINS).isEmpty());
            assertEquals(10_000, balance(bank, ALICE));
        }
    }

    @Test void settlingADoubtDoesNotHoldTheBankWhilePaymentsWait() throws Exception {
        Flaky ledger = new Flaky();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Bank bank = bank(ledger)) {
            ledger.loseNextAnswer = true;
            assertInstanceOf(Unconfirmed.class, bank.pay(pay(ALICE, BOB, 100)));
            // The gate first, so the bank's own sync thread can't settle the doubt before the test looks.
            ledger.arrivedGate = new CountDownLatch(1);
            ledger.down = false;
            Future<?> sync = pool.submit(bank::sync);
            assertTrue(ledger.arrivedWaiting.await(10, TimeUnit.SECONDS));
            // The sync thread is asking the storage about the doubt. A payment must not wait for that.
            Future<PaymentResult> payment = pool.submit(() -> bank.pay(pay(ALICE, BOB, 1)));
            assertEquals(STORAGE_FAILED, payment.get(2, TimeUnit.SECONDS));
            ledger.arrivedGate.countDown();
            sync.get(10, TimeUnit.SECONDS);
            assertEquals(100, balance(bank, BOB), "the payment in doubt was saved, so it counts");
            assertTrue(bank.pay(pay(ALICE, BOB, 1)).ok());
            assertEquals(101, balance(bank, BOB));
        } finally {
            pool.shutdownNow();
        }
    }
}
