package com.zerog.neoessentials.bank;

import com.zerog.neoessentials.bank.PaymentResult.Completed;
import com.zerog.neoessentials.bank.PaymentResult.Reason;
import com.zerog.neoessentials.bank.PaymentResult.Rejected;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.Random;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.Predicate;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

class BankTest {
    static final Currency COINS = new Currency("coins", "$", 2);
    static final Currency GEMS = new Currency("gems", "G", 0);
    static final AccountRules RULES = AccountRules.between(0, 1_000_000);
    static final AccountId ALICE = AccountId.player(new UUID(0, 1));
    static final AccountId BOB = AccountId.player(new UUID(0, 2));

    @TempDir Path dir;

    Bank bank(Ledger ledger) throws IOException {
        return new Bank(ledger, RULES, List.of(COINS, GEMS), Clock.systemUTC());
    }
    Bank open() throws IOException { return bank(new FileLedger(dir)); }

    static Bank withAliceAndBob(Bank bank) {
        assertTrue(bank.openAccount(ALICE, COINS, 10_000, "test").ok());
        assertTrue(bank.openAccount(BOB, COINS, 0, "test").ok());
        return bank;
    }
    static Payment pay(AccountId from, AccountId to, long units) { return Payment.of("pay", "test").move(from, to, COINS, units); }
    static void rejected(Reason why, AccountId who, PaymentResult result) { assertEquals(new Rejected(why, who), result); }
    static long balance(Bank bank, AccountId who) { return bank.balance(who, COINS).orElseThrow(); }
    static long sum(Bank bank) { return bank.balances(COINS).values().stream().mapToLong(Long::longValue).sum(); }

    /** A copy of the files as a crash would leave them: nothing closed, nothing tidied up. */
    Path crashCopy(String name) throws IOException {
        Path copy = Files.createDirectories(dir.resolveSibling(dir.getFileName() + "-" + name));
        try (Stream<Path> files = Files.list(dir)) {
            for (Path f : files.filter(f -> !f.toString().endsWith(".lock")).toList()) Files.copy(f, copy.resolve(f.getFileName()));
        }
        return copy;
    }
    static Path onlySegment(Path folder) throws IOException {
        try (Stream<Path> files = Files.list(folder)) {
            return files.filter(f -> f.toString().endsWith(".jsonl")).reduce((a, b) -> { throw new AssertionError("several"); }).orElseThrow();
        }
    }

    @Test void paymentMovesMoneyAndSurvivesRestart() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            assertTrue(bank.pay(pay(ALICE, BOB, 2_550)).ok());
        }
        try (Bank bank = open()) {
            assertEquals(7_450, balance(bank, ALICE));
            assertEquals(2_550, balance(bank, BOB));
            assertEquals(0, sum(bank));
        }
    }

    @Test void readingNeverCreatesAnAccount() throws IOException {
        try (Bank bank = open()) {
            assertEquals(OptionalLong.empty(), bank.balance(ALICE, COINS));
            assertTrue(bank.balances(COINS).isEmpty());
            rejected(Reason.NO_ACCOUNT, ALICE, bank.pay(pay(AccountId.SERVER, ALICE, 5)));
        }
    }

    @Test void rejectsBadPaymentsWithoutChangingAnything() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            rejected(Reason.INSUFFICIENT_FUNDS, ALICE, bank.pay(pay(ALICE, BOB, 10_001)));
            rejected(Reason.INVALID_PAYMENT, ALICE, bank.pay(pay(ALICE, BOB, 0)));
            rejected(Reason.INVALID_PAYMENT, ALICE, bank.pay(pay(ALICE, BOB, -5)));
            rejected(Reason.INVALID_PAYMENT, ALICE, bank.pay(pay(ALICE, ALICE, 5)));
            rejected(Reason.INVALID_PAYMENT, null, bank.pay(Payment.of("pay", "test")));
            rejected(Reason.ABOVE_MAXIMUM, BOB, bank.pay(pay(AccountId.SERVER, BOB, 1_000_001)));
            rejected(Reason.INVALID_PAYMENT, AccountId.SERVER, bank.pay(pay(AccountId.SERVER, BOB, Long.MAX_VALUE)));
            rejected(Reason.UNKNOWN_CURRENCY, null, bank.pay(Payment.of("pay", "t").move(ALICE, BOB, new Currency("x", "x", 0), 1)));
            rejected(Reason.ACCOUNT_EXISTS, ALICE, bank.openAccount(ALICE, COINS, 500, "test"));
            assertEquals(10_000, balance(bank, ALICE));
            assertEquals(0, balance(bank, BOB));
        }
    }

    @Test void severalMovesAreAllOrNothing() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            rejected(Reason.INSUFFICIENT_FUNDS, ALICE,
                bank.pay(pay(ALICE, BOB, 9_990).move(ALICE, AccountId.TAX, COINS, 11)));
            assertEquals(0, balance(bank, BOB));
            assertTrue(bank.pay(pay(ALICE, BOB, 9_990).move(ALICE, AccountId.TAX, COINS, 10)).ok());
            assertEquals(0, balance(bank, ALICE));
            assertEquals(10, balance(bank, AccountId.TAX));
        }
    }

    @Test void currenciesAreSeparate() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            rejected(Reason.NO_ACCOUNT, ALICE, bank.pay(Payment.of("pay", "t").move(ALICE, BOB, GEMS, 1)));
            assertTrue(bank.openAccount(ALICE, GEMS, 3, "test").ok());
            assertEquals(3, bank.balance(ALICE, GEMS).orElseThrow());
            assertEquals(10_000, balance(bank, ALICE));
        }
    }

    @Test void aRefusedPaymentOpensNoneOfItsAccounts() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            AccountId carol = AccountId.player(new UUID(0, 3));
            long seq = bank.lastSeq();
            // Carol would start with 100 and get 999,950: above the maximum of 1,000,000.
            rejected(Reason.ABOVE_MAXIMUM, carol, bank.pay(Payment.of("gift", "t").move(AccountId.SERVER, carol, COINS, 999_950),
                Map.of(new Holding(carol, COINS.id()), 100L)));
            assertEquals(seq, bank.lastSeq(), "nothing written");
            assertTrue(bank.balance(carol, COINS).isEmpty(), "no account opened");
            // Bob has 0, so he can't pay Carol 1 even though Carol's account could be opened.
            rejected(Reason.INSUFFICIENT_FUNDS, BOB, bank.pay(pay(BOB, carol, 1), Map.of(new Holding(carol, COINS.id()), 100L)));
            assertEquals(seq, bank.lastSeq());
            assertTrue(bank.balance(carol, COINS).isEmpty());
        }
    }

    @Test void holdingsToOpenAreOpenedFirstWhenThePaymentGoesThrough() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            long seq = bank.lastSeq();
            PaymentResult paid = bank.pay(Payment.of("gift", "t").move(AccountId.SERVER, ALICE, GEMS, 5),
                Map.of(new Holding(ALICE, GEMS.id()), 3L, new Holding(ALICE, COINS.id()), 777L));
            assertTrue(paid.ok(), paid.toString());
            assertEquals(seq + 2, bank.lastSeq(), "one opening, then the payment; the existing coins holding is left alone");
            assertEquals(8, bank.balance(ALICE, GEMS).orElseThrow());
            assertEquals(10_000, balance(bank, ALICE));
        }
    }

    @Test void loweringTheMaximumDoesNotTrapMoney() throws IOException {
        withAliceAndBob(open()).close();
        try (Bank bank = new Bank(new FileLedger(dir), AccountRules.between(0, 100), List.of(COINS), Clock.systemUTC())) {
            assertTrue(bank.pay(pay(ALICE, BOB, 50)).ok());
            rejected(Reason.ABOVE_MAXIMUM, ALICE, bank.pay(pay(BOB, ALICE, 50)));
        }
    }

    @Test void reverseUndoesOnceAndOnlyIfTheMoneyIsStillThere() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            long first = ((Completed) bank.pay(pay(ALICE, BOB, 100))).transaction().seq();
            assertTrue(bank.reverse(first, "admin").ok());
            assertEquals(10_000, balance(bank, ALICE));
            rejected(Reason.ALREADY_REVERSED, null, bank.reverse(first, "admin"));
            rejected(Reason.NO_SUCH_TRANSACTION, null, bank.reverse(999, "admin"));

            long second = ((Completed) bank.pay(pay(ALICE, BOB, 100))).transaction().seq();
            assertTrue(bank.pay(pay(BOB, AccountId.SERVER, 60)).ok());
            rejected(Reason.INSUFFICIENT_FUNDS, BOB, bank.reverse(second, "admin"));
        }
    }

    /**
     * A file ledger whose newest-first reading takes what is there, then waits for the test to let
     * it go before handing it over, like a long read of a big ledger.
     */
    static final class SlowScans implements Ledger {
        final FileLedger real;
        final CountDownLatch scanning;
        final CountDownLatch goOn = new CountDownLatch(1);
        SlowScans(FileLedger real, int scans) { this.real = real; this.scanning = new CountDownLatch(scans); }
        @Override public State load() throws IOException { return real.load(); }
        @Override public void append(Transaction tx) throws IOException { real.append(tx); }
        @Override public boolean checkpointDue() { return real.checkpointDue(); }
        @Override public void checkpoint(State state) throws IOException { real.checkpoint(state); }
        @Override public void readAfter(long seq, Predicate<Transaction> visitor) throws IOException { real.readAfter(seq, visitor); }
        @Override public void close() throws IOException { real.close(); }
        @Override public void scan(Predicate<Transaction> visitor) throws IOException {
            List<Transaction> read = new ArrayList<>();
            real.scan(read::add);
            scanning.countDown();
            try {
                if (!goOn.await(30, TimeUnit.SECONDS)) throw new IOException("the test never let the scan go on");
            } catch (InterruptedException e) {
                throw new IOException(e);
            }
            for (Transaction tx : read) if (!visitor.test(tx)) return;
        }
    }

    @Test void paymentsDoNotWaitWhileAnUndoReadsTheLedger() throws Exception {
        SlowScans ledger = new SlowScans(new FileLedger(dir), 1);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Bank bank = withAliceAndBob(bank(ledger))) {
            long first = ((Completed) bank.pay(pay(ALICE, BOB, 100))).transaction().seq();
            Future<PaymentResult> undo = pool.submit(() -> bank.reverse(first, "admin"));
            assertTrue(ledger.scanning.await(10, TimeUnit.SECONDS));
            // The undo is reading the ledger. A payment on another thread must not wait for it.
            Future<PaymentResult> payment = pool.submit(() -> bank.pay(pay(ALICE, BOB, 5)));
            assertTrue(payment.get(5, TimeUnit.SECONDS).ok());
            ledger.goOn.countDown();
            assertTrue(undo.get(10, TimeUnit.SECONDS).ok());
            assertEquals(10_000 - 5, balance(bank, ALICE));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void twoUndosOfOneTransactionReadingTheLedgerTogetherPayBackOnce() throws Exception {
        SlowScans ledger = new SlowScans(new FileLedger(dir), 2);
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try (Bank bank = withAliceAndBob(bank(ledger))) {
            long first = ((Completed) bank.pay(pay(ALICE, BOB, 100))).transaction().seq();
            Future<PaymentResult> one = pool.submit(() -> bank.reverse(first, "admin"));
            Future<PaymentResult> two = pool.submit(() -> bank.reverse(first, "admin"));
            // Both have read a ledger without an undo in it.
            assertTrue(ledger.scanning.await(10, TimeUnit.SECONDS));
            ledger.goOn.countDown();
            List<PaymentResult> results = List.of(one.get(10, TimeUnit.SECONDS), two.get(10, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter(PaymentResult::ok).count(), results.toString());
            assertTrue(results.contains(new Rejected(Reason.ALREADY_REVERSED, null)), results.toString());
            assertEquals(10_000, balance(bank, ALICE));
            assertEquals(0, balance(bank, BOB));
        } finally {
            pool.shutdownNow();
        }
    }

    @Test void historyIsNewestFirstAndOnlyThatAccount() throws IOException {
        try (Bank bank = withAliceAndBob(bank(new FileLedger(dir, 400)))) {
            for (int i = 1; i <= 20; i++) bank.pay(pay(ALICE, BOB, i).note("no " + i));
            bank.pay(pay(AccountId.SERVER, ALICE, 1));
            List<Transaction> history = bank.history(BOB, 3);
            assertEquals(List.of("no 20", "no 19", "no 18"), history.stream().map(Transaction::note).toList());
            assertEquals(21, bank.history(BOB, 100).size());
        }
    }

    @Test void crashAtAnyByteLeavesThePaymentDoneOrNotDone() throws IOException {
        try (Bank bank = withAliceAndBob(open())) {
            long before = Files.size(onlySegment(dir));
            assertTrue(bank.pay(pay(ALICE, BOB, 2_500).move(ALICE, AccountId.TAX, COINS, 100)).ok());
            long after = Files.size(onlySegment(dir));
            for (long cut = before; cut <= after; cut++) {
                Path copy = crashCopy("cut" + cut);
                try (var channel = Files.newByteChannel(onlySegment(copy), StandardOpenOption.WRITE)) { channel.truncate(cut); }
                try (Bank revived = bank(new FileLedger(copy))) {
                    boolean done = cut == after;
                    assertEquals(done ? 7_400 : 10_000, balance(revived, ALICE), "cut at " + cut);
                    assertEquals(done ? 2_500 : 0, balance(revived, BOB), "cut at " + cut);
                    assertEquals(0, sum(revived));
                    assertTrue(revived.pay(pay(ALICE, BOB, 1)).ok());
                }
                try (Bank again = bank(new FileLedger(copy))) { assertEquals(0, sum(again)); }
            }
        }
    }

    @Test void changedLedgerRefusesToLoad() throws IOException {
        withAliceAndBob(open()).close();
        Path file = onlySegment(dir);
        Files.writeString(file, Files.readString(file).replaceFirst("10000", "99999"));
        assertTrue(assertThrows(IOException.class, () -> { try (FileLedger l = new FileLedger(dir)) { bank(l); } }).getMessage().contains("line 1"));
    }

    @Test void missingLedgerFileRefusesToLoad() throws IOException {
        try (Bank bank = withAliceAndBob(bank(new FileLedger(dir, 400)))) {
            for (int i = 0; i < 20; i++) bank.pay(pay(ALICE, BOB, 1));
        }
        Files.delete(dir.resolve("checkpoint.json"));
        try (Stream<Path> files = Files.list(dir)) {
            Files.delete(files.filter(f -> f.toString().endsWith(".jsonl")).sorted().skip(1).findFirst().orElseThrow());
        }
        assertThrows(IOException.class, () -> { try (FileLedger l = new FileLedger(dir)) { bank(l); } });
    }

    @Test void checkpointIsOnlyAShortcut() throws IOException {
        try (Bank bank = withAliceAndBob(bank(new FileLedger(dir, 400)))) {
            for (int i = 0; i < 50; i++) bank.pay(pay(ALICE, BOB, 10));
        }
        Path checkpoint = dir.resolve("checkpoint.json");
        assertTrue(Files.exists(checkpoint));
        try (Bank bank = open()) { assertEquals(500, balance(bank, BOB)); }
        Files.writeString(checkpoint, "garbage");
        try (Bank bank = open()) { assertEquals(500, balance(bank, BOB)); }
        Files.delete(checkpoint);
        try (Bank bank = open()) {
            assertEquals(500, balance(bank, BOB));
            assertEquals(0, sum(bank));
        }
    }

    /** The checkpoint was saved, but the server died (or failed) before starting a new file. */
    @Test void entriesAfterACheckpointInTheSameFileAreKept() throws IOException {
        try (Bank bank = withAliceAndBob(open())) { bank.pay(pay(ALICE, BOB, 10)); }
        Path segment = onlySegment(dir);
        byte[] original = Files.readAllBytes(segment);
        try (FileLedger ledger = new FileLedger(dir)) { ledger.checkpoint(ledger.load()); }
        assertArrayEquals(original, Files.readAllBytes(segment));
        try (Bank bank = open()) { bank.pay(pay(ALICE, BOB, 5)); }
        try (Bank bank = open()) { assertEquals(15, balance(bank, BOB)); }
    }

    @Test void twoServersCannotShareOneLedger() throws IOException {
        try (Bank bank = open()) {
            assertThrows(IOException.class, () -> new FileLedger(dir));
        }
        open().close();
    }

    @Test void nothingChangesWhenTheLedgerCannotBeWritten() throws IOException {
        boolean[] full = {false};
        Ledger disk = new Ledger() {
            @Override public State load() { return new State(0, Map.of()); }
            @Override public void append(Transaction tx) throws IOException { if (full[0]) throw new IOException("disk full"); }
            @Override public boolean checkpointDue() { return false; }
            @Override public void checkpoint(State state) {}
            @Override public void scan(Predicate<Transaction> visitor) {}
            @Override public void readAfter(long seq, Predicate<Transaction> visitor) {}
            @Override public void close() {}
        };
        Bank bank = withAliceAndBob(bank(disk));
        full[0] = true;
        rejected(Reason.STORAGE_FAILED, null, bank.pay(pay(ALICE, BOB, 100)));
        assertEquals(10_000, balance(bank, ALICE));
        full[0] = false;
        assertEquals(3, ((Completed) bank.pay(pay(ALICE, BOB, 100))).transaction().seq());
    }

    @Test void manyThreadsNeverLoseOrInventMoney() throws Exception {
        int accounts = 20, threads = 16, each = 2_000;
        List<AccountId> ids = new ArrayList<>();
        Map<AccountId, Long> end = new HashMap<>();
        try (Bank bank = bank(new FileLedger(dir, 100_000))) {
            for (int i = 0; i < accounts; i++) {
                ids.add(AccountId.player(new UUID(1, i)));
                bank.openAccount(ids.get(i), COINS, 1_000, "test");
            }
            ExecutorService pool = Executors.newFixedThreadPool(threads);
            List<Future<?>> jobs = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                Random random = new Random(t);
                jobs.add(pool.submit(() -> {
                    for (int i = 0; i < each; i++) {
                        bank.pay(pay(ids.get(random.nextInt(accounts)), ids.get(random.nextInt(accounts)), 1 + random.nextInt(900)));
                        if (i % 100 == 0) assertEquals(0, sum(bank));
                    }
                }));
            }
            for (Future<?> job : jobs) job.get();
            pool.shutdown();
            end.putAll(bank.balances(COINS));
            assertEquals(1_000L * accounts, ids.stream().mapToLong(end::get).sum());
            assertTrue(ids.stream().allMatch(id -> end.get(id) >= 0));
        }
        try (Bank bank = open()) { assertEquals(end, bank.balances(COINS)); }
        Files.delete(dir.resolve("checkpoint.json"));
        try (Bank bank = open()) { assertEquals(end, bank.balances(COINS)); }
    }

    @Test void importHappensOnceAndKeepsEveryBalance() throws IOException {
        Map<AccountId, Long> old = Map.of(ALICE, COINS.toUnitsRounded(new BigDecimal("12.345")), BOB, -500L);
        try (Bank bank = open()) {
            assertTrue(bank.importOpeningBalances(old, COINS, "old economy"));
            assertFalse(bank.importOpeningBalances(old, COINS, "old economy"));
        }
        try (Bank bank = open()) {
            assertFalse(bank.importOpeningBalances(old, COINS, "old economy"));
            assertEquals(1_234, balance(bank, ALICE));
            assertEquals(-500, balance(bank, BOB));
            assertEquals(0, sum(bank));
        }
    }

    @Test void currencyConvertsExactly() {
        assertEquals(1_050, COINS.toUnits(new BigDecimal("10.5")));
        assertThrows(ArithmeticException.class, () -> COINS.toUnits(new BigDecimal("0.001")));
        assertThrows(ArithmeticException.class, () -> COINS.toUnits(new BigDecimal("1e30")));
        assertEquals("$1,234.05", COINS.format(123_405));
        assertEquals("-$0.50", COINS.format(-50));
        assertEquals("G7", GEMS.format(7));
    }
}
